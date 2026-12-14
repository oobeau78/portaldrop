import AppKit
import SwiftUI
import PortalDropCore

@MainActor
final class CornerHUDController {
    private var panel: NSPanel?
    private var dismissTask: Task<Void, Never>?
    private var isHovering = false

    func show(item: HandoffItem, duration: Double) {
        dismissTask?.cancel()

        let hudView = CornerHUDView(
            item: item,
            onDismiss: { [weak self] in self?.hide() },
            onHoverChange: { [weak self] hovering in
                self?.isHovering = hovering
                if !hovering {
                    self?.scheduleDismiss(after: 3.0)
                } else {
                    self?.dismissTask?.cancel()
                }
            }
        )

        let hosting = NSHostingView(rootView: hudView)
        hosting.frame = NSRect(x: 0, y: 0, width: 344, height: item.localFilePath != nil ? 164 : 108)

        let panel = self.panel ?? makePanel(contentRect: hosting.frame)
        panel.contentView = hosting
        panel.setContentSize(hosting.frame.size)
        positionBottomRight(panel: panel)
        panel.orderFrontRegardless()
        self.panel = panel

        scheduleDismiss(after: duration)
    }

    func hide() {
        dismissTask?.cancel()
        panel?.orderOut(nil)
    }

    private func scheduleDismiss(after seconds: Double) {
        dismissTask?.cancel()
        dismissTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(seconds))
            guard !Task.isCancelled else { return }
            if self?.isHovering == false {
                self?.hide()
            }
        }
    }

    private func makePanel(contentRect: NSRect) -> NSPanel {
        let p = NSPanel(
            contentRect: contentRect,
            styleMask: [.nonactivatingPanel, .borderless],
            backing: .buffered,
            defer: false
        )
        p.isFloatingPanel = true
        p.level = .floating
        p.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary]
        p.backgroundColor = .clear
        p.isOpaque = false
        p.hasShadow = true
        p.hidesOnDeactivate = false
        return p
    }

    private func positionBottomRight(panel: NSPanel) {
        guard let screen = NSScreen.main ?? NSScreen.screens.first else { return }
        let visible = screen.visibleFrame
        let x = visible.maxX - panel.frame.width - 20
        let y = visible.minY + 20
        panel.setFrameOrigin(NSPoint(x: x, y: y))
    }
}

struct CornerHUDView: View {
    let item: HandoffItem
    let onDismiss: () -> Void
    let onHoverChange: (Bool) -> Void

    @State private var ocrState: String = "Copy Text"
    @State private var isRunningOCR = false

    var body: some View {
        VStack(spacing: 0) {
            // Obsidian header bar with 4-dot telemetry
            HStack(spacing: 8) {
                Text("PortalDrop")
                    .font(.system(size: 12, weight: .bold))
                    .foregroundStyle(.white)
                Text(item.channel.rawValue)
                    .font(.system(size: 10, weight: .bold, design: .monospaced))
                    .foregroundStyle(item.channel == .localWifi ? Color(red: 0.20, green: 0.83, blue: 0.60) : Color(red: 0.98, green: 0.75, blue: 0.14))
                    .padding(.horizontal, 6)
                    .padding(.vertical, 2)
                    .background(Color.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 4))
                Spacer()
                ChannelTelemetryBar(activeChannel: item.channel, activeKind: item.kind)
                Button(action: onDismiss) {
                    Image(systemName: "xmark")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundStyle(StudioTheme.slateMuted)
                        .frame(width: 20, height: 20)
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(StudioTheme.obsidianRail)

            // Calibrated neutral mat body
            HStack(spacing: 12) {
                if let path = item.localFilePath, let nsImage = NSImage(contentsOfFile: path) {
                    Image(nsImage: nsImage)
                        .resizable()
                        .scaledToFill()
                        .frame(width: 78, height: 78)
                        .clipShape(RoundedRectangle(cornerRadius: 8))
                        .overlay(
                            RoundedRectangle(cornerRadius: 8)
                                .stroke(StudioTheme.hairlineLight, lineWidth: 1)
                        )
                        .onDrag {
                            NSItemProvider(object: URL(fileURLWithPath: path) as NSURL)
                        }
                }

                VStack(alignment: .leading, spacing: 4) {
                    if item.kind == .otp, let code = item.text {
                        Text(formatOTP(code))
                            .font(.system(size: 24, weight: .bold, design: .monospaced))
                            .foregroundStyle(StudioTheme.obsidianRail)
                            .tracking(2)
                        Text("2FA code copied · Cmd+V ready")
                            .font(.system(size: 11, weight: .medium))
                            .foregroundStyle(.secondary)
                    } else if item.kind == .link, let urlStr = item.text {
                        Text(urlStr)
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(StudioTheme.obsidianRail)
                            .lineLimit(2)
                        Text("Link copied to clipboard")
                            .font(.system(size: 11))
                            .foregroundStyle(.secondary)
                    } else if let text = item.text {
                        Text(text)
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(StudioTheme.obsidianRail)
                            .lineLimit(2)
                        Text("Copied · Cmd+V ready")
                            .font(.system(size: 11))
                            .foregroundStyle(.secondary)
                    } else {
                        Text(item.kind == .screenshot ? "Screenshot Ready" : "Photo Ready")
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(StudioTheme.obsidianRail)
                        Text("Copied to clipboard · Drag or Cmd+V")
                            .font(.system(size: 11))
                            .foregroundStyle(.secondary)
                    }

                    HStack(spacing: 8) {
                        if let path = item.localFilePath {
                            Button(action: { runOCR(path: path) }) {
                                HStack(spacing: 4) {
                                    Image(systemName: "text.viewfinder")
                                        .font(.system(size: 10, weight: .semibold))
                                    Text(ocrState)
                                        .font(.system(size: 11, weight: .semibold))
                                }
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(StudioTheme.studioTeal, in: RoundedRectangle(cornerRadius: 6))
                                .foregroundStyle(.white)
                            }
                            .buttonStyle(.plain)
                            .disabled(isRunningOCR)
                        }
                        if item.kind == .link, let raw = item.text, let url = URL(string: raw) {
                            Button("Open Link") {
                                NSWorkspace.shared.open(url)
                                onDismiss()
                            }
                            .font(.system(size: 11, weight: .semibold))
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(StudioTheme.studioTeal, in: RoundedRectangle(cornerRadius: 6))
                            .foregroundStyle(.white)
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.top, 4)
                }
                Spacer(minLength: 0)
            }
            .padding(12)
            .background(StudioTheme.matLight)
        }
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .overlay(
            RoundedRectangle(cornerRadius: 12)
                .stroke(Color.black.opacity(0.14), lineWidth: 1)
        )
        .onHover(perform: onHoverChange)
    }

    private func formatOTP(_ raw: String) -> String {
        if raw.count == 6 {
            return "\(raw.prefix(3)) \(raw.suffix(3))"
        }
        return raw
    }

    private func runOCR(path: String) {
        isRunningOCR = true
        ocrState = "Reading…"
        Task {
            do {
                let text = try await VisionOCRService.recognizeText(at: URL(fileURLWithPath: path))
                await MainActor.run {
                    if !text.isEmpty {
                        ClipboardService.copyText(text)
                        ocrState = "Text Copied"
                    } else {
                        ocrState = "No Text Found"
                    }
                    isRunningOCR = false
                }
            } catch {
                await MainActor.run {
                    ocrState = "OCR Failed"
                    isRunningOCR = false
                }
            }
        }
    }
}
