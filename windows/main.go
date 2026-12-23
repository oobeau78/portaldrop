package main

import (
	"bufio"
	"context"
	"crypto/aes"
	"crypto/cipher"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"html"
	"io"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"
)

const (
	defaultRTDBURL    = "https://portaldrop-relay-default-rtdb.firebaseio.com"
	defaultAPIKey     = "AIzaSyAtDabKgUfaW3ux8QruQSvmAlaxqAd0Dvk"
	localListenPort   = 47892
	maxLocalBodyBytes = 10 << 20 // 10 MB cap against LAN memory DoS
)

type PairingConfig struct {
	ProtocolVersion int    `json:"protocolVersion"`
	PairID          string `json:"pairId"`
	MacID           string `json:"macId"`
	MacName         string `json:"macName"`
	PairingKeyB64   string `json:"pairingKeyB64"`
	RTDBUrl         string `json:"rtdbUrl"`
	FirebaseAPIKey  string `json:"firebaseApiKey"`
	LocalHost       string `json:"localHost,omitempty"`
	LocalPort       int    `json:"localPort,omitempty"`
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

func configDirPath() string {
	cfgDir, err := os.UserConfigDir()
	if err != nil || cfgDir == "" {
		cfgDir = "."
	}
	dir := filepath.Join(cfgDir, "PortalDrop")
	_ = os.MkdirAll(dir, 0o700)
	return dir
}

func newPairingConfig() PairingConfig {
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
		LocalPort:       localListenPort,
	}
	if ip4 := detectPrimaryLANIPv4(); ip4 != nil {
		cfg.LocalHost = ip4.String()
	}
	return cfg
}

func saveConfig(cfg PairingConfig) {
	path := filepath.Join(configDirPath(), "pairing.json")
	if b, err := json.MarshalIndent(cfg, "", "  "); err == nil {
		_ = os.WriteFile(path, b, 0o600)
	}
}

func loadOrCreateConfig() PairingConfig {
	path := filepath.Join(configDirPath(), "pairing.json")
	if data, err := os.ReadFile(path); err == nil {
		var cfg PairingConfig
		if json.Unmarshal(data, &cfg) == nil && cfg.PairID != "" && cfg.PairingKeyB64 != "" {
			cfg.LocalPort = localListenPort
			if ip4 := detectPrimaryLANIPv4(); ip4 != nil {
				cfg.LocalHost = ip4.String()
			}
			return cfg
		}
	}
	cfg := newPairingConfig()
	saveConfig(cfg)
	return cfg
}

type authSession struct {
	IDToken      string `json:"idToken"`
	RefreshToken string `json:"refreshToken"`
	LocalID      string `json:"localId"`
	ExpiresAtMs  int64  `json:"expiresAtMs"`
}

func authFilePath(apiKey string) string {
	return filepath.Join(configDirPath(), "auth-"+sha256Prefix12(apiKey)+".json")
}

func loadPersistedAuth(apiKey string) *authSession {
	data, err := os.ReadFile(authFilePath(apiKey))
	if err != nil {
		return nil
	}
	var sess authSession
	if json.Unmarshal(data, &sess) != nil || sess.LocalID == "" {
		return nil
	}
	return &sess
}

func savePersistedAuth(apiKey string, sess *authSession) {
	if sess == nil {
		return
	}
	if b, err := json.MarshalIndent(sess, "", "  "); err == nil {
		_ = os.WriteFile(authFilePath(apiKey), b, 0o600)
	}
}

var restHTTPClient = &http.Client{Timeout: 15 * time.Second}

