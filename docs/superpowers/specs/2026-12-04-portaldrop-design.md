# PortalDrop — Design Document

**Date:** 2026-12-04  
**Publisher:** Portal One Agency (`beau@portaloneagency.com`)  
**Package / Bundle IDs:** `com.portaloneagency.portaldrop` (Android) · `com.portaloneagency.portaldrop.mac` (macOS)  
**Status:** Ready for User Approval  
**Project Size:** Full Multi-Platform Project (Native macOS App + Native Android App + Dedicated Firebase E2EE Relay)

---

## 1. Intent & Why

Millions of developers, creators, and everyday users pair a **Mac** (often both a Home Mac and a Work Mac) with an **Android phone** and constantly hit the ecosystem wall when moving screenshots, quick photos, links, and 2FA codes. The usual workaround (take screenshot → open Google Drive → upload → wait → download on Mac → paste) breaks focus dozens of times a day.

**PortalDrop** eliminates that friction immediately for Beau's daily workflow across his Home and Work Macs, while being engineered from day one to **Google Play Store (Agency Console) and consumer macOS release standards** so it can launch as Portal One Agency's first standalone commercial app (with a clean future **Free: Local Wi-Fi** vs. **Pro: Works Anywhere Cloud Relay + Pro Polish** model).

---

## 2. Goals, Non-Goals, and Anti-Goals

