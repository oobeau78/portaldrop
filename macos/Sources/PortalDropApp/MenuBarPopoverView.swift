import SwiftUI
import AppKit
import PortalDropCore

struct MenuBarPopoverView: View {
    @ObservedObject var coordinator: HandoffCoordinator
    @ObservedObject var updateChecker: UpdateChecker
    @ObservedObject var popoverState: PopoverState
    let onTogglePin: () -> Void
    @Environment(\.colorScheme) private var colorScheme
    @State private var showingQR = false
    @State private var sendFeedback: String?

    var body: some View {
        VStack(spacing: 0) {
            // Obsidian header rail
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("PortalDrop")
                            .font(.system(size: 15, weight: .bold))
                            .foregroundStyle(.white)
                        Text(coordinator.config?.macName ?? "My Mac")
                            .font(.system(size: 11, design: .monospaced))
                            .foregroundStyle(StudioTheme.slateMuted)
                    }
                    Spacer()
                    ChannelTelemetryBar(
                        activeChannel: coordinator.connectionStatus == .localReady ? .localWifi : .cloudRelay,
                        activeKind: coordinator.recentItems.first?.kind
                    )
                }

                HStack(spacing: 8) {
                    statusPill
                    Spacer()
                    Button(action: onTogglePin) {
                        Image(systemName: popoverState.isPinned ? "pin.fill" : "pin")
                            .font(.system(size: 11, weight: .semibold))
                            .frame(width: 26, height: 24)
                            .background(
                                popoverState.isPinned ? StudioTheme.studioTeal : StudioTheme.obsidianCard,
                                in: RoundedRectangle(cornerRadius: 7)
                            )
                            .foregroundStyle(.white)
                    }
                    .buttonStyle(.plain)
                    .help(popoverState.isPinned ? "Unpin popover" : "Pin open for drag & drop")
                    .accessibilityLabel(popoverState.isPinned ? "Unpin popover" : "Pin popover open")

                    Button(action: { showingQR.toggle() }) {
                        Label(showingQR ? "History" : "Pair Phone", systemImage: showingQR ? "clock" : "qrcode")
                            .font(.system(size: 11, weight: .semibold))
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(StudioTheme.obsidianCard, in: RoundedRectangle(cornerRadius: 7))
                            .foregroundStyle(.white)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(14)
            .background(StudioTheme.obsidianRail)

            if let update = updateChecker.availableUpdate {
                updateBanner(update)
            }

            if showingQR, let cfg = coordinator.config {
                QRPairingView(
                    config: cfg,
                    onRegenerate: { coordinator.regeneratePairing() },
                    onDone: { showingQR = false }
                )
                .background(StudioTheme.matBackground(colorScheme))
            } else {
                mainContent
                    .background(StudioTheme.matBackground(colorScheme))
            }
        }
        .frame(width: 340)
    }

    private var statusPill: some View {
        let isPaired = coordinator.config?.pairedPhoneName != nil || !coordinator.recentItems.isEmpty
        return HStack(spacing: 6) {
            Circle()
                .fill(isPaired ? (coordinator.connectionStatus == .localReady ? StudioTheme.localEmerald : StudioTheme.relayAmber) : StudioTheme.relayAmber)
                .frame(width: 7, height: 7)
            Text(isPaired ? (coordinator.config?.pairedPhoneName ?? coordinator.connectionStatus.rawValue) : "Waiting to Pair")
                .font(.system(size: 11, weight: .semibold))
                .foregroundStyle(.white)
        }
        .padding(.horizontal, 9)
        .padding(.vertical, 5)
        .background(StudioTheme.obsidianCard, in: RoundedRectangle(cornerRadius: 7))
    }

