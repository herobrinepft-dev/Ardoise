import Foundation
import CryptoKit

/// "Tes potes dans ton planning" — without any server. Same ARD1 code format as the Android app:
/// "ARD1:" + base64url(raw deflate(JSON)), so iPhone and Android users can exchange codes.
enum Friends {
    static let prefix = "ARD1:"
    static let link = "ardoise://ami/"

    enum Audience: String, Codable, CaseIterable, Identifiable {
        case PERSON, CLASS, LEVEL, SCHOOL
        var id: String { rawValue }
        var label: String { ["PERSON": "Une personne", "CLASS": "Ma classe", "LEVEL": "Mon niveau", "SCHOOL": "Mon établissement"][rawValue]! }
        var detail: String {
            ["PERSON": "Toute personne à qui tu donnes le code", "CLASS": "Seuls les élèves de ta classe pourront l'ajouter",
             "LEVEL": "Les élèves du même niveau dans ton établissement", "SCHOOL": "Les élèves de ton établissement"][rawValue]!
        }
    }

    struct FriendLesson: Hashable, Codable {
        var start: Date; var end: Date; var subject: String; var code: String; var room: String; var teacher: String
    }

    struct Friend: Identifiable, Hashable {
        var id: String; var name: String; var className: String; var school: String; var color: Int
        var expires: Date; var received: Date; var lessons: [FriendLesson]
        var isRequest: Bool; var sharedBack: Bool; var hidden = false
        var expired: Bool { expires < Date().startOfDay }
    }

    struct Card {
        var id: String; var name: String; var className: String; var school: String; var audience: Audience
        var scopeHash: String; var expires: Date; var request: Bool; var lessons: [FriendLesson]
    }

    struct MyShare: Equatable {
        var name: String; var includeRooms = true; var includeTeachers = false; var audience: Audience = .PERSON; var weeks = 2; var paused = false
    }

    static let colors: [UInt32] = [0xF43F5E, 0x0EA5E9, 0x22C55E, 0xF59E0B, 0xA855F7, 0x14B8A6, 0xEC4899, 0x6366F1]

    // MARK: Storage

    private static func file(_ suffix: String) -> URL { Files.dir("friends" + suffix).appendingPathComponent("friends.json") }
    private static func root(_ sx: String) -> JSON { (try? Data(contentsOf: file(sx))).flatMap(parseJSON) ?? [:] }
    private static func write(_ sx: String, _ o: JSON) { try? jsonData(o).write(to: file(sx), options: .atomic) }

    static func myId(_ sx: String) -> String {
        var r = root(sx)
        if let id = r["me_id"] as? String, !id.isEmpty { return id }
        let id = String(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(16))
        r["me_id"] = id; write(sx, r)
        return id
    }

    static func myShare(_ sx: String, defaultName: String) -> MyShare {
        guard let o = root(sx).obj("share") else { return MyShare(name: defaultName) }
        return MyShare(name: o.str("name").nonEmpty ?? defaultName, includeRooms: o["rooms"] == nil ? true : o.bool("rooms"),
                       includeTeachers: o.bool("teachers"), audience: Audience(rawValue: o.str("aud")) ?? .PERSON,
                       weeks: o["weeks"] == nil ? 2 : o.int("weeks"), paused: o.bool("paused"))
    }

    static func saveShare(_ sx: String, _ s: MyShare) {
        var r = root(sx)
        r["share"] = ["name": s.name, "rooms": s.includeRooms, "teachers": s.includeTeachers, "aud": s.audience.rawValue, "weeks": s.weeks, "paused": s.paused]
        write(sx, r)
    }

    static func list(_ sx: String) -> [Friend] {
        root(sx).objs("friends").compactMap(parseFriend).sorted { ($0.isRequest ? 0 : 1, $0.name.lowercased()) < ($1.isRequest ? 0 : 1, $1.name.lowercased()) }
    }

    private static func saveList(_ sx: String, _ l: [Friend]) {
        var r = root(sx)
        r["friends"] = l.map { f -> JSON in
            ["id": f.id, "name": f.name, "class": f.className, "school": f.school, "color": f.color, "exp": dayKey(f.expires),
             "rcv": Int64(f.received.timeIntervalSince1970 * 1000), "req": f.isRequest, "back": f.sharedBack, "hidden": f.hidden,
             "l": encodeLessons(f.lessons)]
        }
        write(sx, r)
    }

