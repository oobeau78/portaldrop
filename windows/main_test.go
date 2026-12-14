package main

import (
	"encoding/base64"
	"testing"
)

func TestSharedAES256GCMVector(t *testing.T) {
	key, err := base64.StdEncoding.DecodeString("QkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkI=")
	if err != nil {
		t.Fatal(err)
	}
	plain, err := decryptAESGCM("AQIDBAUGBwgJCgsM", "gcIUdXxD4LL5eObS4lQGqBC9wmGzpg==", key)
	if err != nil {
		t.Fatalf("decrypt failed: %v", err)
	}
	if string(plain) != "482910" {
		t.Fatalf("expected 482910, got %q", string(plain))
	}
}
