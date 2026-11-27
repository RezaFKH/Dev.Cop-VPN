package api

import (
	"net"
	"testing"
)

func TestEndpointForTransportSwitchesProtocol(t *testing.T) {
	ip := net.ParseIP("162.159.198.1")
	for _, test := range []struct {
		name     string
		endpoint net.Addr
		useHTTP2 bool
		wantTCP  bool
	}{
		{"udp-to-http2", &net.UDPAddr{IP: ip, Port: 443}, true, true},
		{"tcp-to-http3", &net.TCPAddr{IP: ip, Port: 443}, false, false},
	} {
		t.Run(test.name, func(t *testing.T) {
			got, err := endpointForTransport(test.endpoint, test.useHTTP2)
			if err != nil {
				t.Fatal(err)
			}
			_, isTCP := got.(*net.TCPAddr)
			if isTCP != test.wantTCP {
				t.Fatalf("got %T, want TCP=%v", got, test.wantTCP)
			}
			if got.String() != test.endpoint.String() {
				t.Fatalf("endpoint changed: got %s, want %s", got, test.endpoint)
			}
		})
	}
}