    private static func parseFriend(_ o: JSON) -> Friend? {
        guard let exp = parseDay(o.str("exp")), !o.str("id").isEmpty else { return nil }
        return Friend(id: o.str("id"), name: o.str("name"), className: o.str("class"), school: o.str("school"), color: o.int("color"),
                      expires: exp, received: Date(timeIntervalSince1970: (o.dbl("rcv") ?? 0) / 1000),
                      lessons: decodeLessons(o["l"] as? [Any] ?? []), isRequest: o.bool("req"), sharedBack: o.bool("back"), hidden: o.bool("hidden"))
    }

    static func update(_ sx: String, _ id: String, _ t: (inout Friend) -> Void) {
        saveList(sx, list(sx).map { var f = $0; if f.id == id { t(&f) }; return f })
    }

    static func remove(_ sx: String, _ id: String) {
        saveList(sx, list(sx).filter { $0.id != id })
        var r = root(sx)
        r["removed"] = (r["removed"] as? [String] ?? []) + [id]
        write(sx, r)
    }

    static func active(_ sx: String) -> [Friend] { list(sx).filter { !$0.isRequest && !$0.expired && !$0.hidden } }
    static func accept(_ sx: String, _ id: String) { update(sx, id) { $0.isRequest = false } }

    // MARK: Building my card

    static func level(_ className: String) -> String {
        let u = className.uppercased().trimmingCharacters(in: .whitespaces)
        let l = u.replacingOccurrences(of: "[\\s-]*(\\d+|[A-Z])$", with: "", options: .regularExpression)
        return l.isEmpty ? u : l
    }

    private static func sha(_ s: String) -> String {
        let d = SHA256.hash(data: Data(s.lowercased().trimmingCharacters(in: .whitespacesAndNewlines).utf8))
        return String(d.map { String(format: "%02x", $0) }.joined().prefix(16))
    }

    private static func scopeHash(_ a: Audience, _ st: Student) -> String {
        switch a {
        case .PERSON: return ""
        case .CLASS: return sha(st.school + "|" + st.className)
        case .LEVEL: return sha(st.school + "|" + level(st.className))
        case .SCHOOL: return sha(st.school)
        }
    }

    static func myLessons(_ repo: Repository, _ st: Student, weeks: Int) -> [Lesson] {
        let monday = Date().monday, today = Date().startOfDay
        var seen = Set<String>()
        return (0...weeks).flatMap { w in repo.cachedTimetable(st, monday: monday.adding(days: 7 * w)) ?? [] }
            .filter { !$0.cancelled && $0.start >= today }
            .filter { seen.insert("\($0.start.timeIntervalSince1970)\($0.subjectCode)").inserted }
    }

    static func buildCode(_ repo: Repository, _ st: Student, _ share: MyShare, request: Bool) -> String {
        let lessons = myLessons(repo, st, weeks: share.weeks).map {
            FriendLesson(start: $0.start, end: $0.end, subject: $0.subject, code: $0.subjectCode,
                         room: share.includeRooms ? $0.room : "", teacher: share.includeTeachers ? $0.teacher : "")
        }
        let expires = Date().startOfDay.adding(days: share.weeks * 7 + 1)
        let o: JSON = ["v": 1, "id": myId(repo.suffix), "n": String(share.name.prefix(30)), "c": st.className,
                       "s": share.audience == .PERSON ? "" : st.school, "a": share.audience.rawValue, "h": scopeHash(share.audience, st),
                       "x": dayKey(expires), "r": request, "l": encodeLessons(lessons)]
        return prefix + compress(String(data: jsonData(o), encoding: .utf8)!)
    }

    static func linkFor(_ code: String) -> String { link + code.replacingOccurrences(of: prefix, with: "") }

    // MARK: Reading a card

    enum ImportResult { case added(Friend, wasKnown: Bool), refused(String) }

    static func extractCode(_ text: String) -> String? {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if let r = t.range(of: "ARD1:[A-Za-z0-9_\\-]+", options: .regularExpression) { return String(t[r]) }
        if let r = t.range(of: "ardoise://ami/[A-Za-z0-9_\\-]+", options: .regularExpression) {
            return prefix + t[r].replacingOccurrences(of: "ardoise://ami/", with: "")
        }
        return nil
    }

