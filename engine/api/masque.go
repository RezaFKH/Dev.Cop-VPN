package api

import (
	"context"
	"crypto/ecdsa"
	"crypto/tls"
	"crypto/x509"
	"errors"
	"fmt"
	"net"
	"net/http"
	"strings"

	connectip "github.com/Diniboy1123/connect-ip-go"
	"github.com/quic-go/quic-go"
	"github.com/quic-go/quic-go/http3"
	"github.com/yosida95/uritemplate/v3"
	"golang.org/x/net/http2"
)

// PrepareTlsConfig creates a TLS configuration using the provided certificate and SNI (Server Name Indication).
// It also verifies the peer's public key against the provided public key.
//
// Parameters:
//   - privKey: *ecdsa.PrivateKey - The private key to use for TLS authentication.
//   - peerPubKey: *ecdsa.PublicKey - The endpoint's public key to pin to.
//   - cert: [][]byte - The certificate chain to use for TLS authentication.
//   - sni: string - The Server Name Indication (SNI) to use.
//   - insecure: bool - When true, skip endpoint public key pinning.
//
// Returns:
//   - *tls.Config: A TLS configuration for secure communication.
//   - error: An error if TLS setup fails.
func PrepareTlsConfig(privKey *ecdsa.PrivateKey, peerPubKey *ecdsa.PublicKey, cert [][]byte, sni string, insecure bool) (*tls.Config, error) {
	tlsConfig := &tls.Config{
		Certificates: []tls.Certificate{
			{
				Certificate: cert,
				PrivateKey:  privKey,
			},
		},
		ServerName: sni,
		NextProtos: []string{http3.NextProtoH3},
		// WARN: SNI is usually not for the endpoint, so we must skip verification
		InsecureSkipVerify: true,
		// To avoid the Hello Retry Requests you would uncomment this, but I prefer to keep Go defaults, maybe
		// Cloudflare adds support for more curves in the future and I don't want to hardcode it here
		// NOTE: If I add more than one, Go will still use one share it picks and it was never P-256 for me
		// so kept it doing HRRs for now.
		/*CurvePreferences: []tls.CurveID{
			tls.CurveP256,
		},*/
	}

	if !insecure {
		// we pin to the endpoint public key
		tlsConfig.VerifyPeerCertificate = func(rawCerts [][]byte, verifiedChains [][]*x509.Certificate) error {
			if len(rawCerts) == 0 {
				return nil
			}

			cert, err := x509.ParseCertificate(rawCerts[0])
			if err != nil {
				return err
			}

			if _, ok := cert.PublicKey.(*ecdsa.PublicKey); !ok {
				// we only support ECDSA
				// TODO: don't hardcode cert type in the future
				// as backend can start using different cert types
				return x509.ErrUnsupportedAlgorithm
			}

			if !cert.PublicKey.(*ecdsa.PublicKey).Equal(peerPubKey) {
				// reason is incorrect, but the best I could figure
				// detail explains the actual reason

				//10 is NoValidChains, but we support go1.22 where it's not defined
				return x509.CertificateInvalidError{Cert: cert, Reason: 10, Detail: "remote endpoint has a different public key than what we trust in config.json"}
			}

			return nil
		}
	}

	return tlsConfig, nil
}

// TunnelTransport is the closeable transport underlying a CONNECT-IP session.
type TunnelTransport interface {
	Close() error
}

