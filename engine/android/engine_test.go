package android

import (
	"errors"
	"reflect"
	"strconv"
	"strings"
	"testing"
)

func TestScanLocalAddressesAcceptsRegisteredCIDRAddresses(t *testing.T) {
	got, err := scanLocalAddresses(deviceConfig{
		IPv4: "172.16.0.2/32",
		IPv6: "2606:4700:110:8765::2/128",
	})
	if err != nil {
		t.Fatal(err)
	}
	if len(got) != 2 || got[0].String() != "172.16.0.2" || got[1].String() != "2606:4700:110:8765::2" {
		t.Fatalf("unexpected scan addresses: %v", got)
	}
}

func TestScanLocalAddressesRejectsInvalidOrEmptyAddresses(t *testing.T) {
	for _, cfg := range []deviceConfig{
		{},
		{IPv4: "not-an-ip"},
		{IPv6: "0.0.0.0/32"},
	} {
		if _, err := scanLocalAddresses(cfg); err == nil {
			t.Errorf("scanLocalAddresses(%+v) unexpectedly succeeded", cfg)
		}
	}
}

func TestValidateCandidatesNormalizesAndDeduplicates(t *testing.T) {
	got, err := validateCandidates([]string{"162.159.198.1", "[2001:db8::1]", "162.159.198.1"})
	if err != nil {
		t.Fatal(err)
	}
	want := []string{"162.159.198.1", "2001:db8::1"}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("got %v, want %v", got, want)
	}
}

func TestValidateCandidatesRejectsHostnamesPortsAndBadInput(t *testing.T) {
	for _, input := range [][]string{
		{},
		{"warp.example.com"},
		{"162.159.198.1:443"},
		{"300.1.1.1"},
	} {
		if _, err := validateCandidates(input); err == nil {
			t.Errorf("validateCandidates(%v) unexpectedly succeeded", input)
		}
	}
}

func TestValidateCandidatesCapsUniqueEndpoints(t *testing.T) {
	input := make([]string, maxScanCandidates+1)
	for i := range input {
		input[i] = "10.0.0." + strconv.Itoa(i+1)
	}
	if _, err := validateCandidates(input); err == nil {
		t.Fatal("expected candidate cap to be enforced")
	}
}

func TestCompactProbeErrorTrimsAndCapsOutput(t *testing.T) {
	got := compactProbeError(errors.New("  tls handshake failed\nwith remote endpoint  "))
	if got != "tls handshake failed with remote endpoint" {
		t.Fatalf("unexpected compact error: %q", got)
	}

	got = compactProbeError(errors.New(strings.Repeat("x", 120)))
	if len([]rune(got)) != 99 || !strings.HasSuffix(got, "...") {
		t.Fatalf("error should be capped to 96 runes plus ellipsis, got length %d: %q", len([]rune(got)), got)
	}
}
