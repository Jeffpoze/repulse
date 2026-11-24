import SwiftUI

/// The same look as the Android app: true black, green-tinted cards, electric mint, lime rings.
enum Palette {
    static let background = Color.black
    static let card = Color(red: 0x11 / 255, green: 0x1A / 255, blue: 0x15 / 255)
    static let cardHigh = Color(red: 0x18 / 255, green: 0x24 / 255, blue: 0x1D / 255)
    static let cardHighest = Color(red: 0x21 / 255, green: 0x30 / 255, blue: 0x27 / 255)
    static let mint = Color(red: 0x55 / 255, green: 0xE6 / 255, blue: 0xB1 / 255)
    static let mintDeep = Color(red: 0x0D / 255, green: 0x33 / 255, blue: 0x25 / 255)
    static let lime = Color(red: 0xB8 / 255, green: 0xF4 / 255, blue: 0x3A / 255)
    static let text = Color(red: 0xF2 / 255, green: 0xF4 / 255, blue: 0xF5 / 255)
    static let muted = Color(red: 0xA3 / 255, green: 0xAB / 255, blue: 0xB2 / 255)
    static let coral = Color(red: 1, green: 0x77 / 255, blue: 0x7A / 255)
}

extension Font {
    static func number(_ size: CGFloat) -> Font { .system(size: size, weight: .bold, design: .rounded).monospacedDigit() }
}