    static func decode(_ code: String) -> Card? {
        guard let text = decompress(code.replacingOccurrences(of: prefix, with: "")), let o = parseJSON(Data(text.utf8)),
              !o.str("id").isEmpty, let x = parseDay(o.str("x")) else { return nil }
        return Card(id: o.str("id"), name: o.str("n"), className: o.str("c"), school: o.str("s"), audience: Audience(rawValue: o.str("a")) ?? .PERSON,
                    scopeHash: o.str("h"), expires: x, request: o.bool("r"), lessons: decodeLessons(o["l"] as? [Any] ?? []))
    }

    static func importCode(_ sx: String, _ code: String, me: Student?) -> ImportResult {
        guard let card = decode(code) else { return .refused("Ce code n'est pas valide ou est incomplet.") }
        if card.id == myId(sx) { return .refused("C'est ton propre code 🙂") }
        if card.expires < Date().startOfDay { return .refused("Ce partage a expiré. Demande un nouveau code à \(card.name).") }
        if card.audience != .PERSON {
            guard let st = me else { return .refused("Connecte-toi pour ajouter ce partage.") }
            if scopeHash(card.audience, st) != card.scopeHash {
                let w = card.audience == .CLASS ? "sa classe." : card.audience == .LEVEL ? "son niveau." : "son établissement."
                return .refused("\(card.name) a réservé son emploi du temps à \(w)")
            }
        }
        let l = list(sx)
        let old = l.first { $0.id == card.id }
        if old == nil {
            var r = root(sx)
            r["removed"] = (r["removed"] as? [String] ?? []).filter { $0 != card.id }
            write(sx, r)
        }
        var f = Friend(id: card.id, name: card.name.nonEmpty ?? "Ami", className: card.className, school: card.school,
                       color: old?.color ?? (l.count % colors.count), expires: card.expires, received: Date(), lessons: card.lessons,
                       isRequest: old?.isRequest ?? card.request, sharedBack: old?.sharedBack ?? false, hidden: old?.hidden ?? false)
        if old != nil && !card.request { f.isRequest = false }
        saveList(sx, l.filter { $0.id != card.id } + [f])
        return .added(f, wasKnown: old != nil)
    }

    // MARK: Comparison

