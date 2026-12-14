# Product

<!-- impeccable:product-schema 1 -->

## Platform

adaptive

## Stack
Native macOS (Swift 6 / SwiftUI + AppKit `NSPanel`/`NSPasteboard`/Apple Vision OCR, built via SwiftPM) + Native Android (Kotlin / Jetpack Compose Material 3, target API 35, Gradle `.apk` & `.aab`) + Dedicated Firebase Realtime Database (free Spark plan, REST + SSE, AES-256-GCM E2EE relay).

## Users
Mac + Android power users (developers, creators, and professionals who pair an Android phone with one or more Macs—starting with the founder across his Home Mac and Work Mac) who constantly move screenshots, quick photos, links, and 2FA codes between devices during active desk work and while traveling or working remotely.

## Product Purpose
PortalDrop eliminates the multi-step cloud-upload friction between Android and macOS. Taking a screenshot or receiving a 2FA code on Android delivers it straight to the paired Mac's clipboard (`Cmd+V` ready) with a non-focus-stealing floating corner HUD within seconds, while photos and links flow effortlessly both ways across multiple paired Macs. Success means zero-tap daily reliability for the founder and a store-grade v1 ready to publish on Google Play and macOS under Portal One Agency.

## Positioning
True zero-tap Android-to-Mac clipboard & corner-HUD handoff across multiple Macs (Home + Work) that works both instantaneously over local Wi-Fi and seamlessly over an end-to-end encrypted cloud relay when on cellular, airport Wi-Fi, or isolated office networks—without requiring manual share taps for screenshots or 2FA codes and without leaving plaintext user data in the cloud.

## Operating Context
- macOS side: Lives unobtrusively in the menu bar (`LSUIElement = true`) during focused work in chats, docs, browsers, and IDEs; surfaces transiently as a bottom-right floating HUD (`NSPanel`, non-activating) and on-demand via menu-bar popover or global hotkey.
- Android side: Runs quietly in the background via Android 15 OS-native triggers (`JobScheduler` `TriggerContentUri` for screenshots, OS-bound `NotificationListenerService` for opt-in 2FA codes), with a fast single-screen Compose control center for Quick-Snap camera, target Mac selection (`Auto`, `Home Mac`, `Work Mac`, `All`), QR pairing, and Android Share Sheet (`ACTION_SEND`).
- Environments: Home Wi-Fi (~80% of usage), Work/Office Wi-Fi (often AP-isolated), and remote/cellular/airport networks.

## Capabilities and Constraints
- **Core v1 capabilities:** Zero-tap Android screenshots → Mac clipboard + HUD (with drag-and-drop and on-device Apple Vision OCR); 1-tap Quick-Snap photo & Share Sheet photo handoff; two-way links & text; opt-in zero-tap 2FA code extraction; multi-Mac QR pairing with isolated per-Mac inboxes; hybrid local Bonjour Wi-Fi + E2EE Firebase RTDB fallback.
- **Play Store & macOS constraints:** Target Android API 35; no 6-hour `dataSync` foreground service traps; clear opt-in permission disclosures; permanent package ID `com.portaloneagency.portaldrop` (Android) and `com.portaloneagency.portaldrop.mac` (macOS); macOS compiles cleanly with Swift 6 CLI (no full Xcode dependency for v1); temporary local caches auto-pruned after 24h and relay payloads deleted immediately on receipt (max 10 min TTL).
- **Explicitly deferred (v1 non-goals):** SMS conversation mirroring, bulk file-system browsing, general notification mirroring, screen mirroring, Windows/Linux clients, and live paywall/billing integration (architecture keeps clean Free Local vs. Pro Cloud/Polish boundaries for later).

## Brand Commitments
- **Product Name:** PortalDrop
- **Publisher:** Portal One Agency (`beau@portaloneagency.com`, `portaloneagency.com`)
- **Visual independence:** Fresh product identity (not bound to Portal One Agency's agency website colors or logo).

## Evidence on Hand
- Approved architecture and product spec: `docs/superpowers/specs/2026-12-04-portaldrop-design.md`
- Active Google Play Console organization account (Portal One Agency).
- **Absences (do not fabricate):** No customer testimonials, download counts, reviews, pricing tiers, or live store listings exist yet.

## Product Principles
1. **Zero-tap beats one-tap:** Screenshots and 2FA codes arrive on the Mac clipboard without pulling the user out of flow.
2. **Never steal focus:** The Mac HUD informs and invites action (drag, OCR, open) without interrupting typing or active windows.
3. **Works everywhere, local first:** Sub-second local Wi-Fi when available, automatic encrypted relay when remote—no manual mode switching.
4. **Private by architecture:** End-to-end AES-256-GCM encryption and ephemeral relay payloads mean zero readable user data lingers in the cloud.
5. **Native citizen on both platforms:** Feels like a crisp Apple utility on macOS and a clean Material 3 app on Android—never a generic cross-platform wrapper.
