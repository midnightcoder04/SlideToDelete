import SwiftUI

extension Color {
    nonisolated init(hex: UInt32) {
        self.init(.sRGB, red: Double(hex >> 16 & 255) / 255, green: Double(hex >> 8 & 255) / 255, blue: Double(hex & 255) / 255)
    }

    /// Behind white text. The accent colour itself is pale in dark mode, for text on black.
    nonisolated static let brandFill = Color(hex: 0x3A57D5)
}

extension Int64 {
    nonisolated var sizeText: String { formatted(.byteCount(style: .file, spellsOutZero: false)) }
}

nonisolated struct DeviceStorage: Equatable, Sendable {
    let free: Int64
    let total: Int64

    var usedFraction: Double { Double(total - free) / Double(total) }

    /// Free space as iOS counts it: what it can make room for when something important needs it.
    static func read() -> DeviceStorage? {
        guard let values = try? URL.homeDirectory.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey, .volumeTotalCapacityKey]),
              let free = values.volumeAvailableCapacityForImportantUsage, let total = values.volumeTotalCapacity, total > 0 else { return nil }
        return DeviceStorage(free: free, total: Int64(total))
    }
}