// ConnectTunnel establishes a Connect-IP tunnel with the provided endpoint.
// When useHTTP2 is false it dials over QUIC/HTTP3; when true it dials over protected TCP/HTTP2.
// Requires modified connect-ip-go for now to support Cloudflare's non RFC compliant implementation.
//
// Parameters:
//   - ctx: context.Context - The connection context.
//   - tlsConfig: *tls.Config - The TLS configuration for secure communication.
//   - quicConfig: *quic.Config - The QUIC configuration settings (ignored in HTTP/2 mode).
//   - connectUri: string - The URI template for the Connect-IP request.
//   - endpoint: net.Addr - The remote endpoint (*net.UDPAddr for HTTP/3, *net.TCPAddr for HTTP/2).
//   - useHTTP2: bool - When true, connect over TCP+TLS/HTTP2 instead of QUIC/HTTP3.
//
// Returns:
//   - *net.UDPConn: The UDP connection used for the QUIC session (nil in HTTP/2 mode).
//   - TunnelTransport: The closeable HTTP/3 or HTTP/2 transport (nil only if setup failed).
//   - *connectip.Conn: The Connect-IP connection instance.
//   - *http.Response: The response from the Connect-IP handshake.
//   - error: An error if the connection setup fails.
func ConnectTunnel(ctx context.Context, tlsConfig *tls.Config, quicConfig *quic.Config, connectUri string, endpoint net.Addr, useHTTP2 bool, protectSocket func(int32) bool) (*net.UDPConn, TunnelTransport, *connectip.Conn, *http.Response, error) {
	if protectSocket == nil {
		return nil, nil, nil, nil, errors.New("socket protector is required")
	}
	template := uritemplate.MustNew(connectUri)
	additionalHeaders := http.Header{
		"User-Agent": []string{""},
	}

	if useHTTP2 {
		h2Endpoint, ok := endpoint.(*net.TCPAddr)
		if !ok || h2Endpoint == nil {
			return nil, nil, nil, nil, errors.New("missing HTTP/2 TCP endpoint")
		}

		h2Headers := additionalHeaders.Clone()
		h2Headers.Set("cf-connect-proto", "cf-connect-ip")
		// TODO: support PQC
		h2Headers.Set("pq-enabled", "false")

		h2Client, h2Transport, err := newHTTP2Client(tlsConfig, h2Endpoint, protectSocket)
		if err != nil {
			return nil, nil, nil, nil, fmt.Errorf("failed to create HTTP/2 client: %w", err)
		}

		ipConn, rsp, err := connectip.DialH2(ctx, h2Client, template, h2Headers)
		if err != nil {
			h2Transport.CloseIdleConnections()
			if strings.Contains(err.Error(), "tls: access denied") {
				return nil, nil, nil, nil, errors.New("login failed! Please double-check if your tls key and cert is enrolled in the Cloudflare Access service")
			}
			return nil, nil, nil, nil, fmt.Errorf("failed to dial connect-ip over HTTP/2: %w", err)
		}
		return nil, http2TransportCloser{transport: h2Transport}, ipConn, rsp, nil
	}

	quicEndpoint, ok := endpoint.(*net.UDPAddr)
	if !ok || quicEndpoint == nil {
		return nil, nil, nil, nil, errors.New("missing HTTP/3 UDP endpoint")
	}

	var lastErr error
	for attempt := 0; attempt < 2; attempt++ {
		udpConn, tr, ipConn, rsp, err := connectTunnelHTTP3(ctx, tlsConfig, quicConfig, template, additionalHeaders, quicEndpoint, protectSocket)
		if err == nil {
			return udpConn, tr, ipConn, rsp, nil
		}
		if strings.Contains(err.Error(), "tls: access denied") {
			return nil, nil, nil, nil, errors.New("login failed! Please double-check if your tls key and cert is enrolled in the Cloudflare Access service")
		}
		lastErr = err
		if !isRetryableHTTP3ConnectFailure(err) {
			break
		}
	}
	return nil, nil, nil, nil, fmt.Errorf("failed to dial connect-ip: %w", lastErr)
}

func protectUDPConn(conn *net.UDPConn, protectSocket func(int32) bool) error {
	if conn == nil || protectSocket == nil {
		return errors.New("socket protector is required")
	}
	raw, err := conn.SyscallConn()
	if err != nil {
		return fmt.Errorf("get QUIC socket descriptor: %w", err)
	}
	var fd int32 = -1
	if err := raw.Control(func(rawFD uintptr) { fd = int32(rawFD) }); err != nil {
		return fmt.Errorf("inspect QUIC socket descriptor: %w", err)
	}
	if fd < 0 || !protectSocket(fd) {
		return errors.New("VpnService.protect rejected QUIC socket")
	}
	return nil
}