    private var mainContent: some View {
        VStack(spacing: 12) {
            // Primary action: Send Mac Clipboard to Android
            Button(action: sendClipboard) {
                HStack {
                    Image(systemName: "arrow.up.forward.app.fill")
                        .font(.system(size: 13))
                    Text(sendFeedback ?? "Send Mac Clipboard to Phone")
                        .font(.system(size: 12, weight: .semibold))
                    Spacer()
                    Text("Link / Text")
                        .font(.system(size: 10, design: .monospaced))
                        .opacity(0.85)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .background(StudioTheme.studioTeal, in: RoundedRectangle(cornerRadius: 10))
                .foregroundStyle(.white)
            }
            .buttonStyle(.plain)

            // Recent handoffs (uniform whole-cell tiles / rows)
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Text("RECENT HANDOFFS")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundStyle(.secondary)
                        .tracking(0.6)
                    Spacer()
                    Toggle("Auto-Copy", isOn: $coordinator.autoCopyToClipboard)
                        .toggleStyle(.switch)
                        .controlSize(.mini)
                        .font(.system(size: 11))
                }

                if coordinator.recentItems.isEmpty {
                    VStack(spacing: 6) {
                        Image(systemName: "iphone.and.arrow.forward")
                            .font(.system(size: 20))
                            .foregroundStyle(.secondary)
                        Text("Take a screenshot on Android")
                            .font(.system(size: 12, weight: .semibold))
                        Text("It will land straight on your Mac clipboard.")
                            .font(.system(size: 11))
                            .foregroundStyle(.secondary)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 24)
                    .background(StudioTheme.cardBackground(colorScheme), in: RoundedRectangle(cornerRadius: 10))
                    .overlay(RoundedRectangle(cornerRadius: 10).stroke(StudioTheme.hairline(colorScheme), lineWidth: 1))
                } else {
                    ScrollView {
                        LazyVStack(spacing: 8) {
                            ForEach(coordinator.recentItems) { item in
                                historyRow(item)
                            }
                        }
                    }
                    .frame(maxHeight: 260)
                }
            }

            Divider()

            HStack {
                Text("v\(updateChecker.currentVersion) · E2EE · Auto-cleans 24h")
                    .font(.system(size: 10, design: .monospaced))
                    .foregroundStyle(.secondary)
                Spacer()
                Button("Quit") {
                    NSApplication.shared.terminate(nil)
                }
                .font(.system(size: 11, weight: .medium))
                .buttonStyle(.plain)
                .foregroundStyle(.secondary)
            }
        }
        .padding(14)
    }

    private func updateBanner(_ update: UpdateInfo) -> some View {
        Button(action: { NSWorkspace.shared.open(update.downloadURL) }) {
            HStack(spacing: 8) {
                Image(systemName: "arrow.down.circle.fill")
                    .font(.system(size: 13, weight: .semibold))
                Text("Update available (v\(update.version))")
                    .font(.system(size: 11, weight: .semibold))
                Spacer()
                Text("Download →")
                    .font(.system(size: 11, weight: .bold))
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(StudioTheme.relayAmber.opacity(0.18), in: Rectangle())
            .foregroundStyle(colorScheme == .dark ? StudioTheme.relayAmber : Color(red: 0.58, green: 0.32, blue: 0.0))
        }
        .buttonStyle(.plain)
        .help("Download PortalDrop v\(update.version)")
    }

    @ViewBuilder
    private func historyRow(_ item: HandoffItem) -> some View {
        let rowContent = HStack(spacing: 10) {
            if let path = item.localFilePath, let img = NSImage(contentsOfFile: path) {
                Image(systemName: "line.3.horizontal")
                    .font(.system(size: 10, weight: .semibold))
                    .foregroundStyle(.secondary.opacity(0.6))
                    .frame(width: 10)
                Image(nsImage: img)
                    .resizable()
                    .scaledToFill()
                    .frame(width: 44, height: 44)
                    .clipShape(RoundedRectangle(cornerRadius: 6))
            } else {
                ZStack {
                    RoundedRectangle(cornerRadius: 6)
                        .fill(StudioTheme.obsidianRail)
                        .frame(width: 44, height: 44)
                    Image(systemName: item.kind == .otp ? "key.fill" : (item.kind == .link ? "link" : "doc.on.clipboard"))
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(.white)
                }
            }

            VStack(alignment: .leading, spacing: 3) {
                Text(item.text ?? item.filename ?? item.kind.rawValue.capitalized)
                    .font(item.kind == .otp ? .system(size: 14, weight: .bold, design: .monospaced) : .system(size: 12, weight: .semibold))
                    .lineLimit(1)
                HStack(spacing: 6) {
                    Text(item.channel.rawValue)
                        .font(.system(size: 9, weight: .bold, design: .monospaced))
                        .padding(.horizontal, 5)
                        .padding(.vertical, 1)
                        .background(
                            (item.channel == .localWifi ? StudioTheme.localEmerald : StudioTheme.relayAmber).opacity(0.15),
                            in: RoundedRectangle(cornerRadius: 4)
                        )
                        .foregroundStyle(item.channel == .localWifi ? StudioTheme.localEmerald : StudioTheme.relayAmber)
                    Text(item.createdAt, style: .relative)
                        .font(.system(size: 10, design: .monospaced))
                        .foregroundStyle(.secondary)
                }
            }

            Spacer()

            Button(action: { copyAgain(item) }) {
                Image(systemName: "doc.on.doc")
                    .font(.system(size: 11))
                    .foregroundStyle(StudioTheme.studioTeal)
            }
            .buttonStyle(.plain)
            .help("Copy to clipboard")
        }
        .padding(8)
        .background(StudioTheme.cardBackground(colorScheme), in: RoundedRectangle(cornerRadius: 10))
        .overlay(RoundedRectangle(cornerRadius: 10).stroke(StudioTheme.hairline(colorScheme), lineWidth: 1))

        if let path = item.localFilePath {
            rowContent
                .onDrag {
                    makeDragProvider(for: path)
                } preview: {
                    dragPreview(for: item, path: path)
                }
                .help("Drag into Finder or any app")
        } else {
            rowContent
        }
    }

    private func makeDragProvider(for path: String) -> NSItemProvider {
        let url = URL(fileURLWithPath: path)
        return NSItemProvider(contentsOf: url) ?? NSItemProvider(object: url as NSURL)
    }

    private func dragPreview(for item: HandoffItem, path: String) -> some View {
        HStack(spacing: 8) {
            if let img = NSImage(contentsOfFile: path) {
                Image(nsImage: img)
                    .resizable()
                    .scaledToFill()
                    .frame(width: 40, height: 40)
                    .clipShape(RoundedRectangle(cornerRadius: 6))
            }
            Text(item.filename ?? "Image")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(.white)
                .lineLimit(1)
        }
        .padding(8)
        .background(StudioTheme.obsidianRail, in: RoundedRectangle(cornerRadius: 10))
    }

    private func copyAgain(_ item: HandoffItem) {
        if let path = item.localFilePath {
            ClipboardService.copyImage(fileURL: URL(fileURLWithPath: path))
        } else if let text = item.text {
            ClipboardService.copyText(text)
        }
    }

    private func sendClipboard() {
        Task {
            do {
                _ = try await coordinator.sendClipboardToPhone()
                sendFeedback = "Sent to Android ✓"
            } catch {
                sendFeedback = error.localizedDescription
            }
            try? await Task.sleep(for: .seconds(2.5))
            sendFeedback = nil
        }
    }
}
