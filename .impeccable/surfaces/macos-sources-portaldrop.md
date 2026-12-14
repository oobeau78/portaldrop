---
version: 1
slug: "macos-sources-portaldrop"
primary_target: "macos/Sources/PortalDrop"
related_targets: ["android/app/src/main/java/com/portaloneagency/portaldrop"]
---

# PortalDrop — Adaptive Native Surfaces (macOS & Android)

- **Scope:** macOS menu-bar utility + floating corner HUD (`macos/Sources/PortalDrop/`) and Android Material 3 companion app (`android/app/src/main/java/com/portaloneagency/portaldrop/`).
- **Visitor Mode:** Operate (code-led native build).
- **Audience & Job:** Mac + Android power users moving screenshots, quick photos, links, and 2FA codes across multiple paired Macs (Home + Work) with zero-tap automation and hybrid Local Wi-Fi / E2EE Firebase RTDB transport.
- **Memorable Moment:** Taking a screenshot or receiving a 2FA code on Android and watching it appear ~1 second later on the Mac's calibrated bottom-right Light-Table HUD—already on `Cmd+V`—with one-click Apple Vision OCR and a 4-dot telemetry strip confirming Local Wi-Fi vs. Cloud Relay.

## Direction contract

THESIS: PortalDrop owns the "Studio Light-Table" utility metaphor—a calibrated neutral mat where the user's own screenshots, photos, and 2FA codes pop at true fidelity, refusing both dark neon-gradient transfer clones and bland default system-blue templates.

OWN-WORLD: Calibrated neutral mat (`#F6F7F9` light / `#111318` dark) anchored by an obsidian header rail (`#141923`), studio cyan-teal primary action (`#0D9488`), emerald local Wi-Fi lock (`#059669`), and signal amber cloud-relay badge (`#D97706`); native SF Pro (macOS) and Roboto (Android) paired with tabular monospace for 2FA digits, latency, and timestamps; signature 4-dot Channel Telemetry Bar + strict two-sided split + uniform whole-cell screenshot tiles + scale-coded status indicators + zero redundant labeling.

STORY: The user sees which Mac is active and whether it is on Local Wi-Fi or Cloud Relay in under a second, trusts that background screenshots and 2FA codes are flowing privately (E2EE), and acts immediately via `Cmd+V`, drag-and-drop, one-click OCR, Quick-Snap, or Send Clipboard.

FIRST VIEWPORT: On Android (`390x844`), an obsidian top rail houses the PortalDrop wordmark, 4-dot telemetry strip, and Home/Work/+Pair Mac pills; below sits a two-column Quick-Snap + Send Clipboard action pair, a hairline-bordered card with OS-native Auto-Send Screenshots and Auto-Send 2FA toggles, and a uniform 2-column grid of recent handoffs. On macOS, a clean menu-bar popover mirrors the obsidian header + 4-dot telemetry bar + Send Clipboard action + 15-item history, while incoming items pop in a non-activating bottom-right Light-Table HUD panel.

FORM: Studio Light-Table (grounded candidate 7 of 7), seed:9fa366615e835ce1.

FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance.
