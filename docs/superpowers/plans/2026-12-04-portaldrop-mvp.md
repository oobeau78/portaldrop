# PortalDrop MVP Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build PortalDrop v1—a native macOS menu-bar & corner-HUD utility (Swift 6 / SwiftUI + AppKit), a Play Store-ready native Android companion app (Kotlin / Jetpack Compose, API 35), and a dedicated Spark-plan Firebase Realtime Database E2EE relay—styled in the approved **Studio Light-Table** visual world.

**Architecture:** Both native apps share an identical AES-256-GCM encrypted JSON wire envelope and QR-code pairing payload so each paired Mac (*Home Mac*, *Work Mac*) has an isolated `pairId`, 256-bit `pairingKey`, and inbox path. Android always tries direct local Wi-Fi discovery (`_portaldrop._tcp.` via NSD/Bonjour, 1.5s timeout) first and seamlessly falls back to Firebase Realtime Database (`pairs/{pairId}/inbox/mac/{msgId}`); macOS listens via Bonjour `NWListener` + `URLSession` SSE streaming, injects incoming payloads straight into `NSPasteboard`, pops a non-activating bottom-right Light-Table HUD with Apple Vision OCR, and deletes the relay message immediately upon receipt.

**Tech Stack:**
- **Backend / Relay (`firebase/`):** Dedicated Firebase project (`portaldrop-relay`, Spark plan), Firebase Realtime Database (`database.rules.json`), Firebase Anonymous Auth, Firebase Hosting (`public/privacy.html` for Google Play).
- **macOS (`macos/`):** Swift 6.1.2 SwiftPM (`swift build` / `swift test`), SwiftUI + AppKit (`NSStatusItem`, `NSPanel`, `NSPasteboard`), `CryptoKit` (AES-256-GCM), `Network` (`NWListener` + Bonjour `_portaldrop._tcp.`), `Vision` (`VNRecognizeTextRequest`), `CoreImage` (`CIQRCodeGenerator`), packaged into `PortalDrop.app`.
- **Android (`android/`):** Lightweight Android Command Line SDK (API 35, no Android Studio required), Kotlin + Jetpack Compose Material 3, `javax.crypto` (`AES/GCM/NoPadding`), `NsdManager`, `JobScheduler` (`TriggerContentUri` on `MediaStore`), `NotificationListenerService` (opt-in 2FA), `CameraX` (Quick-Snap + QR scanning via ML Kit / ZXing), `EncryptedSharedPreferences`, Gradle producing both debug `.apk` and release `.aab`.

**Spec:** `docs/superpowers/specs/2026-12-04-portaldrop-design.md`  
**Product & Visual Authority:** `PRODUCT.md` and `.impeccable/surfaces/` (**Studio Light-Table**, `seed:9fa366615e835ce1`)

## Global Constraints
- Permanent package/bundle IDs: `com.portaloneagency.portaldrop` (Android) and `com.portaloneagency.portaldrop.mac` (macOS); publisher Portal One Agency (`beau@portaloneagency.com`).
- Bonjour / NSD service type: `_portaldrop._tcp.` (TXT record publishes `pairHash = SHA256(pairId).prefix(12)` only—never `pairingKey`).
- Every payload (local Wi-Fi and Firebase RTDB) MUST be encrypted with AES-256-GCM (12-byte random nonce, 16-byte tag) using the pair's 32-byte `pairingKey`; Firebase never stores plaintext screenshots, links, or 2FA codes.
- Android Target API 35 (Android 15): zero `FOREGROUND_SERVICE_DATA_SYNC` usage (avoids 6-hour kill limit); screenshot watching uses `JobScheduler` `TriggerContentUri`; 2FA uses OS-bound `NotificationListenerService`.
- macOS builds cleanly via `swift build` / `swift test` with Swift 6 CLI (no full Xcode dependency, no C++/gRPC Firebase SDK).
- Visual world: **Studio Light-Table** — calibrated neutral mat (`#F6F7F9` light / `#111318` dark), obsidian header rail (`#141923`), studio cyan-teal primary (`#0D9488`), emerald local Wi-Fi (`#059669`), signal amber relay (`#D97706`), 4-dot Channel Telemetry Bar, native SF Pro / Roboto + tabular monospace for 2FA/timestamps.
- Local Mac cache (`~/Library/Caches/PortalDrop/`) auto-prunes files older than 24h; relay messages delete immediately on receipt and clients sweep stale undelivered messages older than 10 minutes.

