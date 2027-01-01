// swift-tools-version: 6.0
import PackageDescription
let s: [SwiftSetting] = [.swiftLanguageMode(.v5)]
let package = Package(name: "prep", dependencies: [.package(path: "dep/swift-binary-parsing")], targets: [
  .target(name: "CCrypt", linkerSettings: [.linkedLibrary("crypto")]),
  .systemLibrary(name: "zlib", path: "Sources/Czlib"),
  .target(name: "Darwin", swiftSettings: s),
  .target(name: "CryptoKit", dependencies: ["CCrypt"], swiftSettings: s),
  .target(name: "HostRuntime", dependencies: ["CryptoKit"], swiftSettings: s),
  .target(name: "CActivation", cSettings: [.define("LT_ACTIVATION_LIBRARY")]),
  .target(name: "FirmwareKit", dependencies: ["CActivation","CCrypt","zlib","Darwin","CryptoKit","HostRuntime",.product(name: "BinaryParsing", package: "swift-binary-parsing")], swiftSettings: s),
  .executableTarget(name: "fwprep", dependencies: ["FirmwareKit"], swiftSettings: s)
])