func refreshFirebaseToken(apiKey, refreshToken string) (*authSession, error) {
	endpoint := fmt.Sprintf("https://securetoken.googleapis.com/v1/token?key=%s", apiKey)
	form := url.Values{}
	form.Set("grant_type", "refresh_token")
	form.Set("refresh_token", refreshToken)

	resp, err := restHTTPClient.Post(endpoint, "application/x-www-form-urlencoded", strings.NewReader(form.Encode()))
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode >= 300 {
		return nil, fmt.Errorf("firebase token refresh status %d", resp.StatusCode)
	}

	var decoded struct {
		IDToken      string `json:"id_token"`
		RefreshToken string `json:"refresh_token"`
		UserID       string `json:"user_id"`
		ExpiresIn    string `json:"expires_in"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&decoded); err != nil {
		return nil, err
	}
	if decoded.IDToken == "" || decoded.UserID == "" {
		return nil, errors.New("empty token refresh response")
	}
	ttlSec, err := strconv.ParseInt(decoded.ExpiresIn, 10, 64)
	if err != nil || ttlSec <= 0 {
		ttlSec = 3600
	}
	nextRefresh := decoded.RefreshToken
	if nextRefresh == "" {
		nextRefresh = refreshToken
	}
	return &authSession{
		IDToken:      decoded.IDToken,
		RefreshToken: nextRefresh,
		LocalID:      decoded.UserID,
		ExpiresAtMs:  time.Now().UnixMilli() + ttlSec*1000,
	}, nil
}

func signUpAnonymously(apiKey string) (*authSession, error) {
	endpoint := fmt.Sprintf("https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=%s", apiKey)
	resp, err := restHTTPClient.Post(endpoint, "application/json", strings.NewReader(`{"returnSecureToken":true}`))
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode >= 300 {
		return nil, fmt.Errorf("firebase auth status %d", resp.StatusCode)
	}
	var decoded struct {
		IDToken      string `json:"idToken"`
		RefreshToken string `json:"refreshToken"`
		LocalID      string `json:"localId"`
		ExpiresIn    string `json:"expiresIn"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&decoded); err != nil {
		return nil, err
	}
	ttlSec, err := strconv.ParseInt(decoded.ExpiresIn, 10, 64)
	if err != nil || ttlSec <= 0 {
		ttlSec = 3600
	}
	return &authSession{
		IDToken:      decoded.IDToken,
		RefreshToken: decoded.RefreshToken,
		LocalID:      decoded.LocalID,
		ExpiresAtMs:  time.Now().UnixMilli() + ttlSec*1000,
	}, nil
}

func validFirebaseSession(apiKey string, forceRefresh bool) (*authSession, error) {
	persisted := loadPersistedAuth(apiKey)
	if !forceRefresh && persisted != nil && persisted.IDToken != "" && persisted.ExpiresAtMs-time.Now().UnixMilli() > 120_000 {
		return persisted, nil
	}
	if persisted != nil && persisted.RefreshToken != "" {
		if refreshed, err := refreshFirebaseToken(apiKey, persisted.RefreshToken); err == nil {
			savePersistedAuth(apiKey, refreshed)
			return refreshed, nil
		}
	}
	fresh, err := signUpAnonymously(apiKey)
	if err != nil {
		return nil, err
	}
	savePersistedAuth(apiKey, fresh)
	return fresh, nil
}

func registerMember(cfg PairingConfig, sess *authSession) error {
	base := strings.TrimRight(cfg.RTDBUrl, "/")
	endpoint := fmt.Sprintf("%s/pairs/%s/members/%s.json?auth=%s", base, cfg.PairID, sess.LocalID, sess.IDToken)
	req, _ := http.NewRequest(http.MethodPut, endpoint, strings.NewReader("true"))
	req.Header.Set("Content-Type", "application/json")
	resp, err := restHTTPClient.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode >= 300 {
		return fmt.Errorf("register member status %d", resp.StatusCode)
	}
	return nil
}

func deleteInboxMessage(cfg PairingConfig, sess *authSession, id string) {
	base := strings.TrimRight(cfg.RTDBUrl, "/")
	endpoint := fmt.Sprintf("%s/pairs/%s/inbox/mac/%s.json?auth=%s", base, cfg.PairID, id, sess.IDToken)
	req, _ := http.NewRequest(http.MethodDelete, endpoint, nil)
	if resp, err := restHTTPClient.Do(req); err == nil {
		resp.Body.Close()
	}
}

func isLoopbackRemoteAddr(remoteAddr string) bool {
	host, _, err := net.SplitHostPort(remoteAddr)
	if err != nil {
		host = remoteAddr
	}
	ip := net.ParseIP(strings.Trim(host, "[]"))
	return ip != nil && ip.IsLoopback()
}

// Platform-specific clipboard and browser helpers are in platform_windows.go / platform_other.go.

