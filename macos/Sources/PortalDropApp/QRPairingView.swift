import SwiftUI
import CoreImage.CIFilterBuiltins
import PortalDropCore

struct QRPairingView: View {
    let config: PairingConfig
    let onRegenerate: () -> Void
    let onDone: () -> Void

    private let context = CIContext()
    private let filter = CIFilter.qrCodeGenerator()

    var body: some View {
        VStack(spacing: 14) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Pair Android Phone")
                        .font(.system(size: 14, weight: .bold))
                    Text("Open PortalDrop on Android → + Pair Mac")
                        .font(.system(size: 11))
                        .foregroundStyle(.secondary)
                }
                Spacer()
                Button("Done", action: onDone)
                    .buttonStyle(.bordered)
                    .controlSize(.small)
            }

            if let qrImage = generateQRCode(for: config) {
                Image(nsImage: qrImage)
                    .interpolation(.none)
                    .resizable()
                    .scaledToFit()
                    .frame(width: 196, height: 196)
                    .padding(12)
                    .background(Color.white, in: RoundedRectangle(cornerRadius: 12))
                    .overlay(
                        RoundedRectangle(cornerRadius: 12)
                            .stroke(StudioTheme.hairlineLight, lineWidth: 1)
                    )
            }

            VStack(spacing: 3) {
                Text(config.macName)
                    .font(.system(size: 12, weight: .semibold))
                Text("E2EE Key · Pair \(config.pairHash)")
                    .font(.system(size: 11, design: .monospaced))
                    .foregroundStyle(.secondary)
            }

            Button("Rotate Pairing Key", action: onRegenerate)
                .font(.system(size: 11, weight: .medium))
                .foregroundStyle(StudioTheme.studioTeal)
                .buttonStyle(.plain)
        }
        .padding(16)
    }

    private func generateQRCode(for cfg: PairingConfig) -> NSImage? {
        guard let jsonData = try? JSONEncoder().encode(cfg) else { return nil }
        filter.message = jsonData
        filter.correctionLevel = "M"
        guard let outputImage = filter.outputImage else { return nil }
        let scaled = outputImage.transformed(by: CGAffineTransform(scaleX: 8, y: 8))
        guard let cgImage = context.createCGImage(scaled, from: scaled.extent) else { return nil }
        return NSImage(cgImage: cgImage, size: NSSize(width: 240, height: 240))
    }
}
