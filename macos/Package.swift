// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "PortalDrop",
    platforms: [
        .macOS(.v14)
    ],
    products: [
        .library(name: "PortalDropCore", targets: ["PortalDropCore"]),
        .executable(name: "PortalDropApp", targets: ["PortalDropApp"])
    ],
    targets: [
        .target(
            name: "PortalDropCore",
            path: "Sources/PortalDropCore"
        ),
        .executableTarget(
            name: "PortalDropApp",
            dependencies: ["PortalDropCore"],
            path: "Sources/PortalDropApp"
        ),
        .testTarget(
            name: "PortalDropCoreTests",
            dependencies: ["PortalDropCore"],
            path: "Tests/PortalDropCoreTests"
        )
    ]
)
