package main

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"strconv"
	"strings"
	"sync"
	"time"
)

const (
	latestReleaseAPIURL = "https://api.github.com/repos/oobeau78/portaldrop/releases/latest"
	fallbackWinDownload = "https://github.com/oobeau78/portaldrop/releases/latest/download/PortalDrop-Windows.exe"
)

// appVersion is overridden at release build time via:
//
//	-ldflags="-s -w -X main.appVersion=1.0.6"
var appVersion = "1.0.0"

type UpdateInfo struct {
	Version     string
	DownloadURL string
	ReleaseURL  string
}

type updateState struct {
	mu   sync.RWMutex
	info *UpdateInfo
}

func (s *updateState) get() *UpdateInfo {
	s.mu.RLock()
	defer s.mu.RUnlock()
	if s.info == nil {
		return nil
	}
	cp := *s.info
	return &cp
}

func (s *updateState) set(info *UpdateInfo) {
	s.mu.Lock()
	s.info = info
	s.mu.Unlock()
}

func normalizeVersion(raw string) string {
	v := strings.TrimSpace(raw)
	v = strings.TrimPrefix(v, "v")
	v = strings.TrimPrefix(v, "V")
	return v
}

func parseVersionParts(raw string) []int {
	base := normalizeVersion(raw)
	if idx := strings.IndexByte(base, '-'); idx >= 0 {
		base = base[:idx]
	}
	if base == "" {
		return nil
	}
	rawParts := strings.Split(base, ".")
	parts := make([]int, 0, len(rawParts))
	for _, p := range rawParts {
		n, err := strconv.Atoi(p)
		if err != nil {
			continue
		}
		parts = append(parts, n)
	}
	return parts
}

func isNewerVersion(latest, current string) bool {
	lParts := parseVersionParts(latest)
	cParts := parseVersionParts(current)
	n := len(lParts)
	if len(cParts) > n {
		n = len(cParts)
	}
	for i := 0; i < n; i++ {
		l, c := 0, 0
		if i < len(lParts) {
			l = lParts[i]
		}
		if i < len(cParts) {
			c = cParts[i]
		}
		if l != c {
			return l > c
		}
	}
	return false
}

func parseReleaseUpdate(body []byte, currentVersion string) *UpdateInfo {
	var rel struct {
		TagName string `json:"tag_name"`
		HTMLURL string `json:"html_url"`
		Assets  []struct {
			Name               string `json:"name"`
			BrowserDownloadURL string `json:"browser_download_url"`
		} `json:"assets"`
	}
	if err := json.Unmarshal(body, &rel); err != nil {
		return nil
	}
	latest := normalizeVersion(rel.TagName)
	if !isNewerVersion(latest, currentVersion) {
		return nil
	}
	dl := fallbackWinDownload
	for _, a := range rel.Assets {
		if strings.HasSuffix(strings.ToLower(a.Name), ".exe") && a.BrowserDownloadURL != "" {
			dl = a.BrowserDownloadURL
			break
		}
	}
	relURL := rel.HTMLURL
	if relURL == "" {
		relURL = "https://github.com/oobeau78/portaldrop/releases/latest"
	}
	return &UpdateInfo{
		Version:     latest,
		DownloadURL: dl,
		ReleaseURL:  relURL,
	}
}

func checkForUpdateOnce(ctx context.Context, client *http.Client, currentVersion string) *UpdateInfo {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, latestReleaseAPIURL, nil)
	if err != nil {
		return nil
	}
	req.Header.Set("Accept", "application/vnd.github+json")
	req.Header.Set("User-Agent", "PortalDrop-Windows/"+currentVersion)

	resp, err := client.Do(req)
	if err != nil {
		return nil
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil
	}
	var buf [1 << 20]byte
	n := 0
	for n < len(buf) {
		readN, readErr := resp.Body.Read(buf[n:])
		n += readN
		if readErr != nil {
			break
		}
	}
	return parseReleaseUpdate(buf[:n], currentVersion)
}

func startUpdateChecker(ctx context.Context, state *updateState) {
	client := &http.Client{Timeout: 10 * time.Second}
	check := func() {
		reqCtx, cancel := context.WithTimeout(ctx, 10*time.Second)
		defer cancel()
		info := checkForUpdateOnce(reqCtx, client, appVersion)
		if info == nil {
			return
		}
		prev := state.get()
		state.set(info)
		if prev == nil || prev.Version != info.Version {
			fmt.Printf("\n[Update] PortalDrop v%s is available (you have v%s)\n", info.Version, appVersion)
			fmt.Printf("[Update] Download: %s\n\n", info.DownloadURL)
		}
	}

	go func() {
		select {
		case <-time.After(3 * time.Second):
			check()
		case <-ctx.Done():
			return
		}
		ticker := time.NewTicker(24 * time.Hour)
		defer ticker.Stop()
		for {
			select {
			case <-ticker.C:
				check()
			case <-ctx.Done():
				return
			}
		}
	}()
}
