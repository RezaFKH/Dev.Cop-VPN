package android

import (
	"context"
	"crypto/ecdsa"
	"crypto/tls"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"encoding/pem"
	"errors"
	"fmt"
	"net"
	"net/netip"
	"runtime"
	"strings"
	"sync"
	"time"

	connectip "github.com/Diniboy1123/connect-ip-go"
	"github.com/RezaFKH/devcop-app/engine/api"
	"github.com/RezaFKH/devcop-app/engine/internal"
	"golang.org/x/sys/unix"
	"golang.zx2c4.com/wireguard/tun"
	"golang.zx2c4.com/wireguard/tun/netstack"
)

const (
	defaultMTU          = 1280
	defaultKeepalive    = 20 * time.Second
	defaultReconnect    = time.Second
	maxScanCandidates  = 24
	maxScanConcurrency = 8
)

// SocketProtector bridges to VpnService.protect(). It must return true only
// after the OS has exempted the socket from this VPN's routes.
type SocketProtector interface {
	Protect(fd int32) bool
}

// Listener receives lifecycle and traffic-stat callbacks from the engine.
type Listener interface {
	OnConnected(endpoint string)
	OnReconnecting(reason string)
	OnDisconnected(reason string)
	OnStats(bytesUp int64, bytesDown int64)
}

// ScanListener receives one result for each candidate, followed by OnDone.
type ScanListener interface {
	OnResult(endpoint string, reachable bool, rttMillis float64, errorCode string)
	OnDone()
}

// Engine owns a duplicated TUN descriptor for its entire running lifetime.
type Engine struct {
	mu         sync.Mutex
	cancel     context.CancelFunc
	tun        tun.Device
	done       chan struct{}
	scanCancel context.CancelFunc
	scanDone   chan struct{}
}

// NewEngine creates an idle MASQUE engine handle.
func NewEngine() *Engine { return &Engine{} }

type deviceConfig struct {
	PrivateKey     string `json:"privateKey"`
	EndpointV4     string `json:"endpointV4"`
	EndpointV6     string `json:"endpointV6"`
	EndpointPubKey string `json:"endpointPubKey"`
	IPv4           string `json:"ipv4"`
	IPv6           string `json:"ipv6"`
}

func parseConfig(raw string) (deviceConfig, *ecdsa.PrivateKey, *ecdsa.PublicKey, error) {
	var cfg deviceConfig
	if err := json.Unmarshal([]byte(raw), &cfg); err != nil {
		return cfg, nil, nil, fmt.Errorf("invalid_device_config")
	}
	if cfg.PrivateKey == "" || cfg.EndpointPubKey == "" {
		return cfg, nil, nil, errors.New("missing_key_material")
	}
	privateDER, err := base64.StdEncoding.DecodeString(cfg.PrivateKey)
	if err != nil {
		return cfg, nil, nil, errors.New("invalid_private_key_encoding")
	}
	privateKey, err := x509.ParseECPrivateKey(privateDER)
	if err != nil {
		return cfg, nil, nil, errors.New("invalid_private_key")
	}
	block, _ := pem.Decode([]byte(cfg.EndpointPubKey))
	if block == nil {
		return cfg, nil, nil, errors.New("invalid_endpoint_public_key_pem")
	}
	parsed, err := x509.ParsePKIXPublicKey(block.Bytes)
	if err != nil {
		return cfg, nil, nil, errors.New("invalid_endpoint_public_key")
	}
	peerKey, ok := parsed.(*ecdsa.PublicKey)
	if !ok {
		return cfg, nil, nil, errors.New("unsupported_endpoint_public_key")
	}
	return cfg, privateKey, peerKey, nil
}

func resolveEndpoint(raw string) (*net.UDPAddr, error) {
	host := strings.TrimSpace(raw)
	host = strings.TrimPrefix(host, "[")
	host = strings.TrimSuffix(host, "]")
	ip := net.ParseIP(host)
	if ip == nil {
		return nil, errors.New("endpoint_must_be_ip_literal")
	}
	return &net.UDPAddr{IP: ip, Port: 443}, nil
}

func createTLSConfig(privateKey *ecdsa.PrivateKey, peerKey *ecdsa.PublicKey) (*tls.Config, error) {
	certificates, err := internal.GenerateCert(privateKey, &privateKey.PublicKey)
	if err != nil {
		return nil, fmt.Errorf("generate_client_certificate: %w", err)
	}
	return api.PrepareTlsConfig(privateKey, peerKey, certificates, internal.ConnectSNI, false)
}