## Review Focus
1. **Cross-platform AES-256-GCM interoperability:** Swift `CryptoKit` and Android `javax.crypto` (`AES/GCM/NoPadding`) must encrypt/decrypt identical test vectors (same base64 nonce + ciphertext + 16-byte tag layout) or every transfer silently fails. → Pinned by shared test-vector tests in Tasks 2 and 7.
2. **Android 15 `MediaStore` screenshot write-race & duplicates:** Android fires multiple `TriggerContentUri` events while a screenshot is still flushing to disk (`IS_PENDING=1`) or when a user edits/crops it. → Pinned by screenshot filter & deduplication unit tests in Task 9.
3. **2FA OTP false positives & missed formats:** Regex must extract `482910`, `482-910`, `482 910`, and 6–8 digit codes near OTP keywords while ignoring dollar amounts (`$1250`), phone numbers, years (`2026`), and normal chat messages. → Pinned by 2FA parser test suite in Task 9.
4. **Multi-Mac inbox isolation & offline failover:** Home Mac waking up must never read or delete messages in Work Mac's inbox (`pairs/{pairId}/inbox/mac/{msgId}`), and local Wi-Fi timeout must fall back to RTDB cleanly within 2s without duplicating delivery. → Pinned by transport failover tests in Tasks 3 and 8.
5. **macOS non-activating HUD focus & cache hygiene:** Incoming screenshot/2FA HUD must appear and allow drag-and-drop / OCR without stealing keyboard focus from the active editor, and 24h cache pruning must never delete active recent items. → Pinned by cache-pruner unit test in Task 4 and HUD verification in Task 5.

---

### Task 1: Shared Wire Protocol Spec, Firebase RTDB Project & Privacy Policy

**Files:**
- Create: `docs/protocol/wire-v1.json`
- Create: `firebase/firebase.json`
- Create: `firebase/.firebaserc`
- Create: `firebase/database.rules.json`
- Create: `firebase/public/privacy.html`

**Interfaces:**
- Produces:
  - Shared wire envelope schema (`protocolVersion: 1`, `id`, `kind: "screenshot" | "photo" | "link" | "text" | "otp" | "ping" | "pong"`, `senderId`, `createdAtMs`, `nonceB64`, `ciphertextB64`, `mimeType?`, `filename?`).
  - Shared QR pairing payload schema (`pairId`, `macId`, `macName`, `pairingKeyB64`, `rtdbUrl`, `protocolVersion: 1`).
  - Shared deterministic AES-256-GCM test vector in `docs/protocol/wire-v1.json` verified by both Swift and Kotlin unit tests.
  - Deployed Firebase Realtime Database rules scoping `pairs/$pairId` to authenticated pair UIDs (`auth != null`) + hosted `privacy.html` URL for Google Play Console.

- [ ] **Step 1: Write `docs/protocol/wire-v1.json`** with the exact QR pairing JSON schema, encrypted wire envelope JSON schema, RTDB path layout (`pairs/{pairId}/members/{uid}`, `pairs/{pairId}/inbox/mac/{msgId}`, `pairs/{pairId}/inbox/android/{msgId}`), and one concrete AES-256-GCM test vector (known 32-byte key, 12-byte nonce, plaintext `"482910"`, expected ciphertext+tag).
- [ ] **Step 2: Provision dedicated Firebase project (`portaldrop-relay`)** via `firebase projects:create` (or confirm existing project ID), enable Anonymous Auth and Realtime Database (free Spark plan), and write `firebase/.firebaserc` and `firebase/firebase.json`.
- [ ] **Step 3: Author `firebase/database.rules.json`** enforcing: authenticated users only (`auth != null`), pair creation allowed if `pairId` does not exist yet, read/write on `pairs/$pairId/inbox` allowed only when `root.child('pairs').child($pairId).child('members').child(auth.uid).exists()`, and message size capped at 8 MB.
- [ ] **Step 4: Create `firebase/public/privacy.html`** clearly explaining PortalDrop's zero-knowledge E2EE architecture, optional screenshot watching, optional 2FA notification access, and immediate message deletion (for Google Play Console).
- [ ] **Step 5: Deploy rules & privacy policy** via `cd firebase && firebase deploy --only database,hosting --non-interactive` and verify HTTP 200 on the live privacy URL.
- [ ] **Step 6: Initialize git repo in `PortalDrop/` and commit Task 1.**