### Goals
1. **Zero-Tap Android Screenshots → Mac Clipboard + Corner HUD:** Taking a screenshot on Android automatically delivers it to the active paired Mac in ~1–2s (local Wi-Fi) or ~2–4s (cloud relay), copies it straight to `NSPasteboard` (`Cmd+V` ready), and pops up a non-focus-stealing floating corner preview (drag-and-drop, one-click on-device Apple Vision OCR "Copy Text", or dismiss).
2. **1-Tap Photos ("Continuity Camera" Style & Share Sheet):** Capture a quick photo inside the Android app and send it straight to the Mac clipboard without cluttering the phone's gallery—or tap Share on any existing gallery photo to send it immediately.
3. **Two-Way Links & Text:** Share a URL or snippet from Android → Mac clipboard + HUD with one-click "Open in Browser"; send clipboard/link from Mac menu bar (or hotkey) → Android notification with one-tap Open / Copy.
4. **Zero-Tap 2FA Code Handoff (Opt-In):** Because Android 10+ blocks silent background clipboard reads, PortalDrop uses an opt-in Android `NotificationListenerService` to detect incoming 2FA/OTP codes from SMS or authenticator notifications and automatically push **only the extracted code** straight to the Mac clipboard + HUD toast.
5. **Multi-Mac Support (Home + Work):** One Android phone can pair with multiple Macs (e.g., *Home Mac* and *Work Mac*). By default, **Auto (Local)** delivers to whichever paired Mac is reachable on the current Wi-Fi; when remote/on cellular, it routes to the selected active target Mac (or all online Macs, each with its own isolated inbox so one Mac never consumes another Mac's messages).
6. **Hybrid Local-First + Cloud Relay Transport:** Always tries direct local Wi-Fi transfer first (sub-second, $0 server cost), and automatically falls back to an **End-to-End Encrypted (E2EE) Firebase Realtime Database Relay** when on cellular, airport Wi-Fi, or isolated office Wi-Fi.
7. **Google Play Store & Consumer-Ready Build:** QR-code pairing, guided permission onboarding, Android 15 (API 35) Play-compliant background triggers, and Gradle builds producing both debug `.apk` (instant USB/sideload testing) and signed release `.aab` (Google Play Console).

### Non-Goals (Out of Scope for v1)
- SMS conversation mirroring or replying to texts from Mac.
- Full Android file-system browsing or bulk folder synchronization.
- General notification mirroring (only opt-in 2FA code extraction).
- Screen mirroring / remote phone control.
- Windows or Linux desktop apps (macOS + Android only in v1).
- Live Stripe / Google Play Billing paywall in v1 MVP (keep clean tier/capability boundaries in code so Pro gating can be turned on later without refactoring).

### Anti-Goals (Failure Conditions Even If It Technically Works)
- Requiring manual taps on the phone for screenshots or 2FA codes.
- Failing silently when switching between Home Wi-Fi, Work Wi-Fi, cellular, or airport Wi-Fi.
- Hitting Android 15's 6-hour `dataSync` foreground service limit and silently dying mid-day.
- One paired Mac consuming and deleting a message intended for the other Mac.
- Leaving unencrypted screenshots or 2FA codes readable in the cloud.
- Cluttering the Mac disk or Firebase with permanent copies of temporary screenshots.
- Feeling like a clunky web wrapper instead of a crisp, tiny native Mac menu-bar utility.

---

## 3. Approaches Considered

| Approach | Summary | Trade-offs | Decision |
| :--- | :--- | :--- | :--- |
| **1. Native Mac (Swift/SwiftUI) + Native Android (Kotlin/Compose) + Hybrid Wi-Fi / Firebase RTDB Relay** | Two focused native apps sharing a simple AES-256-GCM wire protocol. Mac built with Swift 6 (`NSPasteboard`, `NSPanel` HUD, Bonjour, Apple Vision OCR, `URLSession` SSE). Android built with Kotlin + Jetpack Compose (`JobScheduler` `TriggerContentUri`, `NotificationListenerService`, Share Sheet, CameraX). | Two small codebases instead of one, *but* every core feature depends on deep OS hooks where native is simpler, faster, Play Store-compliant, lower battery/RAM, and feels like a real paid Mac utility. | **Selected** |
| **2. Flutter Cross-Platform + Native Platform Channels** | Single Dart UI codebase for Mac + Android with Swift/Kotlin plugins for OS hooks. | Still requires writing Swift + Kotlin for all core hooks anyway, requires installing Flutter + full Xcode, and produces heavier (~50 MB) less Mac-native menu-bar apps. | Rejected |
| **3. Native Mac + Android PWA** | Swift Mac app paired with an installable Android web app via Firebase. | Browsers cannot watch Android's Screenshots folder or read 2FA notifications in the background—eliminating the two killer features. | Rejected |

---

## 4. Technical Architecture Calls (Made by Architect — Review & Override Anytime)

1. **Firebase Realtime Database (Free Spark Plan) over Firestore + Cloud Storage:**
   - Avoids needing a Blaze billing plan or Cloud Functions for v1.
   - Supports native HTTP REST + Server-Sent Events (`text/event-stream`) over `URLSession` on macOS—meaning the macOS app compiles cleanly with **bare Swift 6 (`swift build`, no full Xcode needed)** and zero heavy C++/gRPC Firebase SDK dependencies, keeping the Mac app tiny (~5 MB).
   - Compressed WebP/PNG screenshots (~150–600 KB) fit comfortably within RTDB's 10 MB write limit. Each Mac deletes its own inbox message immediately on receipt, and clients sweep any undelivered message older than 10 minutes on connect/send.
2. **Android 15 (API 35) Play Store-First Background Triggers (No 6-Hour `dataSync` Timeout):**
   - **Screenshots:** Uses Android's OS-native `JobScheduler` with `TriggerContentUri` on `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` (zero foreground service needed, zero 6-hour Android 15 timeout, minimal battery impact, Play Store-compliant).
   - **2FA Codes:** Uses Android's OS-bound `NotificationListenerService` (kept alive by the OS itself once the user grants opt-in Notification Access—no foreground service needed).
   - **Mac → Android Links/Text:** Delivered via Realtime Database listener while connected (with optional Firebase Cloud Messaging push notification for instant wake-up when the phone is sleeping).
3. **End-to-End Encryption (E2EE):**
   - Each Mac–Android pair has its own unique `pairId` and 256-bit `pairingKey` transferred once via QR code.
   - Every payload (image bytes, link, text, 2FA code) is encrypted on-device with **AES-256-GCM** before leaving the device (both on Local Wi-Fi and over Firebase RTDB). Firebase never sees plaintext screenshots or 2FA codes.
   - Firebase Anonymous Auth + RTDB Security Rules scope every `pairs/{pairId}` node strictly to its paired device UIDs.
4. **Dedicated Standalone Firebase Project:**
   - Created fresh (e.g., `portaldrop-relay`) on the free Spark plan so it is completely isolated from church and client projects and ready for commercial deployment.

---

## 5. Multi-Mac Pairing & System Flows

### 5.1 Multi-Mac Pairing (QR Code)
1. **Mac:** User opens PortalDrop menu-bar popover → clicks **Pair Android Phone**. Mac generates `{ pairId, macId, macName, pairingKey (32-byte base64), rtdbUrl, protocolVersion: 1 }` and displays a QR code.
2. **Android:** User opens PortalDrop → taps **+ Pair a Mac** → scans QR code → stores that Mac's credentials securely in Android EncryptedSharedPreferences/Keystore. User can repeat this on **Home Mac**, **Work Mac**, or any additional Mac.
3. **Handshake:** Android registers its Firebase Anonymous Auth UID on `pairs/{pairId}` and sends an encrypted `ping` (local Wi-Fi first, then RTDB). Mac replies `pong` and transitions to **Connected**.

### 5.2 Multi-Mac Routing & Hybrid Transport
- **Android Target Selector:** Clean pill at top of the Android app: **`Auto (Local Mac)`** *(default)*, **`Home Mac`**, **`Work Mac`**, or **`All Paired Macs`**.
- **Path 1 — Local Wi-Fi (Primary):**
  - Each Mac advertises `_portaldrop._tcp.` via Bonjour (`NWListener` on an ephemeral local port, publishing a hashed `pairId` in TXT—never the key).
  - Android discovers paired Macs on the current Wi-Fi via `NsdManager`. In `Auto` mode, if one paired Mac is reachable on local Wi-Fi, Android encrypts and POSTs directly to it (~1.5s connect timeout) for sub-second $0 transfer.
- **Path 2 — Cloud Relay Fallback (Cellular / Airport / Isolated Wi-Fi):**
  - If the target Mac isn't reachable on local Wi-Fi, Android writes the AES-256-GCM encrypted message to that Mac's dedicated inbox: `pairs/{pairId}/inbox/mac/{msgId}`.
  - Because each paired Mac has its own `pairId` and inbox path, **Home Mac and Work Mac never interfere with or delete each other's messages**.
  - The receiving Mac's SSE stream receives the message immediately, decrypts it, injects into clipboard + corner HUD, and deletes `pairs/{pairId}/inbox/mac/{msgId}`.
- **Mac → Android (Links & Text):**
  - Mac encrypts payload and writes to `pairs/{pairId}/inbox/android/{msgId}` (and/or triggers local/FCM notification). Android posts an actionable notification (`Open Link` / `Copy`) and deletes the message on receipt.

### 5.3 macOS App Design (Swift / SwiftUI)
- **Menu-Bar Utility (`LSUIElement = true`):** Crisp monochrome SF Symbol icon in the macOS menu bar (subtle pulse on incoming item).
- **Menu-Bar Popover:**
  - Status header: Paired phone name + live badge (`Local Wi-Fi` / `Cloud Relay` / `Not Paired`).
  - Quick action: **Send Mac Clipboard to Phone** button (plus configurable global hotkey).
  - Recent Handoff History (last 15 items): thumbnail/snippet + timestamp; click to re-copy, drag image straight into any app, or delete.
  - Settings: Launch at Login, Auto-Copy to Clipboard toggle, Corner HUD duration (default 6s), Auto-delete local cache after 24h, Pair / Unpair.
- **Floating Corner HUD (`NSPanel`, `.nonactivatingPanel`):**
  - Pops up in bottom-right corner without stealing keyboard focus.
  - **Image (Screenshot/Photo):** Preview thumbnail, *"Copied to Clipboard"*, draggable directly into Slack/Antigravity/Docs/Browser, **Copy Text (OCR)** button powered by on-device Apple `Vision` (`VNRecognizeTextRequest`), and dismiss (`✕`). Hovering pauses auto-dismiss.
  - **2FA Code:** Bold monospaced code (e.g., `482 910`), *"Copied to Clipboard"*, dismiss.
  - **Link:** Domain + URL preview, **Open** button + *"Copied"*.
- **Local Cache:** Stored in `~/Library/Caches/PortalDrop/`, auto-pruned after 24 hours.

### 5.4 Android App Design (Kotlin + Jetpack Compose, Material 3)
- **Main Screen:**
  - **Paired Macs Strip:** Shows paired Macs (`Home Mac`, `Work Mac`) with live Local/Cloud badge, 1-tap target selector (`Auto` / specific Mac), and `+ Pair Mac` button.
  - **Primary Actions:**
    - **Quick-Snap Photo** — captures photo via CameraX into temp cache, compresses & encrypts, sends straight to Mac clipboard/HUD, deletes temp file (zero gallery clutter).
    - **Send Clipboard** — 1-tap send of current Android clipboard text/link to Mac.
  - **Automation Toggles** (each with clear permission status & 1-line explanation):
    - **Auto-Send Screenshots** (`JobScheduler` `TriggerContentUri` on `MediaStore`; filters for `Screenshots` paths, deduplicates by URI/size/timestamp, ignores files >15s old).
    - **Auto-Send 2FA Codes** (opt-in `NotificationListenerService`; strict regex requiring 4–8 digits paired with verification keywords; transmits *only* the extracted code).
  - **Recent Activity List:** Last 15 sent/received items (tap to re-send or open).
- **Android Share Sheet (`ACTION_SEND`):** Accepts `image/*` and `text/plain`, sends immediately in background with a brief toast, and closes cleanly without interrupting the user's current app.

---

## 6. Decisions Left to the Builder

- Exact repository folder layout (`macos/`, `android/`, `firebase/`).
- Exact Gradle/Kotlin/Compose dependency versions and SwiftPM package layout.
- Exact AES-256-GCM wire envelope JSON schema and WebP/PNG compression tuning.
- Exact 2FA regex test suite and screenshot deduplication window tuning.
- Exact Firebase RTDB Security Rules implementation and Privacy Policy static page hosted via Firebase Hosting.
- Exact macOS menu-bar SF Symbol icon and HUD animation details.