// Start duplicates tunFD, attaches a packet device and launches the tunnel
// supervisor. The original descriptor remains owned by Android/Kotlin.
func (e *Engine) Start(configJSON string, tunFD int32, endpointOverride string, protector SocketProtector, listener Listener) error {
	if protector == nil || listener == nil {
		return errors.New("protector_and_listener_required")
	}
	if tunFD < 0 {
		return errors.New("invalid_tun_fd")
	}
	cfg, privateKey, peerKey, err := parseConfig(configJSON)
	if err != nil {
		return err
	}
	endpointHost := strings.TrimSpace(endpointOverride)
	if endpointHost == "" {
		endpointHost = cfg.EndpointV4
		if strings.TrimSpace(endpointHost) == "" {
			endpointHost = cfg.EndpointV6
		}
	}
	udpEndpoint, err := resolveEndpoint(endpointHost)
	if err != nil {
		return err
	}
	// Cloudflare HTTP/2 CONNECT-IP has proved more reliable across mobile
	// networks; MaintainTunnel can fall back to HTTP/3 if this transport fails.
	endpoint := &net.TCPAddr{IP: udpEndpoint.IP, Port: udpEndpoint.Port}
	tlsConfig, err := createTLSConfig(privateKey, peerKey)
	if err != nil {
		return err
	}

	e.mu.Lock()
	if e.done != nil || e.scanDone != nil {
		e.mu.Unlock()
		return errors.New("engine_busy")
	}
	dupFD, err := unix.Dup(int(tunFD))
	if err != nil {
		e.mu.Unlock()
		return fmt.Errorf("duplicate_tun_fd: %w", err)
	}
	device, _, err := tun.CreateUnmonitoredTUNFromFD(dupFD)
	if err != nil {
		_ = unix.Close(dupFD)
		e.mu.Unlock()
		return fmt.Errorf("attach_tun_fd: %w", err)
	}

	ctx, cancel := context.WithCancel(context.Background())
	done := make(chan struct{})
	e.cancel, e.tun, e.done = cancel, device, done
	e.mu.Unlock()

	go func() {
		defer close(done)
		api.MaintainTunnel(ctx, api.MaintainTunnelConfig{
			TLSConfig:         tlsConfig,
			KeepalivePeriod:   defaultKeepalive,
			Endpoint:          endpoint,
			Device:            api.NewNetstackAdapter(device),
			MTU:               defaultMTU,
			ReconnectDelay:    defaultReconnect,
			AlwaysReconnect:   true,
			UseHTTP2:          true,
			ProtectSocket:     protector.Protect,
			OnConnected:       listener.OnConnected,
			OnReconnecting:    listener.OnReconnecting,
			OnDisconnected:    listener.OnDisconnected,
			OnStats:           listener.OnStats,
		})
		e.mu.Lock()
		if e.done == done {
			e.cancel, e.tun, e.done = nil, nil, nil
		}
		e.mu.Unlock()
	}()
	return nil
}

// Stop is idempotent. It cancels the supervisor, closes the duplicated TUN
// handle to unblock packet reads, and waits briefly for worker goroutines.
func (e *Engine) Stop() {
	e.mu.Lock()
	cancel, device, done := e.cancel, e.tun, e.done
	scanCancel, scanDone := e.scanCancel, e.scanDone
	e.mu.Unlock()
	if cancel != nil {
		cancel()
	}
	if scanCancel != nil {
		scanCancel()
	}
	if device != nil {
		_ = device.Close()
	}
	waitFor(done, 4*time.Second)
	waitFor(scanDone, 6*time.Second)
	e.mu.Lock()
	if e.done == done {
		e.cancel, e.tun, e.done = nil, nil, nil
	}
	if e.scanDone == scanDone {
		e.scanCancel, e.scanDone = nil, nil
	}
	e.mu.Unlock()
}

func waitFor(done <-chan struct{}, timeout time.Duration) {
	if done == nil {
		return
	}
	timer := time.NewTimer(timeout)
	defer timer.Stop()
	select {
	case <-done:
	case <-timer.C:
	}
}