---

### Task 2: macOS Core Package — Crypto, Pairing Model & Wire Codec (Swift 6 TDD)

**Files:**
- Create: `macos/Package.swift`
- Create: `macos/Sources/PortalDropCore/Models.swift`
- Create: `macos/Sources/PortalDropCore/CryptoBox.swift`
- Create: `macos/Sources/PortalDropCore/PairingStore.swift`
- Test: `macos/Tests/PortalDropCoreTests/CryptoAndModelsTests.swift`

**Interfaces:**
- Consumes: `docs/protocol/wire-v1.json` test vector and envelope format.
- Produces:
  - `CryptoBox.encrypt(plaintext: Data, key: Data) throws -> EncryptedBlob`
  - `CryptoBox.decrypt(nonceB64: String, ciphertextB64: String, key: Data) throws -> Data`
  - `PairingConfig`, `WireEnvelope`, `HandoffPayload`, `HandoffKind` (`Codable`, `Sendable`)
  - `PairingStore` (load/save/clear paired phone config + `pairHash` helper)

- [ ] **Step 1: Scaffold `macos/Package.swift`** (macOS 14+, Swift 6, library target `PortalDropCore`, executable target `PortalDropApp`, test target `PortalDropCoreTests`).
- [ ] **Step 2: Write failing tests in `CryptoAndModelsTests.swift`** asserting: (a) `CryptoBox.decrypt` matches the exact shared test vector from `docs/protocol/wire-v1.json`, (b) round-trip encrypt/decrypt of binary PNG bytes and UTF-8 2FA text succeeds, (c) wrong key or tampered ciphertext throws, and (d) `PairingConfig` encodes/decodes QR JSON cleanly.
- [ ] **Step 3: Run `cd macos && swift test`** — Expected: FAIL (symbols not implemented).
- [ ] **Step 4: Implement `Models.swift`, `CryptoBox.swift` (using Apple `CryptoKit` `AES.GCM`), and `PairingStore.swift`**.
- [ ] **Step 5: Run `cd macos && swift test`** — Expected: PASS (all tests green).
- [ ] **Step 6: Commit Task 2.**

---

### Task 3: macOS Dual-Path Transport — Local Bonjour Receiver + Firebase RTDB SSE Relay

**Files:**
- Create: `macos/Sources/PortalDropCore/LocalReceiver.swift`
- Create: `macos/Sources/PortalDropCore/FirebaseAuthClient.swift`
- Create: `macos/Sources/PortalDropCore/RealtimeRelayClient.swift`
- Create: `macos/Sources/PortalDropCore/HandoffCoordinator.swift`
- Test: `macos/Tests/PortalDropCoreTests/TransportTests.swift`

**Interfaces:**
- Consumes: `CryptoBox`, `PairingConfig`, `WireEnvelope`, `HandoffPayload` (Task 2).
- Produces:
  - `LocalReceiver` — advertises `_portaldrop._tcp.` via `NWListener` (`NWListener.Service(type: "_portaldrop._tcp", txtRecord: ...)`), accepts `POST /handoff` encrypted envelopes, responds `200 OK`.
  - `FirebaseAuthClient` — signs in anonymously via Firebase Identity Toolkit REST API (`accounts:signUp`) and caches/refreshes ID token.
  - `RealtimeRelayClient` — connects via `URLSession` SSE (`Accept: text/event-stream`) to `pairs/{pairId}/inbox/mac.json?auth={idToken}`, emits decrypted `HandoffPayload` items, immediately `DELETE`s processed message IDs, sweeps stale messages >10 min old, and exposes `sendToAndroid(_ payload: HandoffPayload) async throws`.
  - `HandoffCoordinator` — deduplicates message IDs arriving across Local + Relay, publishes `connectionState` (`localWifi`, `cloudRelay`, `disconnected`) and incoming items stream.

