import Foundation
import SwiftUI
#if canImport(ActivityKit)
import ActivityKit
#endif

// Code shared by the app and its widget extension (home / lock screen widgets, Live Activity).

/// A lesson as stored for widgets and the watch.
struct SharedLesson: Codable, Hashable, Identifiable {
    var id: String { "\(start.timeIntervalSince1970)-\(subject)" }
    var subject: String
    var code: String
    var room: String
    var teacher: String
    var start: Date
    var end: Date
    var cancelled: Bool
    var with: String
}

/// What the widgets display, written by the app into the shared App Group container.
struct WidgetSnapshot: Codable {
    var updated: Date
    var student: String
    var lessons: [SharedLesson]
    var average: Double?
    var classAverage: Double?
    var period: String
    var todo: Int
    var tests: Int
    var unread: Int
    var palette: Int

    static let empty = WidgetSnapshot(updated: .distantPast, student: "", lessons: [], average: nil, classAverage: nil,
                                      period: "", todo: 0, tests: 0, unread: 0, palette: 0)

    func current(at now: Date) -> SharedLesson? {
        lessons.first { !$0.cancelled && $0.start <= now && now < $0.end }
    }

    func next(after now: Date) -> SharedLesson? {
        lessons.filter { !$0.cancelled && $0.start > now }.min { $0.start < $1.start }
    }
}

enum SharedStore {
    static let group = "group.fr.ardoise.app"
    static var defaults: UserDefaults { UserDefaults(suiteName: group) ?? .standard }

    static func save(_ s: WidgetSnapshot) {
        if let data = try? JSONEncoder().encode(s) { defaults.set(data, forKey: "snapshot") }
    }

    static func load() -> WidgetSnapshot {
        guard let data = defaults.data(forKey: "snapshot"),
              let s = try? JSONDecoder().decode(WidgetSnapshot.self, from: data) else { return .empty }
        return s
    }
}

enum Palettes {
    struct Palette { let name: String; let seed: UInt32 }
    static let all: [Palette] = [
        .init(name: "Indigo", seed: 0x4F46E5), .init(name: "Océan", seed: 0x0284C7), .init(name: "Émeraude", seed: 0x059669),
        .init(name: "Corail", seed: 0xE5484D), .init(name: "Améthyste", seed: 0x8B5CF6), .init(name: "Ambre", seed: 0xD97706),
        .init(name: "Rose", seed: 0xDB2777), .init(name: "Lagon", seed: 0x0D9488), .init(name: "Forêt", seed: 0x3F7D3A),
        .init(name: "Nuit", seed: 0x1E40AF), .init(name: "Graphite", seed: 0x57534E),
    ]

    static func color(_ index: Int) -> Color {
        Color(hex: all[max(0, min(index, all.count - 1))].seed)
    }
}

extension Color {
    init(hex: UInt32, alpha: Double = 1) {
        self.init(.sRGB, red: Double((hex >> 16) & 0xFF) / 255, green: Double((hex >> 8) & 0xFF) / 255,
                  blue: Double(hex & 0xFF) / 255, opacity: alpha)
    }

    /// "#RRGGBB" as sent by École Directe.
    init?(edHex: String) {
        let s = edHex.trimmingCharacters(in: .whitespaces)
        guard s.count == 7, s.hasPrefix("#"), let v = UInt32(s.dropFirst(), radix: 16) else { return nil }
        self.init(hex: v)
    }
}

/// Stable colour per subject (École Directe's colour when available).
func subjectColor(_ code: String, _ edColor: String = "") -> Color {
    if let c = Color(edHex: edColor) { return c }
    let palette: [UInt32] = [0x6366F1, 0x0EA5E9, 0x10B981, 0xF59E0B, 0xEF4444, 0xEC4899, 0x8B5CF6, 0x14B8A6, 0xF97316, 0x84CC16, 0x06B6D4, 0xA855F7]
    guard !code.isEmpty else { return Color(hex: palette[0]) }
    var h: UInt32 = 5381
    for b in code.uppercased().utf8 { h = (h &* 33) &+ UInt32(b) }
    return Color(hex: palette[Int(h % UInt32(palette.count))])
}

func subjectEmoji(_ subject: String) -> String {
    let s = subject.lowercased()
    func has(_ k: String...) -> Bool { k.contains { s.contains($0) } }
    if has("hist", "géo", "geo") { return "🌍" }
    if has("math") { return "📐" }
    if has("fran", "litt") { return "📖" }
    if has("anglais") { return "🇬🇧" }
    if has("espagnol") { return "🇪🇸" }
    if has("allemand") { return "🇩🇪" }
    if has("italien") { return "🇮🇹" }
    if has("physique", "chimie") { return "🧪" }
    if has("svt", "vie et de la terre", "bio") { return "🧬" }
    if has("eps", "sport") { return "⚽" }
    if has("musi") { return "🎵" }
    if has("art", "dessin") { return "🎨" }
    if has("techno", "nsi", "numérique", "info", "snt") { return "💻" }
    if has("philo") { return "💭" }
    if has("ses", "éco", "eco") { return "📈" }
    if has("latin", "grec") { return "🏛️" }
    if has("emc", "civique") { return "⚖️" }
    return "📚"
}

extension String {
    /// "HISTOIRE-GEOGRAPHIE" → "Histoire-geographie"
    var cap: String { let l = lowercased(); return l.prefix(1).uppercased() + l.dropFirst() }
}

let hmFormatter: DateFormatter = {
    let f = DateFormatter(); f.locale = Locale(identifier: "fr_FR"); f.dateFormat = "HH:mm"; return f
}()

extension Date {
    var hm: String { hmFormatter.string(from: self) }
}

#if canImport(ActivityKit) && os(iOS)
/// Live Activity: current or upcoming lesson on the lock screen and in the Dynamic Island.
struct LessonActivityAttributes: ActivityAttributes {
    public struct ContentState: Codable, Hashable {
        var subject: String
        var emoji: String
        var room: String
        var teacher: String
        var start: Date
        var end: Date
        var live: Bool
        var next: String
        var palette: Int
    }
    var student: String
}
#endif

/// A closed range that never traps when the end is already in the past.
func safeRange(_ a: Date, _ b: Date) -> ClosedRange<Date> { a <= b ? a...b : b...b }
