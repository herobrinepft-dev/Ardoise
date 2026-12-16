import Foundation

/// Everything the Apple Watch displays, sent by the iPhone through WatchConnectivity.
/// The watch never logs in to École Directe itself.
struct WatchPayload: Codable {
    struct Subject: Codable, Hashable, Identifiable { var id: String { code + name }; var name: String; var code: String; var avg: Double; var classAvg: Double? }
    struct Grade: Codable, Hashable, Identifiable {
        var id: String; var subject: String; var code: String; var value: String; var outOf: Double; var on20: Double?
        var title: String; var date: Date?; var classAvg: Double?; var coef: Double
    }
    struct Homework: Codable, Hashable, Identifiable { var id: Int; var subject: String; var code: String; var due: Date; var text: String; var test: Bool; var done: Bool }
    struct Message: Codable, Hashable, Identifiable { var id: Int; var from: String; var subject: String; var date: Date?; var read: Bool }

    var snapshot: WidgetSnapshot
    var className: String
    var subjects: [Subject]
    var grades: [Grade]
    var homework: [Homework]
    var messages: [Message]
    var absences: Int
    var unjustified: Int
    var delays: Int
    var sanctions: Int

    static let empty = WatchPayload(snapshot: .empty, className: "", subjects: [], grades: [], homework: [], messages: [], absences: 0, unjustified: 0, delays: 0, sanctions: 0)

    func encoded() -> Data? { try? JSONEncoder().encode(self) }
    static func decode(_ d: Data) -> WatchPayload? { try? JSONDecoder().decode(WatchPayload.self, from: d) }
}