- [ ] **Step 1: Write failing tests in `TransportTests.swift`** testing: (a) SSE event parser handles `put` and `patch` frames with nested message maps, (b) `HandoffCoordinator` deduplicates identical `msgId` arriving on both local and relay paths, and (c) stale message filter identifies messages older than 600,000 ms for sweep.
- [ ] **Step 2: Run `cd macos && swift test`** — Expected: FAIL.
- [ ] **Step 3: Implement `LocalReceiver.swift`, `FirebaseAuthClient.swift`, `RealtimeRelayClient.swift`, and `HandoffCoordinator.swift`**.
- [ ] **Step 4: Run `cd macos && swift test`** — Expected: PASS.
- [ ] **Step 5: Commit Task 3.**

---

### Task 4: macOS Clipboard Injection, Apple Vision OCR & 24h Cache Manager

**Files:**
- Create: `macos/Sources/PortalDropCore/CacheManager.swift`
- Create: `macos/Sources/PortalDropCore/ClipboardService.swift`
- Create: `macos/Sources/PortalDropCore/VisionOCRService.swift`
- Test: `macos/Tests/PortalDropCoreTests/CacheAndClipboardTests.swift`

**Interfaces:**
- Consumes: `HandoffPayload` (Task 2).
- Produces:
  - `CacheManager` — saves incoming image bytes into `~/Library/Caches/PortalDrop/{id}.{ext}`, prunes files older than 24 hours (`pruneExpired(now: Date)`), and keeps last 15 history entries.
  - `ClipboardService` — writes image (`NSImage` + file URL for seamless drag/paste in Slack/Browser/Antigravity) or text/OTP/URL directly to `NSPasteboard.general`, and reads current Mac clipboard for "Send to Phone".
  - `VisionOCRService` — runs on-device `VNRecognizeTextRequest` (accurate level) on an image URL and returns extracted text string.

- [ ] **Step 1: Write failing tests in `CacheAndClipboardTests.swift`** asserting `CacheManager.pruneExpired` removes files >24h old while preserving recent files and active history items.
- [ ] **Step 2: Run `cd macos && swift test`** — Expected: FAIL.
- [ ] **Step 3: Implement `CacheManager.swift`, `ClipboardService.swift`, and `VisionOCRService.swift`**.
- [ ] **Step 4: Run `cd macos && swift test`** — Expected: PASS.
- [ ] **Step 5: Commit Task 4.**

---

### Task 5: macOS Studio Light-Table UI — Menu-Bar Popover, QR Pairing & Non-Activating Corner HUD + `.app` Bundler

**Files:**
- Create: `macos/Sources/PortalDropApp/Theme.swift`
- Create: `macos/Sources/PortalDropApp/CornerHUDPanel.swift`
- Create: `macos/Sources/PortalDropApp/MenuBarPopoverView.swift`
- Create: `macos/Sources/PortalDropApp/QRPairingView.swift`
- Create: `macos/Sources/PortalDropApp/PortalDropApp.swift`
- Create: `macos/scripts/build-app.sh`

**Interfaces:**
- Consumes: `HandoffCoordinator`, `ClipboardService`, `VisionOCRService`, `CacheManager`, `PairingStore` (Tasks 2–4).
- Produces:
  - `macos/dist/PortalDrop.app` — runnable native macOS menu-bar `.app` bundle (`LSUIElement = true`, bundle ID `com.portaloneagency.portaldrop.mac`) in the **Studio Light-Table** visual world (obsidian header rail `#141923`, 4-dot Channel Telemetry Bar, calibrated neutral mat `#F6F7F9` / `#111318`, teal `#0D9488`, emerald `#059669`, amber `#D97706`, non-activating bottom-right `NSPanel` HUD with hover-pause, drag-out image, and one-click OCR "Copy Text").

