// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "RoadGuardCore",
    defaultLocalization: "es",
    platforms: [
        .iOS(.v16),
        .macOS(.v13)
    ],
    products: [
        .library(
            name: "RoadGuardCore",
            targets: ["RoadGuardCore"]
        )
    ],
    targets: [
        .target(
            name: "RoadGuardCore",
            dependencies: [],
            path: "Sources/RoadGuardCore"
        ),
        .testTarget(
            name: "RoadGuardCoreTests",
            dependencies: ["RoadGuardCore"],
            path: "Tests/RoadGuardCoreTests"
        )
    ]
)