// ScanEndpoints runs bounded, on-device MASQUE CONNECT-IP probes followed by a
// TCP data-plane check over the established tunnel. Candidate addresses must be
// IP literals; hostnames are rejected to prevent DNS leaks.
func (e *Engine) ScanEndpoints(configJSON string, candidatesJSON string, timeoutMillis int64, protector SocketProtector, listener ScanListener) error {
	if protector == nil || listener == nil {
		return errors.New("protector_and_listener_required")
	}
	cfg, privateKey, peerKey, err := parseConfig(configJSON)
	if err != nil {
		return err
	}
	localAddrs, err := scanLocalAddresses(cfg)
	if err != nil {
		return err
	}
	var candidates []string
	if err := json.Unmarshal([]byte(candidatesJSON), &candidates); err != nil {
		return errors.New("invalid_candidates_json")
	}
	candidates, err = validateCandidates(candidates)
	if err != nil {
		return err
	}
	if timeoutMillis < 100 || timeoutMillis > 5000 {
		return errors.New("probe_timeout_out_of_range")
	}
	tlsConfig, err := createTLSConfig(privateKey, peerKey)
	if err != nil {
		return err
	}
	e.mu.Lock()
	if e.done != nil || e.scanDone != nil {
		e.mu.Unlock()
		return errors.New("engine_busy")
	}
	ctx, cancel := context.WithCancel(context.Background())
	done := make(chan struct{})
	e.scanCancel, e.scanDone = cancel, done
	e.mu.Unlock()

	go func() {
		defer close(done)
		defer listener.OnDone()
		defer func() {
			e.mu.Lock()
			if e.scanDone == done {
				e.scanCancel, e.scanDone = nil, nil
			}
			e.mu.Unlock()
		}()
		runScan(ctx, candidates, localAddrs, tlsConfig, time.Duration(timeoutMillis)*time.Millisecond, protector, listener)
	}()
	return nil
}

func scanLocalAddresses(cfg deviceConfig) ([]netip.Addr, error) {
	addresses := make([]netip.Addr, 0, 2)
	for _, raw := range []string{cfg.IPv4, cfg.IPv6} {
		host := strings.TrimSpace(strings.SplitN(raw, "/", 2)[0])
		if host == "" {
			continue
		}
		addr, err := netip.ParseAddr(host)
		if err != nil || !addr.IsGlobalUnicast() || addr.IsLinkLocalUnicast() || addr.IsMulticast() {
			return nil, errors.New("invalid_device_address")
		}
		addresses = append(addresses, addr)
	}
	if len(addresses) == 0 {
		return nil, errors.New("missing_device_address")
	}
	return addresses, nil
}

func validateCandidates(candidates []string) ([]string, error) {
	if len(candidates) == 0 {
		return nil, errors.New("no_candidates")
	}
	seen := make(map[string]struct{}, len(candidates))
	validated := make([]string, 0, len(candidates))
	for _, raw := range candidates {
		host := strings.TrimSpace(raw)
		host = strings.TrimPrefix(host, "[")
		host = strings.TrimSuffix(host, "]")
		ip := net.ParseIP(host)
		if ip == nil {
			return nil, errors.New("candidate_must_be_ip_literal")
		}
		normalized := ip.String()
		if _, exists := seen[normalized]; exists {
			continue
		}
		seen[normalized] = struct{}{}
		validated = append(validated, normalized)
		if len(validated) > maxScanCandidates {
			return nil, errors.New("too_many_candidates")
		}
	}
	return validated, nil
}

func runScan(ctx context.Context, candidates []string, localAddrs []netip.Addr, tlsConfig *tls.Config, timeout time.Duration, protector SocketProtector, listener ScanListener) {
	jobs := make(chan string)
	var workers sync.WaitGroup
	workerCount := min(maxScanConcurrency, len(candidates))
	for range workerCount {
		workers.Add(1)
		go func() {
			defer workers.Done()
			for endpoint := range jobs {
				if ctx.Err() != nil {
					return
				}
				started := time.Now()
				probeCtx, cancel := context.WithTimeout(ctx, timeout)
				reachable, errorCode := probeEndpoint(probeCtx, endpoint, localAddrs, tlsConfig, timeout, protector)
				cancel()
				var rttMillis float64
				if reachable {
					rttMillis = float64(time.Since(started).Microseconds()) / 1000
				}
				listener.OnResult(endpoint, reachable, rttMillis, errorCode)
			}
		}()
	}
feed:
	for _, endpoint := range candidates {
		select {
		case <-ctx.Done():
			break feed
		case jobs <- endpoint:
		}
	}
	close(jobs)
	workers.Wait()
}