- [ ] **Step 1: Read `.agents/skills/impeccable/reference/craft-floor.md`** before writing any UI code (per Impeccable setup rule 3).
- [ ] **Step 2: Implement `Theme.swift`** with Studio Light-Table semantic tokens (light + dark mode) and the 4-dot `ChannelTelemetryBar` view.
- [ ] **Step 3: Implement `CornerHUDPanel.swift`** (`NSPanel` with `.nonactivatingPanel`, `.floating`, bottom-right positioning, hover pauses auto-dismiss, draggable image preview, OCR "Copy Text" button, "Open" button for links, bold tabular monospaced readout for 2FA codes).
- [ ] **Step 4: Implement `MenuBarPopoverView.swift`, `QRPairingView.swift` (CoreImage `CIQRCodeGenerator`), and `PortalDropApp.swift`** (`NSStatusItem` + popover + Settings toggles).
- [ ] **Step 5: Create `macos/scripts/build-app.sh`** that runs `swift build -c release`, assembles `macos/dist/PortalDrop.app` with proper `Info.plist` (`LSUIElement = true`, `NSLocalNetworkUsageDescription`, `NSBonjourServices = ["_portaldrop._tcp"]`), and ad-hoc signs it.
- [ ] **Step 6: Run `cd macos && ./scripts/build-app.sh`** — Expected: builds cleanly with 0 errors and launches `PortalDrop.app` into the macOS menu bar.
- [ ] **Step 7: Commit Task 5.**

---

### Task 6: Android CLI SDK Toolchain & Play-Ready Gradle Scaffold

**Files:**
- Create: `android/settings.gradle.kts`
- Create: `android/build.gradle.kts`
- Create: `android/gradle.properties`
- Create: `android/app/build.gradle.kts`
- Create: `android/app/proguard-rules.pro`
- Create: `android/app/src/main/AndroidManifest.xml`

**Interfaces:**
- Produces:
  - Installed lightweight Android Command Line Tools at `~/Library/Android/sdk` (`platform-tools`, `build-tools;35.0.0`, `platforms;android-35`) — no Android Studio required.
  - Compilable Gradle project configured for `applicationId = "com.portaloneagency.portaldrop"`, `compileSdk = 35`, `targetSdk = 35`, `minSdk = 26`, Jetpack Compose Material 3, CameraX, ML Kit Barcode Scanning (QR), OkHttp, and AndroidX Security Crypto.
  - Manifest declaring `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_MEDIA_IMAGES`, `CAMERA`, `POST_NOTIFICATIONS`, `ACTION_SEND` intent filter (`image/*`, `text/plain`), `JobService` for screenshots, and opt-in `NotificationListenerService` for 2FA.

- [ ] **Step 1: Download & install Android Command Line Tools** into `~/Library/Android/sdk` via `sdkmanager` (accept licenses, install `platforms;android-35` and `build-tools;35.0.0`).
- [ ] **Step 2: Scaffold Gradle wrapper and build scripts** (`settings.gradle.kts`, `build.gradle.kts`, `app/build.gradle.kts`, `AndroidManifest.xml`).
- [ ] **Step 3: Run `cd android && ./gradlew tasks`** — Expected: BUILD SUCCESSFUL.
- [ ] **Step 4: Commit Task 6.**

---

### Task 7: Android Core — CryptoBox, Multi-Mac Pairing Store & Shared Vector Tests (Kotlin TDD)