    private static func norm(_ s: String) -> String {
        s.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: .current).lowercased()
            .replacingOccurrences(of: "[^a-z0-9]", with: "", options: .regularExpression)
    }

    private static func same(_ a: Lesson, _ b: FriendLesson) -> Bool {
        (!a.subjectCode.isEmpty && a.subjectCode.caseInsensitiveCompare(b.code) == .orderedSame) || norm(a.subject) == norm(b.subject)
    }

    private static func overlap(_ s1: Date, _ e1: Date, _ s2: Date, _ e2: Date) -> Double { min(e1, e2).timeIntervalSince(max(s1, s2)) / 60 }

    private static func matches(_ l: Lesson, _ o: FriendLesson) -> Bool {
        overlap(l.start, l.end, o.start, o.end) >= l.end.timeIntervalSince(l.start) / 120 && same(l, o)
            && (l.room.isEmpty || o.room.isEmpty || norm(l.room) == norm(o.room))
    }

    static func commonWith(_ lesson: Lesson, _ friends: [Friend]) -> [Friend] {
        friends.filter { f in f.lessons.contains { matches(lesson, $0) } }
    }

    enum SlotKind { case study, lunch, free
        var label: String { self == .study ? "Permanence en commun" : self == .lunch ? "Pause déjeuner ensemble" : "Libres en même temps" }
        var symbol: String { self == .study ? "books.vertical" : self == .lunch ? "fork.knife" : "sun.max" }
    }
    struct Slot: Hashable { var start: Date; var end: Date; var kind: SlotKind; var minutes: Int { Int(end.timeIntervalSince(start) / 60) } }
    struct DayComparison { var day: Date; var common: [(Lesson, FriendLesson)]; var slots: [Slot]; var mine: [Lesson]; var theirs: [FriendLesson] }

    private static func free(_ busy: [(Date, Date)], _ from: Date, _ to: Date) -> [(Date, Date)] {
        var out: [(Date, Date)] = [], cursor = from
        for (s, e) in busy.sorted(by: { $0.0 < $1.0 }) {
            if s > cursor { out.append((cursor, min(s, to))) }
            if e > cursor { cursor = e }
        }
        if cursor < to { out.append((cursor, to)) }
        return out.filter { $0.1.timeIntervalSince($0.0) >= 25 * 60 }
    }

    static func compare(_ mine: [Lesson], _ friend: Friend, day: Date) -> DayComparison {
        let m = mine.filter { calendar.isDate($0.start, inSameDayAs: day) && !$0.cancelled }.sorted { $0.start < $1.start }
        let t = friend.lessons.filter { calendar.isDate($0.start, inSameDayAs: day) }.sorted { $0.start < $1.start }
        let common = m.compactMap { l in t.first { matches(l, $0) }.map { (l, $0) } }
        var slots: [Slot] = []
        if let mf = m.first, let tf = t.first {
            let from = max(mf.start, tf.start)
            let mEnd = m.map(\.end).max()!, tEnd = t.map(\.end).max()!
            let to = min(mEnd, tEnd)
            if from < to {
                let busy = m.map { ($0.start, $0.end) } + t.map { ($0.start, $0.end) }
                for (s, e) in free(busy, from, to) {
                    let sh = calendar.component(.hour, from: s) * 60 + calendar.component(.minute, from: s)
                    let eh = calendar.component(.hour, from: e) * 60 + calendar.component(.minute, from: e)
                    slots.append(Slot(start: s, end: e, kind: sh < 14 * 60 && eh > 11 * 60 + 30 ? .lunch : .study))
                }
            }
            let endBoth = max(mEnd, tEnd)
            let dayEnd = calendar.date(bySettingHour: 18, minute: 0, second: 0, of: day)!
            if endBoth < dayEnd && dayEnd.timeIntervalSince(endBoth) >= 3600 { slots.append(Slot(start: endBoth, end: dayEnd, kind: .free)) }
        }
        return DayComparison(day: day, common: common, slots: slots, mine: m, theirs: t)
    }

    // MARK: Encoding (identical to Android)

    private static let dF: DateFormatter = { let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyMMdd"; return f }()
    private static let tF: DateFormatter = { let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "HHmm"; return f }()
    private static let dtF: DateFormatter = { let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyMMddHHmm"; return f }()

    private static func encodeLessons(_ list: [FriendLesson]) -> [Any] {
        var subjects: [String] = []
        for l in list { let k = l.code + "\u{1}" + l.subject; if !subjects.contains(k) { subjects.append(k) } }
        var arr: [Any] = [subjects]
        for l in list {
            var s = [dF.string(from: l.start), tF.string(from: l.start), tF.string(from: l.end),
                     String(subjects.firstIndex(of: l.code + "\u{1}" + l.subject)!), l.room, l.teacher].joined(separator: "|")
            while s.hasSuffix("|") { s.removeLast() }
            arr.append(s)
        }
        return arr
    }

    private static func decodeLessons(_ arr: [Any]) -> [FriendLesson] {
        guard let dict = (arr.first as? [Any])?.compactMap({ $0 as? String }).map({ $0.components(separatedBy: "\u{1}") }) else { return [] }
        return arr.dropFirst().compactMap { item in
            guard let s = item as? String else { return nil }
            let p = s.components(separatedBy: "|")
            guard p.count >= 4, let i = Int(p[3]), i < dict.count,
                  let st = dtF.date(from: p[0] + p[1]), let en = dtF.date(from: p[0] + p[2]) else { return nil }
            let sub = dict[i]
            return FriendLesson(start: st, end: en, subject: sub.count > 1 ? sub[1] : "", code: sub[0],
                                room: p.count > 4 ? p[4] : "", teacher: p.count > 5 ? p[5] : "")
        }
    }

    static func compress(_ s: String) -> String {
        let data = (try? (Data(s.utf8) as NSData).compressed(using: .zlib) as Data) ?? Data()  // raw DEFLATE (RFC 1951)
        return data.base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }

    static func decompress(_ s: String) -> String? {
        var b = s.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        while b.count % 4 != 0 { b += "=" }
        guard let d = Data(base64Encoded: b), let out = try? (d as NSData).decompressed(using: .zlib) as Data, out.count < 2_000_000 else { return nil }
        return String(data: out, encoding: .utf8)
    }
}
