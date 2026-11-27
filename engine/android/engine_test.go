package android

import (
	"reflect"
	"strconv"
	"testing"
)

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