**Files:**
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/core/Models.kt`
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/core/CryptoBox.kt`
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/core/PairedMacStore.kt`
- Test: `android/app/src/test/java/com/portaloneagency/portaldrop/core/CryptoBoxTest.kt`

**Interfaces:**
- Consumes: `docs/protocol/wire-v1.json` exact AES-256-GCM test vector and schemas.
- Produces:
  - `CryptoBox.encrypt(plaintext: ByteArray, key: ByteArray): EncryptedBlob`
  - `CryptoBox.decrypt(nonceB64: String, ciphertextB64: String, key: ByteArray): ByteArray`
  - `PairedMac` (supports multiple Macs: `Home Mac`, `Work Mac`, `TargetMode`: `AUTO_LOCAL`, `SPECIFIC(pairId)`, `ALL`)
  - `PairedMacStore` (persisted in `EncryptedSharedPreferences`).

- [ ] **Step 1: Write failing JUnit test `CryptoBoxTest.kt`** verifying exact decryption of the shared test vector from `docs/protocol/wire-v1.json` and round-trip encryption/decryption.
- [ ] **Step 2: Run `cd android && ./gradlew testDebugUnitTest`** — Expected: FAIL.
- [ ] **Step 3: Implement `Models.kt`, `CryptoBox.kt`, and `PairedMacStore.kt`**.
- [ ] **Step 4: Run `cd android && ./gradlew testDebugUnitTest`** — Expected: PASS.
- [ ] **Step 5: Commit Task 7.**

---

### Task 8: Android Hybrid Transport — Local NSD Wi-Fi + Firebase RTDB Fallback + Mac→Android Receiver

**Files:**
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/transport/LocalMacDiscovery.kt`
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/transport/FirebaseRelayClient.kt`
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/transport/HandoffSender.kt`
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/transport/ImageCompressor.kt`
- Test: `android/app/src/test/java/com/portaloneagency/portaldrop/transport/HandoffSenderTest.kt`

**Interfaces:**
- Consumes: `CryptoBox`, `PairedMacStore`, `WireEnvelope` (Task 7).
- Produces:
  - `LocalMacDiscovery` (`NsdManager` resolving `_portaldrop._tcp.` and matching `pairHash` TXT record to paired Macs).
  - `FirebaseRelayClient` (Anonymous Auth REST token + RTDB PUT to `pairs/{pairId}/inbox/mac/{msgId}.json` + stale >10m cleanup + incoming Mac→Android SSE/poll listener).
  - `HandoffSender.send(payload: OutgoingPayload): SendResult` — resolves target Mac(s) (`Auto` prefers reachable local Wi-Fi Mac; falls back to RTDB within 1.5s connect timeout; routes strictly to each Mac's isolated `pairId` inbox).
  - `ImageCompressor` — scales/compresses screenshots & photos to crisp WebP/JPEG under 1.2 MB for fast cellular relay.

- [ ] **Step 1: Write failing unit tests in `HandoffSenderTest.kt`** verifying: (a) local Wi-Fi success skips RTDB, (b) local timeout falls back to RTDB cleanly, and (c) multi-Mac routing writes only to the targeted Mac's `pairId` inbox.
- [ ] **Step 2: Run `cd android && ./gradlew testDebugUnitTest`** — Expected: FAIL.
- [ ] **Step 3: Implement `LocalMacDiscovery.kt`, `FirebaseRelayClient.kt`, `ImageCompressor.kt`, and `HandoffSender.kt`**.
- [ ] **Step 4: Run `cd android && ./gradlew testDebugUnitTest`** — Expected: PASS.
- [ ] **Step 5: Commit Task 8.**

---

### Task 9: Android Zero-Tap Automations — Screenshot Watcher (`JobScheduler`) & 2FA Extractor (`NotificationListenerService`)

**Files:**
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/automation/OtpExtractor.kt`
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/automation/ScreenshotFilter.kt`
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/automation/ScreenshotJobService.kt`
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/automation/OtpNotificationListener.kt`
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/share/ShareReceiverActivity.kt`
- Test: `android/app/src/test/java/com/portaloneagency/portaldrop/automation/AutomationTests.kt`

**Interfaces:**
- Consumes: `HandoffSender`, `ImageCompressor` (Task 8).
- Produces:
  - `OtpExtractor.extract(title: String?, body: String?): String?` — extracts 4–8 digit OTP codes paired with verification keywords; rejects dollar amounts, phone numbers, and years.
  - `ScreenshotFilter` — accepts only `Screenshots` directory paths, ignores `IS_PENDING == 1`, ignores files >15s old, and deduplicates by URI + size.
  - `ScreenshotJobService` — OS-native `JobScheduler` `TriggerContentUri` watcher (auto-reschedules on completion; zero 6-hour FGS limit).
  - `OtpNotificationListener` — opt-in `NotificationListenerService` transmitting only the extracted OTP digits.
  - `ShareReceiverActivity` — transparent `ACTION_SEND` handler for gallery photos and shared links/text.