func main() {
	var cfgMu sync.RWMutex
	cfg := loadOrCreateConfig()
	keyBytes, _ := base64.StdEncoding.DecodeString(cfg.PairingKeyB64)

	home, _ := os.UserHomeDir()
	saveDir := filepath.Join(home, "Downloads", "PortalDrop")
	_ = os.MkdirAll(saveDir, 0o755)

	var seenMu sync.Mutex
	seen := map[string]bool{}
	var seenOrder []string

	mdnsCtx, mdnsCancel := context.WithCancel(context.Background())
	startMDNSAdvertiser(mdnsCtx, cfg.MacName, sha256Prefix12(cfg.PairID), localListenPort)

	var updates updateState
	startUpdateChecker(context.Background(), &updates)

	var relayCancelMu sync.Mutex
	var relayStreamCancel context.CancelFunc

	handleEnvelope := func(env WireEnvelope, via string) {
		if env.ID == "" {
			return
		}
		seenMu.Lock()
		if seen[env.ID] {
			seenMu.Unlock()
			return
		}
		seen[env.ID] = true
		seenOrder = append(seenOrder, env.ID)
		if len(seenOrder) > 200 {
			oldest := seenOrder[0]
			seenOrder = seenOrder[1:]
			delete(seen, oldest)
		}
		seenMu.Unlock()

		cfgMu.RLock()
		activeKey := keyBytes
		cfgMu.RUnlock()

		plain, err := decryptAESGCM(env.NonceB64, env.CiphertextB64, activeKey)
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
			safeID := sanitizeDNSLabel(env.ID)
			outPath := filepath.Join(saveDir, safeID+ext)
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

	mux := http.NewServeMux()
	mux.HandleFunc("/handoff", func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
			return
		}
		body, err := io.ReadAll(io.LimitReader(r.Body, maxLocalBodyBytes+1))
		if err != nil || len(body) > maxLocalBodyBytes {
			http.Error(w, "payload too large", http.StatusRequestEntityTooLarge)
			return
		}
		var env WireEnvelope
		if json.Unmarshal(body, &env) != nil {
			http.Error(w, "bad request", http.StatusBadRequest)
			return
		}
		handleEnvelope(env, "LOCAL")
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"ok":true}`))
	})

	mux.HandleFunc("/rotate", func(w http.ResponseWriter, r *http.Request) {
		if !isLoopbackRemoteAddr(r.RemoteAddr) {
			http.Error(w, "forbidden", http.StatusForbidden)
			return
		}
		if r.Method != http.MethodPost {
			http.Redirect(w, r, "/", http.StatusSeeOther)
			return
		}
		fresh := newPairingConfig()
		freshKey, _ := base64.StdEncoding.DecodeString(fresh.PairingKeyB64)
		saveConfig(fresh)

		cfgMu.Lock()
		cfg = fresh
		keyBytes = freshKey
		cfgMu.Unlock()

		seenMu.Lock()
		seen = map[string]bool{}
		seenOrder = nil
		seenMu.Unlock()

		mdnsCancel()
		mdnsCtx, mdnsCancel = context.WithCancel(context.Background())
		startMDNSAdvertiser(mdnsCtx, fresh.MacName, sha256Prefix12(fresh.PairID), localListenPort)

		relayCancelMu.Lock()
		if relayStreamCancel != nil {
			relayStreamCancel()
		}
		relayCancelMu.Unlock()

		http.Redirect(w, r, "/", http.StatusSeeOther)
	})

	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		// Strictly restrict pairing QR code & private AES-256 key page to localhost!
		if !isLoopbackRemoteAddr(r.RemoteAddr) {
			http.Error(w, "forbidden", http.StatusForbidden)
			return
		}
		if r.URL.Path != "/" {
			http.NotFound(w, r)
			return
		}

		cfgMu.RLock()
		snapshot := cfg
		cfgMu.RUnlock()

		if ip4 := detectPrimaryLANIPv4(); ip4 != nil {
			snapshot.LocalHost = ip4.String()
			snapshot.LocalPort = localListenPort
		}

		qrBytes, _ := json.Marshal(snapshot)
		qrSVG, err := renderQRSVG(qrBytes, 228)
		if err != nil {
			http.Error(w, "failed to render QR code", http.StatusInternalServerError)
			return
		}

		updateBanner := ""
		if u := updates.get(); u != nil {
			updateBanner = fmt.Sprintf(
				`<div style="background:#FEF3C7;color:#92400E;padding:10px 20px;font-size:13px;font-weight:600;display:flex;justify-content:center;gap:12px;align-items:center;border-bottom:1px solid #FDE68A"><span>Update available: v%s (installed v%s)</span><a href="%s" target="_blank" rel="noopener noreferrer" style="color:#92400E;text-decoration:underline;font-weight:700">Download &rarr;</a></div>`,
				html.EscapeString(u.Version),
				html.EscapeString(appVersion),
				html.EscapeString(u.DownloadURL),
			)
		}

		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		w.Header().Set("Cache-Control", "no-store")
		fmt.Fprintf(w, `<!DOCTYPE html><html><head><meta charset="utf-8"><title>PortalDrop for Windows</title>
<style>body{font-family:Segoe UI,sans-serif;background:#F6F7F9;color:#111621;margin:0}header{background:#111621;color:#fff;padding:18px 28px;font-weight:700;font-size:18px;display:flex;justify-content:space-between;align-items:center}main{max-width:520px;margin:36px auto;background:#fff;border:1px solid #DCE2EB;border-radius:14px;padding:28px;text-align:center}.qr-wrap{display:inline-block;border:1px solid #DCE2EB;border-radius:12px;padding:10px;background:#fff;margin:10px 0}.meta{font-family:Consolas,monospace;font-size:12px;color:#3D4A5C;margin-top:12px;line-height:1.6}button{margin-top:16px;background:transparent;border:1px solid #DCE2EB;color:#0F766E;font-weight:600;padding:7px 14px;border-radius:8px;cursor:pointer}button:hover{background:#F0FDFA}</style></head>
<body><header><span>PortalDrop for Windows &middot; %s</span><span style="font-family:Consolas,monospace;font-size:12px;color:#5EEAD4">v%s &middot; E2EE LOCAL + RELAY</span></header>%s<main><h2>Pair Your Android Phone</h2>
<p>Open <strong>PortalDrop</strong> on Android &rarr; tap <strong>+ Pair Computer</strong> &rarr; scan this QR code.</p>
<div class="qr-wrap">%s</div>
<p class="meta">Pair ID Hash: %s &middot; 100%% Offline Local QR (AES-256-GCM)<br>Keep the PortalDrop window open while working.<br>Screenshots land straight on Ctrl+V and in Downloads\PortalDrop.</p>
<form method="POST" action="/rotate"><button type="submit">Rotate Pairing Key</button></form>
</main></body></html>`, html.EscapeString(snapshot.MacName), html.EscapeString(appVersion), updateBanner, qrSVG, sha256Prefix12(snapshot.PairID))
	})

	ln, err := net.Listen("tcp", fmt.Sprintf(":%d", localListenPort))
	if err == nil {
		srv := &http.Server{
			Handler:           mux,
			ReadHeaderTimeout: 5 * time.Second,
			ReadTimeout:       15 * time.Second,
			WriteTimeout:      15 * time.Second,
		}
		go func() { _ = srv.Serve(ln) }()
	}

	fmt.Println("==========================================")
	fmt.Printf(" PortalDrop for Windows v%s (%s)\n", appVersion, cfg.MacName)
	fmt.Printf(" Pair Hash: %s (mDNS _portaldrop._tcp + LAN :%d)\n", sha256Prefix12(cfg.PairID), localListenPort)
	fmt.Printf(" Pairing QR Page: http://127.0.0.1:%d\n", localListenPort)
	fmt.Println("==========================================")
	openBrowser(fmt.Sprintf("http://127.0.0.1:%d", localListenPort))

	// Firebase RTDB SSE loop with persistent refreshToken + 55-min rotation + auth_revoked handling
	registeredPairKey := ""
	forceTokenRefresh := false

	for {
		cfgMu.RLock()
		activeCfg := cfg
		cfgMu.RUnlock()

		sess, err := validFirebaseSession(activeCfg.FirebaseAPIKey, forceTokenRefresh)
		forceTokenRefresh = false
		if err != nil {
			time.Sleep(5 * time.Second)
			continue
		}

		memberKey := activeCfg.PairID + ":" + sess.LocalID
		if registeredPairKey != memberKey {
			if err := registerMember(activeCfg, sess); err != nil {
				forceTokenRefresh = true
				time.Sleep(5 * time.Second)
				continue
			}
			registeredPairKey = memberKey
		}

		ttlUntilRefresh := time.Until(time.UnixMilli(sess.ExpiresAtMs)) - 2*time.Minute
		if ttlUntilRefresh < 30*time.Second {
			ttlUntilRefresh = 30 * time.Second
		}
		streamCtx, cancelStream := context.WithTimeout(context.Background(), ttlUntilRefresh)
		relayCancelMu.Lock()
		relayStreamCancel = cancelStream
		relayCancelMu.Unlock()

		base := strings.TrimRight(activeCfg.RTDBUrl, "/")
		sseURL := fmt.Sprintf("%s/pairs/%s/inbox/mac.json?auth=%s", base, activeCfg.PairID, sess.IDToken)
		req, _ := http.NewRequestWithContext(streamCtx, http.MethodGet, sseURL, nil)
		req.Header.Set("Accept", "text/event-stream")

		resp, err := http.DefaultClient.Do(req)
		if err != nil {
			cancelStream()
			time.Sleep(5 * time.Second)
			continue
		}
		if resp.StatusCode == http.StatusUnauthorized || resp.StatusCode == http.StatusForbidden {
			resp.Body.Close()
			cancelStream()
			forceTokenRefresh = true
			registeredPairKey = ""
			time.Sleep(2 * time.Second)
			continue
		}
		if resp.StatusCode >= 300 {
			resp.Body.Close()
			cancelStream()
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
				if eventType == "auth_revoked" || eventType == "cancel" {
					forceTokenRefresh = true
					if eventType == "cancel" {
						registeredPairKey = ""
					}
					break
				}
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
							deleteInboxMessage(activeCfg, sess, env.ID)
						}
					}
				} else {
					var env WireEnvelope
					if json.Unmarshal(payload.Data, &env) == nil && env.ID != "" {
						if time.Now().UnixMilli()-env.CreatedAtMs <= 600_000 {
							handleEnvelope(env, "RELAY")
						}
						deleteInboxMessage(activeCfg, sess, env.ID)
					}
				}
			}
		}
		resp.Body.Close()
		cancelStream()
		time.Sleep(1 * time.Second)
	}
}
