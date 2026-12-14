# PortalDrop Launch Plan (Return from Trip — Week of Dec 11, 2026)

## Goal Description
Take **PortalDrop** from "code-complete and signed" to a live, revenue-generating public launch on **Google Play** (`Free` + `\$3.99` one-time Pro unlock, stepping up to `\$4.99` after launch) paired with `https://portaldrop.portaloneagency.com` for macOS and Windows downloads.

### Already Complete Before Your Trip
- Signed Android release bundle ([PortalDrop-1.0.1-signed.aab](file:///Users/beaubredow/Library/CloudStorage/GoogleDrive-beaubredow@gmail.com/My%20Drive/Antigravity/PortalDrop/android/dist/PortalDrop-1.0.1-signed.aab), `versionCode = 2`, Play Billing v7 `portaldrop_pro_unlock` wired, unit tests passing).
- macOS (`PortalDrop-1.0.0-macOS.zip`) and Windows (`PortalDrop-1.0.0-Windows.zip`) companion apps built and hosted in [firebase/public/downloads/](file:///Users/beaubredow/Library/CloudStorage/GoogleDrive-beaubredow@gmail.com/My%20Drive/Antigravity/PortalDrop/firebase/public/downloads/).
- Firebase backend (`portaldrop-relay` under `beaubredow@gmail.com`), E2EE RTDB rules, landing page, and Privacy Policy (`/privacy.html`) deployed.

```mermaid
flowchart LR
    P1["Phase 1: Day 1 Back\nDomain SSL + Play Console\nUpload & Submit"] --> P2["Phase 2: Days 2-4\nLicense Test Billing +\nRecord 15s Demo Video"]
    P2 --> P3["Phase 3: Launch Day\nUpdate Website Play Link +\nCommunity Rollout"]
    P3 --> P4["Phase 4: Week 2+\nMonitor RTDB & Reviews +\nStep Up to $4.99"]
```

---

## User Review Required

> [!IMPORTANT]
> **Google Play 15% Fee Enrollment:** Make sure Portal One Agency is enrolled in Google Play's **15% reduced service fee tier** (first \$1M/year) *before* your first Pro sale, or Google will default to 30%.

> [!WARNING]
> **Keystore Backup Is Mandatory:** Before anything else on Day 1 back, back up `~/.portaldrop-keystore/portaldrop-upload.jks` and `~/.portaldrop-keystore/keystore.properties` into your password manager/vault. Losing this key permanently blocks future Play Store updates.

> [!NOTE]
> **macOS Gatekeeper Note:** Because v1.0 macOS isn't Apple-notarized yet, first-time Mac downloaders may see macOS's "unidentified developer" prompt (Right-click → Open, or System Settings → Privacy & Security → Open Anyway). We should include a clean 1-line install tip next to the macOS download button on `index.html` until v1.1 notarization.

---

## Open Questions
1. **Launch-Day Website Update:** When you approve this plan, do you want me to update [index.html](file:///Users/beaubredow/Library/CloudStorage/GoogleDrive-beaubredow@gmail.com/My%20Drive/Antigravity/PortalDrop/firebase/public/index.html) right after Play Store approval to add the live Google Play button, a concise **Free vs. \$3.99 One-Time Pro** card, and the 1-line macOS Gatekeeper tip?
2. **Play Store Screenshots & Feature Graphic:** Do you want me to generate/export the Play Store **1024×500 Feature Graphic** and phone screenshots from the Studio Light-Table design system when you get back?
3. **Promo Channels:** Which channels are you comfortable posting to personally (e.g., `r/macapps`, `r/GooglePixel`, `r/Android`, Show HN, X/LinkedIn, YouTuber outreach)?

---

## Phase-by-Phase Execution Plan

### Phase 1: Day 1 Back — Infrastructure & Play Console Submission (~60–90 min)
1. **Verify Custom Domain & SSL**
   - Open Firebase Console (`portaldrop-relay` under `beaubredow@gmail.com`) → **Hosting** → click **Verify** on `portaldrop.portaloneagency.com` (CNAME from Squarespace will have fully propagated while you were away).
   - Confirm both `https://portaldrop.portaloneagency.com` and `https://portaldrop.portaloneagency.com/privacy.html` load over HTTPS with valid SSL.
2. **Back Up Upload Keystore**
   - Save `~/.portaldrop-keystore/portaldrop-upload.jks` and `~/.portaldrop-keystore/keystore.properties` into your password manager.
3. **Google Play Console Setup (Portal One Agency — Organization Account)**
   - **App Pricing:** Set to **Free** *(note: one-way setting; supports our Free + Pro IAP model)*.
   - **Upload Bundle:** Upload [PortalDrop-1.0.1-signed.aab](file:///Users/beaubredow/Library/CloudStorage/GoogleDrive-beaubredow@gmail.com/My%20Drive/Antigravity/PortalDrop/android/dist/PortalDrop-1.0.1-signed.aab) to **Internal Testing** first (unlocks In-App Products immediately and lets you test billing on your Pixel).
   - **Create In-App Product:** Go to **Monetize → Products → In-app products → Create product**:
     - **Product ID:** `portaldrop_pro_unlock` *(exact match required)*
     - **Name:** `PortalDrop Pro (One-Time Unlock)`
     - **Description:** `Unlock zero-tap screenshots, zero-tap 2FA codes, E2EE Cloud Relay, and unlimited paired computers forever.`
     - **Price:** **\$3.99** (Launch Price) → **Activate**.
   - **Store Listing & ASO Copy:**
     - **App Name (30 chars):** `PortalDrop: Mac & PC Handoff`
     - **Short Description (80 chars):** `Zero-tap Android screenshots, 2FA codes & photos straight to Mac/PC clipboard.`
     - **Privacy Policy URL:** `https://portaldrop.portaloneagency.com/privacy.html`
     - **Data Safety Form:** Declare ephemeral E2EE relay transit only (encrypted in transit, deleted immediately on receipt, no account/email collected, no third-party data sharing).
     - **App Access / Permissions Disclosure:** Explain clearly for Google Play reviewers why `READ_MEDIA_IMAGES` (opt-in Auto-Send Screenshots) and `NotificationListenerService` (opt-in 2FA OTP extraction) are requested only when the user enables those toggles.
   - **Submit to Production:** Push the same tested bundle to **Production** for Google Play review (typically 1–4 business days for a new organization app).

---

### Phase 2: Days 2–4 — While Google Play Reviews (~45 min)
1. **End-to-End Billing Verification (Internal Testing Track)**
   - Add your Gmail under **Play Console → Setup → License testing**.
   - Install PortalDrop from your Internal Testing opt-in link on your Pixel 10 Pro.
   - Verify the complete Free → Pro flow (see **Verification Plan** below).
2. **Record the 15-Second "Magic Demo" Video**
   - Record a crisp side-by-side or split clip (no talking needed, just captions):
     1. Take a screenshot on Pixel (no tapping share).
     2. 1 second later → floats into the macOS Corner HUD + `Cmd+V` pastes it straight into Slack/Notes.
     3. Receive a 2FA code → auto-pastes into a browser login field.
     4. End card: *"Free on local Wi-Fi · \$3.99 one-time Pro · No subscription · portaldrop.portaloneagency.com"*.
3. **Draft Community Launch Posts**
   - Tailor 1 honest "I built this because I use a Pixel + Mac every day" post for `r/macapps`, `r/GooglePixel`, and `r/Android`, plus a crisp technical post for **Hacker News (Show HN)** highlighting AES-256-GCM E2EE + Android 15 `JobScheduler` `TriggerContentUri` (zero battery drain / no foreground service trap).

---

### Phase 3: Launch Day — Go Public (Once Play Store Approves)
1. **Update Website ([index.html](file:///Users/beaubredow/Library/CloudStorage/GoogleDrive-beaubredow@gmail.com/My%20Drive/Antigravity/PortalDrop/firebase/public/index.html)) & Deploy**
   - Add the live **Get it on Google Play** button pointing to `https://play.google.com/store/apps/details?id=com.portaloneagency.portaldrop`.
   - Add a clean **Free vs. \$3.99 One-Time Pro** pricing section matching the Studio Light-Table aesthetic.
   - Add a brief 1-line macOS Gatekeeper open tip beside the macOS download button.
   - Deploy via `firebase deploy --only hosting`.
2. **Staggered Community Rollout (48 Hours)**
   - **Day 1 Morning (Tue–Thu, ~9 AM CT):** Post to `r/macapps` + `r/GooglePixel` with the 15-second demo clip. Stay active in comments for 2 hours to answer questions and fix any edge cases fast.
   - **Day 1 Afternoon / Day 2:** Post to **Show HN** and `r/Android` (check subreddit self-promo rules—Saturday is self-promo day on `r/Android`).
   - **Day 2–3:** Send short, personal 3-sentence emails + demo GIF to 5–8 Android/Mac reviewers (e.g., HowToMen, Sam Beckman, Snazzy Labs, 9to5Google / Android Police tips).

---

### Phase 4: Week 2 & Beyond — Monitor, Polish & Step Up Price
1. **Watch Vitals & Costs**
   - Check **Play Console → Android Vitals** daily for crashes/ANRs and reply quickly to every early review.
   - Check **Firebase Console → Realtime Database → Usage**: stay on free Spark plan while under 10 GB/mo; if installs spike past ~500 active Pro users, upgrade `portaldrop-relay` to **Blaze** with a \$15/mo billing alert.
2. **Price Step-Up (\$3.99 → \$4.99)**
   - Once you have solid early reviews (e.g., 30–60 days post-launch or 50+ Pro unlocks), raise `portaldrop_pro_unlock` from **\$3.99 → \$4.99** directly in Play Console (no app update needed).
3. **Optional v1.1 Roadmap (Only If Demand Justifies It)**
   - Apple Developer notarization + signed `.dmg` for macOS (removes Gatekeeper friction).
   - Windows installer/code-signing polish if Windows downloads are a large share.

---

## Verification Plan

### Automated Tests
Before any final website or app tweak on Launch Day:
- Android unit tests: `./android/scripts/build-android.sh testDebugUnitTest`
- Verify signed bundle: `jarsigner -verify android/dist/PortalDrop-1.0.1-signed.aab`

### Manual Verification (Before Public Launch)
1. **Free Tier Check (Unpurchased):**
   - Pair 1 computer over local Wi-Fi → Quick-Snap, Send Clipboard, and Share Sheet succeed over `Local Wi-Fi`.
   - Turn off Wi-Fi (cellular only) → Send Clipboard prompts the **Unlock Pro** sheet instead of hitting Firebase RTDB.
   - Tap **Auto-Send Screenshots**, **Auto-Send 2FA Codes**, or **+ Pair Mac** (2nd computer) → opens the **Pro Upgrade Sheet** showing the live Play Store `\$3.99` price.
2. **Pro Checkout & Restore Check (License Tester):**
   - Tap **Unlock PortalDrop Pro · \$3.99** → complete Google Play test checkout → verify header switches to `PRO`, Auto-Send Screenshots/2FA unlock, 2nd computer pairs, and cellular Cloud Relay succeeds.
   - Uninstall and reinstall the app → tap **Restore Purchase** (or verify automatic restore on launch) → confirm `PRO` returns immediately without re-charging.
3. **Live Website Check:**
   - Download `PortalDrop-1.0.0-macOS.zip` and `PortalDrop-1.0.0-Windows.zip` from `https://portaldrop.portaloneagency.com`, verify Google Play button resolves to the live listing, and verify `/privacy.html` loads cleanly on mobile.