- [ ] **Step 1: Write failing unit tests in `AutomationTests.kt`** covering 12+ real OTP strings (including false positives like `"$1250.00"`, `"Call 601-555-0199"`, `"Year 2026"`) and screenshot deduplication/pending-write cases.
- [ ] **Step 2: Run `cd android && ./gradlew testDebugUnitTest`** — Expected: FAIL.
- [ ] **Step 3: Implement `OtpExtractor.kt`, `ScreenshotFilter.kt`, `ScreenshotJobService.kt`, `OtpNotificationListener.kt`, and `ShareReceiverActivity.kt`**.
- [ ] **Step 4: Run `cd android && ./gradlew testDebugUnitTest`** — Expected: PASS.
- [ ] **Step 5: Commit Task 9.**

---

### Task 10: Android Studio Light-Table UI (Jetpack Compose) + Quick-Snap + QR Scanner + APK/AAB Build

**Files:**
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/ui/theme/PortalDropTheme.kt`
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/ui/HomeScreen.kt`
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/ui/QrScannerScreen.kt`
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/ui/QuickSnapScreen.kt`
- Create: `android/app/src/main/java/com/portaloneagency/portaldrop/MainActivity.kt`

**Interfaces:**
- Consumes: `PairedMacStore`, `HandoffSender`, `ScreenshotJobService`, `OtpNotificationListener` (Tasks 7–9).
- Produces:
  - Studio Light-Table Material 3 UI matching the approved `assigned.html` direction contract: obsidian header rail (`#141923`), 4-dot Channel Telemetry Bar, Home/Work/+Pair Mac pills, Quick-Snap Photo + Send Clipboard buttons, OS-native Screenshot & 2FA toggles with guided permission dialogs, and 2-column uniform Recent Handoffs grid.
  - Debug APK (`android/app/build/outputs/apk/debug/app-debug.apk`) ready to install onto Beau's phone via `adb install -r` AND Play Store release bundle (`./gradlew bundleRelease` -> `.aab`).

- [ ] **Step 1: Implement `PortalDropTheme.kt`** (Material 3 light + dark color schemes using Studio Light-Table tokens, 48dp minimum touch targets, edge-to-edge window insets).
- [ ] **Step 2: Implement `HomeScreen.kt`, `QrScannerScreen.kt` (CameraX + ML Kit barcode), `QuickSnapScreen.kt` (CameraX capture into cache, compress, send, delete temp), and `MainActivity.kt`**.
- [ ] **Step 3: Build debug APK & run all unit tests:** `cd android && ./gradlew testDebugUnitTest assembleDebug` — Expected: BUILD SUCCESSFUL, `app-debug.apk` created.
- [ ] **Step 4: Commit Task 10.**

---

### Task 11: End-to-End Verification, Impeccable Finish Review & `DESIGN.md`

**Files:**
- Create: `DESIGN.md` (via Impeccable documenter after finish review)
- Create: `.impeccable/design.json`
- Create: `PROJECT_NOTES.md`

- [ ] **Step 1: Launch `PortalDrop.app` on macOS and install `app-debug.apk` on Beau's Android phone** (via `adb install -r` or direct APK transfer).
- [ ] **Step 2: Run live end-to-end test matrix:** QR pair Home Mac → take screenshot on Wi-Fi (<2s → `Cmd+V` + HUD + OCR) → switch phone to cellular → take screenshot (<4s via E2EE RTDB → `Cmd+V`) → send 2FA test notification → Quick-Snap photo → Mac-to-Android link.
- [ ] **Step 3: Capture macOS & Android screenshots** (light + dark mode) into `.impeccable/review/` and run the Impeccable finish review + documenter to generate `DESIGN.md` and `.impeccable/design.json`.
- [ ] **Step 4: Generate signed Play Store `.aab` instructions/keystore** (kept safely outside git) and write `PROJECT_NOTES.md` so Home & Work Macs stay in sync.
