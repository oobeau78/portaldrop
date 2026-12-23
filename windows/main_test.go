package main

import (
	"encoding/base64"
	"net"
	"strings"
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

func TestOfflineQRSVGGenerationNeverUsesExternalURL(t *testing.T) {
	payload := []byte(`{"protocolVersion":1,"pairId":"68fb6624-91c4-4b1b-a80b-8e0a9af2d9d4","macId":"mac-1","macName":"DESKTOP-WIN11","pairingKeyB64":"QkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkI=","rtdbUrl":"https://portaldrop-relay-default-rtdb.firebaseio.com","firebaseApiKey":"AIzaSyTest","localHost":"192.168.1.42","localPort":47892}`)
	svg, err := renderQRSVG(payload, 228)
	if err != nil {
		t.Fatalf("renderQRSVG failed: %v", err)
	}
	if !strings.HasPrefix(svg, "<svg ") || !strings.HasSuffix(svg, "</svg>") {
		t.Fatalf("unexpected svg output: %s", svg[:40])
	}
	if strings.Contains(svg, "qrserver.com") {
		t.Fatal("QR SVG must never reference third-party qrserver.com")
	}
}

func TestLoopbackRestrictionBlocksLANReadsOfPairingPage(t *testing.T) {
	if !isLoopbackRemoteAddr("127.0.0.1:54321") {
		t.Fatal("expected 127.0.0.1 to be recognized as loopback")
	}
	if !isLoopbackRemoteAddr("[::1]:54321") {
		t.Fatal("expected ::1 to be recognized as loopback")
	}
	if isLoopbackRemoteAddr("192.168.1.55:54321") {
		t.Fatal("expected LAN IP 192.168.1.55 to be rejected for pairing QR page")
	}
}

func TestMDNSAnnouncementPacket(t *testing.T) {
	ip := net.ParseIP("192.168.1.42")
	pkt := buildMDNSAnnouncement("Office PC", "abcdef123456", ip, 47892)
	if len(pkt) < 64 {
		t.Fatalf("expected valid mDNS packet, got %d bytes", len(pkt))
	}
	if !strings.Contains(string(pkt), "pairHash=abcdef123456") {
		t.Fatal("expected TXT record to include pairHash")
	}
}

func TestVersionComparisonAndReleaseParsing(t *testing.T) {
	if !isNewerVersion("v1.0.6", "1.0.5") {
		t.Fatal("expected v1.0.6 > 1.0.5")
	}
	if !isNewerVersion("1.1.0", "1.0.9") {
		t.Fatal("expected 1.1.0 > 1.0.9")
	}
	if isNewerVersion("v1.0.6", "1.0.6") {
		t.Fatal("expected equal versions not to trigger update")
	}
	if isNewerVersion("1.0.5", "1.0.6") {
		t.Fatal("expected older version not to trigger update")
	}

	raw := []byte(`{"tag_name":"v1.0.7","html_url":"https://github.com/oobeau78/portaldrop/releases/tag/v1.0.7","assets":[{"name":"PortalDrop-Windows.exe","browser_download_url":"https://example.com/PortalDrop-Windows.exe"}]}`)
	info := parseReleaseUpdate(raw, "1.0.6")
	if info == nil || info.Version != "1.0.7" || info.DownloadURL != "https://example.com/PortalDrop-Windows.exe" {
		t.Fatalf("unexpected update info: %+v", info)
	}
	if parseReleaseUpdate(raw, "1.0.7") != nil {
		t.Fatal("expected nil when already on latest version")
	}
}
