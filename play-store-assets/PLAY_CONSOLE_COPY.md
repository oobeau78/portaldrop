# Google Play Console Copy & Setup Reference

Use these exact values when setting up **PortalDrop** in Google Play Console.

---

## 1. App Pricing & In-App Product
- **App pricing:** `Free`
- **Release bundle:** `android/dist/PortalDrop-1.0.5-signed.aab` (`versionCode = 6`, `versionName = "1.0.5"`, API 36, Play Billing 8.3.0, `OPEN_TESTING_UNLOCK_PRO = false`)
- **In-App Product (Monetize → Products → In-app products):**
  - **Product ID:** `portaldrop_pro_unlock` *(must match exactly)*
  - **Name:** `PortalDrop Pro (One-Time Unlock)`
  - **Description:** `Unlock zero-tap screenshots, zero-tap 2FA codes, E2EE Cloud Relay, and unlimited paired computers forever.`
  - **Launch Price:** `$3.99` *(step up to `$4.99` after 30–60 days)*

---

## 2. Store Listing Copy
- **App Name** *(28 / 30 chars)*:
  ```
  PortalDrop: Mac & PC Handoff
  ```
- **Short Description** *(78 / 80 chars)*:
  ```
  Zero-tap Android screenshots, 2FA codes & photos straight to Mac/PC clipboard.
  ```
- **Full Description**:
  ```
  Screenshot on Android. Hit Cmd+V on Mac or Ctrl+V on Windows.

  PortalDrop eliminates the multi-step cloud upload dance between your Android phone and your computers. Take a screenshot, snap a quick photo, or receive a 2FA login code—and it lands straight on your paired Mac or Windows PC clipboard in about a second.

  FREE ON LOCAL WI-FI
  • Pair 1 Mac or Windows PC in seconds via QR code
  • Unlimited local Wi-Fi handoffs (Quick-Snap camera, Share Sheet photos, links & text)
  • Free native companion apps for macOS and Windows at portaldrop.portaloneagency.com
  • No ads, no account required, no subscriptions

  PORTALDROP PRO (ONE-TIME UNLOCK — NO SUBSCRIPTION)
  • Zero-Tap Auto Screenshots: Every screenshot lands on your computer's clipboard automatically
  • Zero-Tap 2FA Codes: Extracts OTP digits on-device and sends them straight to Cmd+V / Ctrl+V
  • E2EE Cloud Relay: Automatic AES-256-GCM encrypted relay on cellular, travel, or isolated office Wi-Fi
  • Unlimited Computers: Pair Home Mac, Work Mac, and Windows PCs side by side

  PRIVATE BY ARCHITECTURE
  • End-to-end encrypted with AES-256-GCM using keys stored only on your paired devices
  • Ephemeral relay payloads are deleted immediately upon receipt (10-minute max TTL)
  • Zero-tap 2FA extraction parses only numeric verification codes locally—full messages never leave your phone
  ```
- **Privacy Policy URL:**
  ```
  https://portaldrop.portaloneagency.com/privacy.html
  ```

---

## 3. Visual Assets (`play-store-assets/`)
- **App Icon (512×512):** `play-store-assets/icon-512x512.png`
- **Feature Graphic (1024×500):** `play-store-assets/feature-graphic-1024x500.png`
- **Phone Screenshots (1080×1920, 4 total):**
  1. `play-store-assets/screenshot-1-handoff.png`
  2. `play-store-assets/screenshot-2-mac-hud.png`
  3. `play-store-assets/screenshot-3-automation.png`
  4. `play-store-assets/screenshot-4-privacy-pricing.png`

---

## 4. Data Safety & Reviewer Notes
- **Data Safety Summary:**
  - Does the app collect or share user data? **Yes — ephemeral encrypted transit only (or No data collected if declaring strictly transient E2EE relay with no persistent user accounts/analytics).** Specifically:
    - **Account / Email / Name:** Not collected (uses Firebase Anonymous Auth + local device UUID).
    - **Photos / Text / OTPs:** Encrypted end-to-end (AES-256-GCM) on-device before leaving the phone; never readable by the server; deleted immediately on delivery (max 10-minute TTL).
    - **In-App Purchases:** Handled by Google Play Billing.
- **Reviewer Notes (App Access / Photo & Video Permissions Declaration):**
  ```
  PortalDrop is a cross-device clipboard and screenshot handoff companion for macOS and Windows (free desktop apps available at https://portaldrop.portaloneagency.com).

  Why Photo Picker cannot be used (READ_MEDIA_IMAGES Core Functionality Justification):
  PortalDrop's core automated feature ("Auto-Send Screenshots") runs passively in the background via Android's OS-native JobScheduler TriggerContentUri to detect newly captured screenshots and copy them directly to the user's paired Mac/PC clipboard with zero manual taps. Android's System Photo Picker requires interactive per-image UI selection and cannot trigger automatically in the background when a user captures a screenshot.

  Permissions used (all strictly opt-in with Prominent In-App Disclosure dialogs):
  1. CAMERA: Used only to scan the local pairing QR code on the user's Mac/PC and for manual Quick-Snap photo capture.
  2. READ_MEDIA_IMAGES: Disabled by default. Shown an explicit in-app Prominent Disclosure dialog and requested only if the user enables "Auto-Send Screenshots" (Pro).
  3. NotificationListenerService (PortalDrop 2FA Handoff): Disabled by default. Shown an explicit in-app Prominent Disclosure dialog and opened only if the user enables "Auto-Send 2FA Codes" (Pro) to extract 4–8 digit OTP codes locally on-device.
  4. RECEIVE_BOOT_COMPLETED: Used solely to re-schedule the opt-in TriggerContentUri screenshot job after device restart.
  ```
