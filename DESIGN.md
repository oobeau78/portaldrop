# Design System — PortalDrop (Studio Light-Table)

<!-- impeccable:design-schema 1 -->

## Visual World
**Studio Light-Table** (`seed:9fa366615e835ce1`) — A calibrated neutral mat (`#F6F7F9` light / `#111318` dark) where the user's own screenshots, photos, and 2FA codes pop at true fidelity, anchored by a deep obsidian header rail (`#141923`) and a signature 4-dot Channel Telemetry Bar.

## Color Tokens

| Role | Hex (Light / Shared) | Hex (Dark) | Usage |
| :--- | :--- | :--- | :--- |
| `obsidianRail` | `#141923` | `#141923` | Top header rail (Android & Mac popover/HUD) |
| `obsidianCard` | `#212836` | `#212836` | Secondary pills & controls inside obsidian rail |
| `matBackground` | `#F6F7F9` | `#111318` | Primary calibrated neutral canvas |
| `cardSurface` | `#FFFFFF` | `#1B1F28` | Toggles, history tiles, empty states |
| `studioTeal` | `#0D9488` | `#0D9488` | Primary action fill (Quick-Snap, Send Clipboard, OCR) |
| `studioTealLink` | `#0F766E` | `#2DD4BF` | WCAG AA text/link accent on white/dark surfaces |
| `localEmerald` | `#059669` | `#34D399` | Local Wi-Fi lock indicator & badge |
| `relayAmber` | `#D97706` | `#F59E0B` | Cloud Relay fallback & Waiting-to-Pair indicator |
| `slateMuted` | `#64748B` | `#94A3B8` | Secondary metadata and quiet labels |
| `hairline` | `#E2E7EE` | `#2D3646` | 1px / 1dp structural borders (declared once) |

## Typography
- **macOS:** Native `SF Pro` (system sans) for UI controls & labels; `SF Mono` tabular monospace for 2FA digits, latency, timestamps, and pair hashes.
- **Android:** Native `Roboto` (Material 3 type scale) for UI controls & labels; `FontFamily.Monospace` for 2FA digits, transport badges, and timestamps.

## Signature Patterns
1. **4-Dot Channel Telemetry Bar:** Four 7pt/7dp dots inside a translucent capsule on the obsidian rail encoding Screenshot (Teal), Local Wi-Fi (Emerald), Cloud Relay (Amber), and 2FA/Text (Slate).
2. **Strict Two-Sided Split:** Compact obsidian route/action band above a hairline-bordered calibrated neutral body.
3. **Whole-Cell Uniform History:** Uniform 2-column cards on Android and consistent 44×44pt thumbnail rows on macOS.
4. **Non-Activating Corner HUD (`NSPanel`):** Floating bottom-right preview on macOS that never steals focus, pauses auto-dismiss on hover, supports native drag-and-drop, and offers one-click Apple Vision OCR.
5. **Adaptive Platform Conformance:** Native `NSStatusItem`/`NSPanel`/SF Symbols on macOS; Material 3 switches, edge-to-edge white status bar over obsidian rail, and 48dp minimum touch targets on Android.