func probeEndpoint(ctx context.Context, endpoint string, localAddrs []netip.Addr, tlsConfig *tls.Config, timeout time.Duration, protector SocketProtector) (bool, string) {
	ip := net.ParseIP(endpoint)
	if ip == nil {
		return false, "invalid_endpoint"
	}
	started := time.Now()

	// Probe HTTP/2 first: it is the preferred mobile transport and works on
	// networks where QUIC/UDP is restricted. Reserve the remainder for H3.
	h2Budget := timeout * 2 / 3
	h2Ctx, cancel := context.WithTimeout(ctx, h2Budget)
	h2Err := probeTransport(h2Ctx, &net.TCPAddr{IP: ip, Port: 443}, true, localAddrs, tlsConfig, protector)
	cancel()
	if h2Err == nil {
		return true, ""
	}
	if ctx.Err() != nil {
		return false, "h2:" + compactProbeError(h2Err)
	}

	remaining := timeout - time.Since(started)
	if remaining <= 0 {
		return false, "h2:" + compactProbeError(h2Err)
	}
	h3Ctx, cancel := context.WithTimeout(ctx, remaining)
	h3Err := probeTransport(h3Ctx, &net.UDPAddr{IP: ip, Port: 443}, false, localAddrs, tlsConfig, protector)
	cancel()
	if h3Err == nil {
		return true, ""
	}
	return false, "h2:" + compactProbeError(h2Err) + "; h3:" + compactProbeError(h3Err)
}

func probeTransport(ctx context.Context, endpoint net.Addr, useHTTP2 bool, localAddrs []netip.Addr, tlsConfig *tls.Config, protector SocketProtector) error {
	udpConn, transport, ipConn, response, err := api.ConnectTunnel(
		ctx,
		tlsConfig,
		internal.DefaultQuicConfig(defaultKeepalive, 0),
		internal.ConnectURI,
		endpoint,
		useHTTP2,
		protector.Protect,
	)
	if err != nil {
		return err
	}
	defer func() {
		if ipConn != nil {
			_ = ipConn.Close()
		}
		if transport != nil {
			_ = transport.Close()
		}
		if udpConn != nil {
			_ = udpConn.Close()
		}
	}()
	if response == nil {
		return errors.New("empty_handshake_response")
	}
	if response.StatusCode != 200 {
		return fmt.Errorf("http_status_%d", response.StatusCode)
	}
	if ipConn == nil {
		return errors.New("empty_connect_ip_session")
	}
	return verifyTunnelData(ctx, ipConn, localAddrs)
}

// verifyTunnelData distinguishes a CONNECT-IP control-plane response from a
// usable data path. It routes a TCP handshake through a private userspace stack
// over the established CONNECT-IP session; no host DNS or physical-network
// sockets are used for this second-stage check.
func verifyTunnelData(ctx context.Context, ipConn *connectip.Conn, localAddrs []netip.Addr) error {
	device, stack, err := netstack.CreateNetTUN(localAddrs, []netip.Addr{netip.MustParseAddr("1.1.1.1")}, defaultMTU)
	if err != nil {
		return errors.New("probe_stack_unavailable")
	}
	pumpCtx, cancel := context.WithCancel(ctx)
	var pumps sync.WaitGroup
	pumps.Add(2)
	go func() {
		defer pumps.Done()
		buf := make([]byte, defaultMTU+256)
		bufs, sizes := [][]byte{buf}, []int{0}
		for pumpCtx.Err() == nil {
			if _, err := device.Read(bufs, sizes, 0); err != nil {
				return
			}
			if _, err := ipConn.WritePacket(buf[:sizes[0]]); err != nil {
				return
			}
		}
	}()
	go func() {
		defer pumps.Done()
		buf := make([]byte, defaultMTU+256)
		for pumpCtx.Err() == nil {
			n, err := ipConn.ReadPacket(buf, true)
			if err != nil {
				return
			}
			if _, err := device.Write([][]byte{buf[:n]}, 0); err != nil {
				return
			}
		}
	}()
	defer func() {
		cancel()
		_ = device.Close()
		_ = ipConn.Close()
		pumps.Wait()
	}()

	probeCtx, cancelProbe := context.WithTimeout(ctx, 1500*time.Millisecond)
	defer cancelProbe()
	conn, err := stack.DialContext(probeCtx, "tcp", "1.1.1.1:443")
	if err != nil {
		return errors.New("data_plane_unverified")
	}
	_ = conn.Close()
	return nil
}

func compactProbeError(err error) string {
	if err == nil {
		return "unknown"
	}
	message := strings.Join(strings.Fields(err.Error()), " ")
	runes := []rune(message)
	if len(runes) > 96 {
		message = string(runes[:96]) + "..."
	}
	return message
}

// Version identifies the source seed and runtime Go version for diagnostics.
func (e *Engine) Version() string { return "devcop-masque-core/0.1.0+" + runtime.Version() }
