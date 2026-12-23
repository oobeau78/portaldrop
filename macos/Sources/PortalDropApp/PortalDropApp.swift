import AppKit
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
        if let button = statusItem.button {
            if let img = NSImage(systemSymbolName: "arrow.down.circle.fill", accessibilityDescription: "PortalDrop") {
                img.isTemplate = true
                button.image = img
            } else {
                button.title = "PD"
            }
            button.toolTip = "PortalDrop"
            button.action = #selector(togglePopover)
            button.target = self
        }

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
