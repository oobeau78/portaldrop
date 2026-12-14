package main

import (
	"bufio"
	"bytes"
	"crypto/aes"
	"crypto/cipher"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

const (
	defaultRTDBURL = "https://portaldrop-relay-default-rtdb.firebaseio.com"
	defaultAPIKey  = "AIzaSyAtDabKgUfaW3ux8QruQSvmAlaxqAd0Dvk"
)

type PairingConfig struct {
	ProtocolVersion int    `json:"protocolVersion"`
	PairID          string `json:"pairId"`
	MacID           string `json:"macId"`
	MacName         string `json:"macName"`
	PairingKeyB64   string `json:"pairingKeyB64"`
	RTDBUrl         string `json:"rtdbUrl"`
	FirebaseAPIKey  string `json:"firebaseApiKey"`
}

type WireEnvelope struct {
	ProtocolVersion int    `json:"protocolVersion"`
	ID              string `json:"id"`
	Kind            string `json:"kind"`
	SenderID        string `json:"senderId"`
	CreatedAtMs     int64  `json:"createdAtMs"`
	NonceB64        string `json:"nonceB64"`
	CiphertextB64   string `json:"ciphertextB64"`
	MimeType        string `json:"mimeType,omitempty"`
	Filename        string `json:"filename,omitempty"`
}

func randomUUID() string {
	b := make([]byte, 16)
	_, _ = rand.Read(b)
	b[6] = (b[6] & 0x0f) | 0x40
	b[8] = (b[8] & 0x3f) | 0x80
	return fmt.Sprintf("%x-%x-%x-%x-%x", b[0:4], b[4:6], b[6:8], b[8:10], b[10:16])
}

func generateKeyB64() string {
	k := make([]byte, 32)
	_, _ = rand.Read(k)
	return base64.StdEncoding.EncodeToString(k)
}

func sha256Prefix12(s string) string {
	sum := sha256.Sum256([]byte(s))
	return hex.EncodeToString(sum[:])[:12]
}

func decryptAESGCM(nonceB64, ciphertextB64 string, key []byte) ([]byte, error) {
	if len(key) != 32 {
		return nil, errors.New("invalid key length")
	}
	nonce, err := base64.StdEncoding.DecodeString(nonceB64)
	if err != nil {
		return nil, err
	}
	ct, err := base64.StdEncoding.DecodeString(ciphertextB64)
	if err != nil {
		return nil, err
	}
	block, err := aes.NewCipher(key)
	if err != nil {
		return nil, err
	}
	gcm, err := cipher.NewGCM(block)
	if err != nil {
		return nil, err
	}
	return gcm.Open(nil, nonce, ct, nil)
}

func loadOrCreateConfig() PairingConfig {
	cfgDir, _ := os.UserConfigDir()
	dir := filepath.Join(cfgDir, "PortalDrop")
	_ = os.MkdirAll(dir, 0o755)
	path := filepath.Join(dir, "pairing.json")

	if data, err := os.ReadFile(path); err == nil {
		var cfg PairingConfig
		if json.Unmarshal(data, &cfg) == nil && cfg.PairID != "" {
			return cfg
		}
	}
	host, _ := os.Hostname()
	if host == "" {
		host = "Windows PC"
	}
	cfg := PairingConfig{
		ProtocolVersion: 1,
		PairID:          randomUUID(),
		MacID:           randomUUID(),
		MacName:         host,
		PairingKeyB64:   generateKeyB64(),
		RTDBUrl:         defaultRTDBURL,
		FirebaseAPIKey:  defaultAPIKey,
	}
	if b, err := json.MarshalIndent(cfg, "", "  "); err == nil {
		_ = os.WriteFile(path, b, 0o600)
	}
	return cfg
}

type authSession struct {
	IDToken string `json:"idToken"`
	LocalID string `json:"localId"`
}

func signInAnonymously(apiKey string) (*authSession, error) {
	url := fmt.Sprintf("https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=%s", apiKey)
	resp, err := http.Post(url, "application/json", strings.NewReader(`{"returnSecureToken":true}`))
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode >= 300 {
		return nil, fmt.Errorf("firebase auth status %d", resp.StatusCode)
	}
	var sess authSession
	if err := json.NewDecoder(resp.Body).Decode(&sess); err != nil {
		return nil, err
	}
	return &sess, nil
}

func registerMember(cfg PairingConfig, sess *authSession) error {
	base := strings.TrimRight(cfg.RTDBUrl, "/")
	url := fmt.Sprintf("%s/pairs/%s/members/%s.json?auth=%s", base, cfg.PairID, sess.LocalID, sess.IDToken)
	req, _ := http.NewRequest(http.MethodPut, url, strings.NewReader("true"))
	req.Header.Set("Content-Type", "application/json")
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		return err
	}
	resp.Body.Close()
	return nil
}

