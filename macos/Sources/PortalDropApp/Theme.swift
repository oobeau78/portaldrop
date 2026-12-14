import SwiftUI
import PortalDropCore

enum StudioTheme {
    // Studio Light-Table tokens (calibrated neutral mat + obsidian header rail)
    static let obsidianRail = Color(red: 0.078, green: 0.098, blue: 0.137) // #141923
    static let obsidianCard = Color(red: 0.129, green: 0.157, blue: 0.212) // #212836
    static let matLight = Color(red: 0.965, green: 0.969, blue: 0.976)     // #F6F7F9
    static let matDark = Color(red: 0.067, green: 0.075, blue: 0.094)      // #111318
    static let studioTeal = Color(red: 0.051, green: 0.580, blue: 0.533)   // #0D9488
    static let localEmerald = Color(red: 0.020, green: 0.588, blue: 0.412) // #059669
    static let relayAmber = Color(red: 0.851, green: 0.467, blue: 0.024)   // #D97706
    static let slateMuted = Color(red: 0.580, green: 0.639, blue: 0.722)   // #94A3B8
    static let hairlineLight = Color(red: 0.886, green: 0.906, blue: 0.933)
    static let hairlineDark = Color(red: 0.176, green: 0.212, blue: 0.275)

    static func matBackground(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? matDark : matLight
    }

    static func cardBackground(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? Color(red: 0.106, green: 0.122, blue: 0.157) : Color.white
    }

    static func hairline(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? hairlineDark : hairlineLight
    }
}

/// Signature Studio Light-Table 4-dot Channel Telemetry Bar:
/// Screenshot (Teal) · Local Wi-Fi (Emerald) · Cloud Relay (Amber) · 2FA/Text (Slate)
struct ChannelTelemetryBar: View {
    let activeChannel: TransportChannel?
    let activeKind: HandoffKind?

    var body: some View {
        HStack(spacing: 5) {
            Circle()
                .fill(StudioTheme.studioTeal)
                .frame(width: 7, height: 7)
                .opacity(activeKind == .screenshot || activeKind == .photo || activeKind == nil ? 1.0 : 0.4)
            Circle()
                .fill(StudioTheme.localEmerald)
                .frame(width: 7, height: 7)
                .opacity(activeChannel == .localWifi || activeChannel == nil ? 1.0 : 0.35)
            Circle()
                .fill(StudioTheme.relayAmber)
                .frame(width: 7, height: 7)
                .opacity(activeChannel == .cloudRelay ? 1.0 : 0.45)
            Circle()
                .fill(StudioTheme.slateMuted)
                .frame(width: 7, height: 7)
                .opacity(activeKind == .otp || activeKind == .link || activeKind == .text ? 1.0 : 0.5)
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 5)
        .background(Color.white.opacity(0.08), in: Capsule())
        .accessibilityLabel("Channel telemetry status")
    }
}
