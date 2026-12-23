import AppKit
import Combine
import SwiftUI
import PortalDropCore

@MainActor
final class PopoverState: ObservableObject {
    @Published var isPinned: Bool = false
}

@main
@MainActor
final class PortalDropMain: NSObject, NSApplicationDelegate {
    private static var retainedDelegate: PortalDropMain?
    private var statusItem: NSStatusItem!
    private var popover: NSPopover!
    private var popoverState = PopoverState()
    private var coordinator: HandoffCoordinator!
    private var updateChecker: UpdateChecker!
    private var hudController: CornerHUDController!
    private var cancellables = Set<AnyCancellable>()

    static func main() {
        let app = NSApplication.shared
        let delegate = PortalDropMain()
        retainedDelegate = delegate
        app.delegate = delegate
        app.setActivationPolicy(.accessory)
        app.run()
    }

    func applicationDidFinishLaunching(_ notification: Notification) {
        coordinator = HandoffCoordinator()
        updateChecker = UpdateChecker()
        updateChecker.startPeriodicChecks()
        hudController = CornerHUDController()

        hudController.onOpenTray = { [weak self] in
            self?.openPopover(pinned: true)
        }

        coordinator.onItemArrived = { [weak self] item in
            guard let self else { return }
            self.hudController.show(item: item, duration: self.coordinator.hudDurationSeconds)
        }

        statusItem = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
        updateStatusItemIcon(hasUpdate: false)
        if let button = statusItem.button {
            button.action = #selector(togglePopover)
            button.target = self
        }

        updateChecker.$availableUpdate
            .receive(on: RunLoop.main)
            .sink { [weak self] update in
                self?.updateStatusItemIcon(hasUpdate: update != nil, version: update?.version)
            }
            .store(in: &cancellables)

        let pop = NSPopover()
        pop.behavior = .transient
        pop.contentSize = NSSize(width: 340, height: 480)
        pop.contentViewController = NSHostingController(
            rootView: MenuBarPopoverView(
                coordinator: coordinator,
                updateChecker: updateChecker,
                popoverState: popoverState,
                onTogglePin: { [weak self] in
                    guard let self else { return }
                    self.setPopoverPinned(!self.popoverState.isPinned)
                }
            )
        )
        self.popover = pop

        // Open popover automatically on launch so the user immediately sees PortalDrop
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { [weak self] in
            self?.togglePopover()
        }
    }

    private func updateStatusItemIcon(hasUpdate: Bool, version: String? = nil) {
        guard let button = statusItem.button else { return }
        guard let base = NSImage(systemSymbolName: "arrow.down.circle.fill", accessibilityDescription: "PortalDrop") else {
            button.title = hasUpdate ? "PD•" : "PD"
            button.toolTip = hasUpdate ? "PortalDrop — Update available" : "PortalDrop"
            return
        }

        if !hasUpdate {
            base.isTemplate = true
            button.image = base
            button.toolTip = "PortalDrop"
            return
        }

        let size = NSSize(width: 22, height: 18)
        let badged = NSImage(size: size, flipped: false) { rect in
            // Draw base symbol tinted with menu bar label color
            NSColor.labelColor.set()
            let iconRect = NSRect(x: 1, y: 0, width: 17, height: 17)
            let symbolConfig = NSImage.SymbolConfiguration(pointSize: 15, weight: .regular)
                .applying(.init(hierarchicalColor: .labelColor))
            let tinted = base.withSymbolConfiguration(symbolConfig) ?? base
            tinted.draw(in: iconRect)

            // Draw amber update dot in top-right corner
            let dotRect = NSRect(x: rect.width - 7, y: rect.height - 7, width: 6.5, height: 6.5)
            NSColor.systemOrange.setFill()
            NSBezierPath(ovalIn: dotRect).fill()
            return true
        }
        badged.isTemplate = false
        button.image = badged
        if let version {
            button.toolTip = "PortalDrop — Update available (v\(version))"
        } else {
            button.toolTip = "PortalDrop — Update available"
        }
    }

    private func setPopoverPinned(_ pinned: Bool) {
        popoverState.isPinned = pinned
        popover.behavior = pinned ? .applicationDefined : .transient
    }

    private func openPopover(pinned: Bool = false) {
        if pinned {
            setPopoverPinned(true)
        }
        guard let button = statusItem.button else { return }
        if !popover.isShown {
            popover.show(relativeTo: button.bounds, of: button, preferredEdge: .minY)
        }
        popover.contentViewController?.view.window?.makeKey()
    }

    @objc private func togglePopover() {
        guard let button = statusItem.button else { return }
        if popover.isShown {
            popover.performClose(nil)
        } else {
            popover.show(relativeTo: button.bounds, of: button, preferredEdge: .minY)
            popover.contentViewController?.view.window?.makeKey()
        }
    }
}
