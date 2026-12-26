// swift-tools-version: 6.2
import PackageDescription

let package = Package(
    name: "SlideCore",
    platforms: [.iOS("27.0"), .macOS("26.0")],
    products: [.library(name: "SlideCore", targets: ["SlideCore"])],
    dependencies: [
        // The only outside dependency of the iOS app (MIT). Pinned deliberately.
        .package(url: "https://github.com/groue/GRDB.swift.git", exact: "7.12.1"),
    ],
    targets: [
        .target(name: "SlideCore", dependencies: [.product(name: "GRDB", package: "GRDB.swift")]),
        .testTarget(name: "SlideCoreTests", dependencies: ["SlideCore"]),
    ]
)
