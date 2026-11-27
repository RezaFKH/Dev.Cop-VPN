package api

import (
	"net"
	"testing"
)

func TestProtectUDPConnCallsProtectorWithSocketFD(t *testing.T) {
	conn, err := net.ListenUDP("udp", &net.UDPAddr{IP: net.IPv4zero, Port: 0})
	if err != nil {
		t.Fatal(err)
	}
	defer conn.Close()

	var protectedFD int32 = -1
	err = protectUDPConn(conn, func(fd int32) bool {
		protectedFD = fd
		return true
	})
	if err != nil {
		t.Fatalf("protectUDPConn returned error: %v", err)
	}
	if protectedFD < 0 {
		t.Fatal("protector was not called with a valid descriptor")
	}
}

func TestProtectUDPConnFailsClosedWhenRejected(t *testing.T) {
	conn, err := net.ListenUDP("udp", &net.UDPAddr{IP: net.IPv4zero, Port: 0})
	if err != nil {
		t.Fatal(err)
	}
	defer conn.Close()

	err = protectUDPConn(conn, func(int32) bool { return false })
	if err == nil {
		t.Fatal("expected protection failure")
	}
}

func TestProtectUDPConnRequiresProtector(t *testing.T) {
	conn, err := net.ListenUDP("udp", &net.UDPAddr{IP: net.IPv4zero, Port: 0})
	if err != nil {
		t.Fatal(err)
	}
	defer conn.Close()

	if err := protectUDPConn(conn, nil); err == nil {
		t.Fatal("expected nil protector to fail closed")
	}
}

func TestProtectTCPConnCallsProtector(t *testing.T) {
	conn := dialTestTCPConn(t)
	defer conn.Close()

	var protectedFD int32 = -1
	if err := protectTCPConn(conn, func(fd int32) bool {
		protectedFD = fd
		return true
	}); err != nil {
		t.Fatalf("protectTCPConn returned error: %v", err)
	}
	if protectedFD < 0 {
		t.Fatal("protector was not called with a valid descriptor")
	}
}

func TestProtectTCPConnFailsClosedWhenRejected(t *testing.T) {
	conn := dialTestTCPConn(t)
	defer conn.Close()
	if err := protectTCPConn(conn, func(int32) bool { return false }); err == nil {
		t.Fatal("expected protection failure")
	}
}

func dialTestTCPConn(t *testing.T) *net.TCPConn {
	t.Helper()
	listener, err := net.ListenTCP("tcp", &net.TCPAddr{IP: net.IPv4(127, 0, 0, 1)})
	if err != nil {
		t.Fatal(err)
	}
	defer listener.Close()
	accepted := make(chan *net.TCPConn, 1)
	go func() {
		conn, _ := listener.AcceptTCP()
		accepted <- conn
	}()
	conn, err := net.DialTCP("tcp", nil, listener.Addr().(*net.TCPAddr))
	if err != nil {
		t.Fatal(err)
	}
	serverConn := <-accepted
	if serverConn != nil {
		t.Cleanup(func() { _ = serverConn.Close() })
	}
	return conn
}
