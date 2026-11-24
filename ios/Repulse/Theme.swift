import SwiftUI

/// The exact look of the Android app: true black, green-tinted cards, electric mint, lime rings.
enum Palette {
    static let background = Color.black
    static let surfaceLowest = Color(red: 0x05 / 255, green: 0x08 / 255, blue: 0x06 / 255)
    static let surfaceLow = Color(red: 0x0B / 255, green: 0x12 / 255, blue: 0x0E / 255)
    static let card = Color(red: 0x11 / 255, green: 0x1A / 255, blue: 0x15 / 255)
    static let cardHigh = Color(red: 0x18 / 255, green: 0x24 / 255, blue: 0x1D / 255)
    static let cardHighest = Color(red: 0x21 / 255, green: 0x30 / 255, blue: 0x27 / 255)
    static let line = Color(red: 0x2B / 255, green: 0x3A / 255, blue: 0x31 / 255)
    static let outlineVariant = Color(red: 0x1C / 255, green: 0x28 / 255, blue: 0x21 / 255)
    static let mint = Color(red: 0x55 / 255, green: 0xE6 / 255, blue: 0xB1 / 255)
    static let mintDeep = Color(red: 0x0D / 255, green: 0x33 / 255, blue: 0x25 / 255)
    static let onPrimary = Color(red: 0x03 / 255, green: 0x2A / 255, blue: 0x1C / 255)
    static let onPrimaryContainer = Color(red: 0xB4 / 255, green: 0xF7 / 255, blue: 0xDD / 255)
    static let lime = Color(red: 0xB8 / 255, green: 0xF4 / 255, blue: 0x3A / 255)
    static let text = Color(red: 0xF2 / 255, green: 0xF4 / 255, blue: 0xF5 / 255)
    static let muted = Color(red: 0xA3 / 255, green: 0xAB / 255, blue: 0xB2 / 255)
    static let coral = Color(red: 1, green: 0x77 / 255, blue: 0x7A / 255)
    static let bowflexRed = Color(red: 0xD2 / 255, green: 0x3B / 255, blue: 0x3F / 255)
    static let gold = Color(red: 0xFF / 255, green: 0xC9 / 255, blue: 0x4D / 255)
}

extension Font {
    static func number(_ size: CGFloat) -> Font {
        .system(size: size, weight: .black, design: .rounded).monospacedDigit()
    }
}