func connectTunnelHTTP3(ctx context.Context, tlsConfig *tls.Config, quicConfig *quic.Config, template *uritemplate.Template, additionalHeaders http.Header, endpoint *net.UDPAddr, protectSocket func(int32) bool) (*net.UDPConn, *http3.Transport, *connectip.Conn, *http.Response, error) {
	var udpConn *net.UDPConn
	var err error
	if endpoint.IP.To4() == nil {
		udpConn, err = net.ListenUDP("udp", &net.UDPAddr{
			IP:   net.IPv6zero,
			Port: 0,
		})
	} else {
		udpConn, err = net.ListenUDP("udp", &net.UDPAddr{
			IP:   net.IPv4zero,
			Port: 0,
		})
	}
	if err != nil {
		return udpConn, nil, nil, nil, err
	}
	if err := protectUDPConn(udpConn, protectSocket); err != nil {
		_ = udpConn.Close()
		return nil, nil, nil, nil, err
	}

	// without ConnectionIDLength set, backend occasionally throws PROTOCOL_VIOLATION
	// and that closes our connection
	qtr := &quic.Transport{Conn: udpConn, ConnectionIDLength: 20}
	conn, err := qtr.Dial(ctx, endpoint, tlsConfig, quicConfig)
	if err != nil {
		_ = udpConn.Close()
		return nil, nil, nil, nil, err
	}

	tr := &http3.Transport{
		EnableDatagrams: true,
		AdditionalSettings: map[uint64]uint64{
			// official client still sends this out as well, even though
			// it's deprecated, see https://datatracker.ietf.org/doc/draft-ietf-masque-h3-datagram/00/
			// SETTINGS_H3_DATAGRAM_00 = 0x0000000000000276
			// https://github.com/cloudflare/quiche/blob/7c66757dbc55b8d0c3653d4b345c6785a181f0b7/quiche/src/h3/frame.rs#L46
			0x276: 1,
		},
		DisableCompression: true,
	}

	hconn := tr.NewClientConn(conn)
	ipConn, rsp, err := connectip.Dial(ctx, hconn, template, "cf-connect-ip", additionalHeaders, true)
	if err != nil {
		_ = tr.Close()
		_ = conn.CloseWithError(0, "connect-ip dial failed")
		_ = udpConn.Close()
		return nil, nil, nil, nil, err
	}

	return udpConn, tr, ipConn, rsp, nil
}

func isRetryableHTTP3ConnectFailure(err error) bool {
	if err == nil {
		return false
	}
	msg := err.Error()
	return strings.Contains(msg, "failed to read response") &&
		strings.Contains(msg, "PROTOCOL_VIOLATION")
}

type http2TransportCloser struct {
	transport *http2.Transport
}

func (c http2TransportCloser) Close() error {
	c.transport.CloseIdleConnections()
	return nil
}

// newHTTP2Client builds a direct HTTP/2 client pinned to endpoint. The raw TCP
// socket is exempted from the VPN before TLS can send any bytes.
func newHTTP2Client(baseTLSConfig *tls.Config, endpoint *net.TCPAddr, protectSocket func(int32) bool) (*http.Client, *http2.Transport, error) {
	if endpoint == nil || endpoint.IP == nil {
		return nil, nil, errors.New("missing HTTP/2 endpoint")
	}
	if protectSocket == nil {
		return nil, nil, errors.New("socket protector is required")
	}

	tlsConfig := baseTLSConfig.Clone()
	tlsConfig.NextProtos = []string{"h2"}
	transport := &http2.Transport{
		DisableCompression: true,
		DialTLSContext: func(ctx context.Context, network, _ string, _ *tls.Config) (net.Conn, error) {
			dialer := &net.Dialer{}
			conn, err := dialer.DialContext(ctx, "tcp", endpoint.String())
			if err != nil {
				return nil, err
			}
			tcpConn, ok := conn.(*net.TCPConn)
			if !ok {
				_ = conn.Close()
				return nil, errors.New("HTTP/2 dial did not return a TCP socket")
			}
			if err := protectTCPConn(tcpConn, protectSocket); err != nil {
				_ = conn.Close()
				return nil, err
			}

			tlsConn := tls.Client(conn, tlsConfig)
			if err := tlsConn.HandshakeContext(ctx); err != nil {
				_ = conn.Close()
				return nil, err
			}
			return tlsConn, nil
		},
	}
	return &http.Client{Transport: transport}, transport, nil
}

func protectTCPConn(conn *net.TCPConn, protectSocket func(int32) bool) error {
	if conn == nil || protectSocket == nil {
		return errors.New("socket protector is required")
	}
	raw, err := conn.SyscallConn()
	if err != nil {
		return fmt.Errorf("get HTTP/2 socket descriptor: %w", err)
	}
	var fd int32 = -1
	if err := raw.Control(func(rawFD uintptr) { fd = int32(rawFD) }); err != nil {
		return fmt.Errorf("inspect HTTP/2 socket descriptor: %w", err)
	}
	if fd < 0 || !protectSocket(fd) {
		return errors.New("VpnService.protect rejected HTTP/2 socket")
	}
	return nil
}
