# PortalDrop — Project Notes

## Overview & Stack
- **Product:** PortalDrop by Portal One Agency (`beau@portaloneagency.com`) — Zero-tap Android ↔ Mac & Windows screenshot, photo, link, and 2FA code handoff across multiple paired computers.
- **Package / Bundle IDs:** `com.portaloneagency.portaldrop` (Android, API 36) · `com.portaloneagency.portaldrop.mac` (macOS 14+).
- **Visual System:** **Studio Light-Table** (`DESIGN.md`, `.impeccable/design.json`, `seed:9fa366615e835ce1`).
- **Backend & Web (`firebase/`):** Dedicated Firebase project `portaldrop-relay` (Spark plan), E2EE AES-256-GCM Realtime Database relay (`database.rules.json` deployed), Anonymous Auth enabled, Impeccable landing/download site (`https://portaldrop-relay.web.app` + custom domain `portaldrop.portaloneagency.com`), and WCAG AA Privacy Policy (`/privacy.html`).
- **macOS (`macos/`):** Native Swift 6 menu-bar utility + non-activating bottom-right Corner HUD + Apple Vision OCR + Bonjour `_portaldrop._tcp.` + RTDB SSE. Installed at `/Applications/PortalDrop.app` (266 KB `.zip` hosted on website).
- **Windows (`windows/`):** Cross-compiled Go 1.23 standalone Windows x64 companion (`PortalDrop-1.0.0-Windows.zip`, 2.5 MB, verified against shared AES-256-GCM vector, hosted on website).
- **Android (`android/`):** Native Kotlin + Jetpack Compose Material 3, Android 16 (API 36) `JobScheduler` `TriggerContentUri` screenshot watcher, opt-in `NotificationListenerService` 2FA extractor, Full-HD EXIF-oriented Quick-Snap, Share Sheet, Mac→Phone clipboard polling, Google Play Billing 8.3.0 one-time Pro unlock (`portaldrop_pro_unlock`), and custom Studio Light-Table launcher icon. Signed Play Store release bundle at `android/dist/PortalDrop-1.0.2-signed.aab` (upload keystore stored safely at `~/.portaldrop-keystore/portaldrop-upload.jks`).

## Current Status (Where We Left Off)
- **2026-12-21:**
  - Updated Android (`MainActivity.kt`, `ShareReceiverActivity.kt`, `HomeScreen.kt`, `AndroidManifest.xml`, `build.gradle.kts`, unit tests) and macOS (`CornerHUDPanel.swift`, `MenuBarPopoverView.swift`, `PortalDropApp.swift`), and refreshed `firebase/public/downloads/PortalDrop-1.0.0-macOS.zip`.
- **2026-12-04:**
  - Verified live on Beau's MacBook Air + Pixel 10 Pro: zero-tap screenshots (~1s), Apple Vision OCR, full-HD Quick-Snap, Share Sheet photos/links, real-world zero-tap 2FA login code handoff, and E2EE Firebase RTDB cellular relay.
  - Built and deployed Impeccable landing page (0 detector findings) with Mac + Windows downloads.
  - Built and verified signed Play Store bundle (`android/dist/PortalDrop-1.0.2-signed.aab`, `versionCode = 3`, `versionName = "1.0.2"`, API 36, Play Billing 8.3.0) with Free (local Wi-Fi, 1 computer) + one-time Pro unlock (`portaldrop_pro_unlock`, \$3.99 launch / \$4.99 standard).
  - Registered `portaldrop.portaloneagency.com` custom domain in Firebase Hosting and adding CNAME in Squarespace Domains.

## Next Steps
1. Click **Verify** in Firebase Hosting once `portaldrop.portaloneagency.com` CNAME propagates (auto-provisions SSL).
2. Upload `android/dist/PortalDrop-1.0.2-signed.aab` into Portal One Agency's Google Play Console as a **Free** app, create the one-time in-app product **`portaldrop_pro_unlock`** priced at **\$3.99** (launch) → **\$4.99** (standard), and use `https://portaldrop.portaloneagency.com/privacy.html` as the Privacy Policy URL.
3. Back up `~/.portaldrop-keystore/portaldrop-upload.jks` and `keystore.properties` to a secure password manager/vault (required for all future Play Store updates).
4. Optional v1.1: Apple Developer notarization for macOS `.dmg` and Pro tier gating.