func deleteInboxMessage(cfg PairingConfig, sess *authSession, id string) {
	base := strings.TrimRight(cfg.RTDBUrl, "/")
	url := fmt.Sprintf("%s/pairs/%s/inbox/mac/%s.json?auth=%s", base, cfg.PairID, id, sess.IDToken)
	req, _ := http.NewRequest(http.MethodDelete, url, nil)
	if resp, err := http.DefaultClient.Do(req); err == nil {
		resp.Body.Close()
	}
}

// Platform-specific clipboard and browser helpers are in platform_windows.go / platform_other.go.

func main() {
	cfg := loadOrCreateConfig()
	key, _ := base64.StdEncoding.DecodeString(cfg.PairingKeyB64)
	home, _ := os.UserHomeDir()
	saveDir := filepath.Join(home, "Downloads", "PortalDrop")
	_ = os.MkdirAll(saveDir, 0o755)

	var seenMu sync.Mutex
	seen := map[string]bool{}

	handleEnvelope := func(env WireEnvelope, via string) {
		seenMu.Lock()
		if seen[env.ID] {
			seenMu.Unlock()
			return
		}
		seen[env.ID] = true
		seenMu.Unlock()

		plain, err := decryptAESGCM(env.NonceB64, env.CiphertextB64, key)
		if err != nil {
			return
		}
		if env.Kind == "ping" {
			fmt.Printf("[%s] Paired with %s\n", via, string(plain))
			return
		}
		switch env.Kind {
		case "screenshot", "photo":
			ext := ".jpg"
			if strings.Contains(strings.ToLower(env.MimeType), "png") {
				ext = ".png"
			}
			outPath := filepath.Join(saveDir, env.ID+ext)
			if os.WriteFile(outPath, plain, 0o644) == nil {
				copyImageWindows(outPath)
				fmt.Printf("[%s] %s copied to clipboard -> %s\n", via, env.Kind, outPath)
			}
		case "otp", "link", "text":
			text := string(plain)
			copyTextWindows(text)
			fmt.Printf("[%s] %s copied to clipboard: %s\n", via, env.Kind, text)
		}
	}

	// Local pairing QR UI + local HTTP receiver on 127.0.0.1:47892
	qrBytes, _ := json.Marshal(cfg)
	mux := http.NewServeMux()
	mux.HandleFunc("/handoff", func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		var env WireEnvelope
		if json.Unmarshal(body, &env) != nil {
			http.Error(w, "bad request", 400)
			return
		}
		handleEnvelope(env, "LOCAL")
		_, _ = w.Write([]byte(`{"ok":true}`))
	})
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		fmt.Fprintf(w, `<!DOCTYPE html><html><head><meta charset="utf-8"><title>PortalDrop for Windows</title>
<style>body{font-family:Segoe UI,sans-serif;background:#F6F7F9;color:#141923;margin:0}header{background:#141923;color:#fff;padding:20px 28px;font-weight:700;font-size:18px}main{max-width:520px;margin:36px auto;background:#fff;border:1px solid #DCE2EB;border-radius:14px;padding:28px;text-align:center}img{border:1px solid #DCE2EB;border-radius:12px;padding:10px;background:#fff}.meta{font-family:Consolas,monospace;font-size:12px;color:#475569;margin-top:12px}</style></head>
<body><header>PortalDrop for Windows &middot; %s</header><main><h2>Pair Your Android Phone</h2>
<p>Open <strong>PortalDrop</strong> on Android &rarr; tap <strong>+ Pair Mac</strong> &rarr; scan this QR code.</p>
<div id="qr"></div><p class="meta">Keep the PortalDrop console window open while working.<br>Screenshots land straight on Ctrl+V and in Downloads\PortalDrop.</p>
<script src="https://api.qrserver.com/v1/create-qr-code/?size=220x220&data=" style="display:none"></script>
<img width="220" height="220" alt="Pairing QR Code" src="https://api.qrserver.com/v1/create-qr-code/?size=220x220&data=%s">
</main></body></html>`, cfg.MacName, base64SafeQuery(string(qrBytes)))
	})

	ln, err := net.Listen("tcp", ":47892")
	if err == nil {
		go func() { _ = http.Serve(ln, mux) }()
	}

	fmt.Println("==========================================")
	fmt.Printf(" PortalDrop for Windows (%s)\n", cfg.MacName)
	fmt.Printf(" Pair Hash: %s\n", sha256Prefix12(cfg.PairID))
	fmt.Println(" Pairing QR Page: http://127.0.0.1:47892")
	fmt.Println("==========================================")
	openBrowser("http://127.0.0.1:47892")

	// Firebase RTDB SSE loop
	for {
		sess, err := signInAnonymously(cfg.FirebaseAPIKey)
		if err != nil {
			time.Sleep(5 * time.Second)
			continue
		}
		_ = registerMember(cfg, sess)
		base := strings.TrimRight(cfg.RTDBUrl, "/")
		sseURL := fmt.Sprintf("%s/pairs/%s/inbox/mac.json?auth=%s", base, cfg.PairID, sess.IDToken)
		req, _ := http.NewRequest(http.MethodGet, sseURL, nil)
		req.Header.Set("Accept", "text/event-stream")
		resp, err := http.DefaultClient.Do(req)
		if err != nil {
			time.Sleep(5 * time.Second)
			continue
		}

		scanner := bufio.NewScanner(resp.Body)
		scanner.Buffer(make([]byte, 64*1024), 10*1024*1024)
		eventType := ""
		for scanner.Scan() {
			line := scanner.Text()
			if strings.HasPrefix(line, "event:") {
				eventType = strings.TrimSpace(strings.TrimPrefix(line, "event:"))
			} else if strings.HasPrefix(line, "data:") && (eventType == "put" || eventType == "patch") {
				raw := strings.TrimSpace(strings.TrimPrefix(line, "data:"))
				var payload struct {
					Path string          `json:"path"`
					Data json.RawMessage `json:"data"`
				}
				if json.Unmarshal([]byte(raw), &payload) != nil || len(payload.Data) == 0 || string(payload.Data) == "null" {
					continue
				}
				if payload.Path == "/" {
					var m map[string]WireEnvelope
					if json.Unmarshal(payload.Data, &m) == nil {
						for _, env := range m {
							if time.Now().UnixMilli()-env.CreatedAtMs <= 600_000 {
								handleEnvelope(env, "RELAY")
							}
							deleteInboxMessage(cfg, sess, env.ID)
						}
					}
				} else {
					var env WireEnvelope
					if json.Unmarshal(payload.Data, &env) == nil && env.ID != "" {
						if time.Now().UnixMilli()-env.CreatedAtMs <= 600_000 {
							handleEnvelope(env, "RELAY")
						}
						deleteInboxMessage(cfg, sess, env.ID)
					}
				}
			}
		}
		resp.Body.Close()
		time.Sleep(3 * time.Second)
	}
}

func base64SafeQuery(raw string) string {
	var buf bytes.Buffer
	for _, b := range []byte(raw) {
		if (b >= 'a' && b <= 'z') || (b >= 'A' && b <= 'Z') || (b >= '0' && b <= '9') || b == '-' || b == '_' || b == '.' || b == '~' {
			buf.WriteByte(b)
		} else {
			fmt.Fprintf(&buf, "%%%02X", b)
		}
	}
	return buf.String()
}
