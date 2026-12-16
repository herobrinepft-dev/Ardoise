import Foundation

typealias JSON = [String: Any]

// MARK: - JSON helpers

extension Dictionary where Key == String, Value == Any {
    func str(_ k: String) -> String {
        switch self[k] {
        case let s as String: return s
        case let n as NSNumber: return n.stringValue
        default: return ""
        }
    }

    func dbl(_ k: String) -> Double? {
        switch self[k] {
        case let n as NSNumber: return n.doubleValue
        case let s as String: return s.edDouble
        default: return nil
        }
    }

    func int(_ k: String) -> Int {
        switch self[k] {
        case let n as NSNumber: return n.intValue
        case let s as String: return Int(s) ?? 0
        default: return 0
        }
    }

    func bool(_ k: String) -> Bool {
        switch self[k] {
        case let b as Bool: return b
        case let n as NSNumber: return n.intValue != 0
        case let s as String: return s.lowercased() == "true" || s == "1"
        default: return false
        }
    }

    func obj(_ k: String) -> JSON? { self[k] as? JSON }
    func objs(_ k: String) -> [JSON] { (self[k] as? [Any])?.compactMap { $0 as? JSON } ?? [] }
    func strs(_ k: String) -> [String] { (self[k] as? [Any])?.compactMap { $0 as? String } ?? [] }
}

extension String {
    var edDouble: Double? {
        Double(trimmingCharacters(in: .whitespaces).replacingOccurrences(of: ",", with: ".").replacingOccurrences(of: " ", with: ""))
    }
    var nonEmpty: String? { isEmpty ? nil : self }
}

func parseJSON(_ data: Data) -> JSON? { (try? JSONSerialization.jsonObject(with: data)) as? JSON }
func jsonData(_ o: Any) -> Data { (try? JSONSerialization.data(withJSONObject: o)) ?? Data("{}".utf8) }

let calendar: Calendar = {
    var c = Calendar(identifier: .gregorian); c.locale = Locale(identifier: "fr_FR"); c.firstWeekday = 2; return c
}()

private let dayParser: DateFormatter = {
    let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd"; return f
}()
private let dateTimeParser: DateFormatter = {
    let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd HH:mm"; return f
}()

func parseDay(_ s: String) -> Date? { s.count >= 10 ? dayParser.date(from: String(s.prefix(10))) : nil }
func parseDateTime(_ s: String) -> Date? {
    guard s.count >= 16 else { return nil }
    return dateTimeParser.date(from: String(s.prefix(16)).replacingOccurrences(of: "T", with: " "))
}
func dayKey(_ d: Date) -> String { dayParser.string(from: d) }

func decodeB64(_ s: String) -> String {
    guard !s.isEmpty, let d = Data(base64Encoded: s, options: .ignoreUnknownCharacters), let t = String(data: d, encoding: .utf8) else { return s }
    return t
}

/// Teacher comments: base64 in recent API versions, plain text / HTML in older ones.
func edText(_ raw: String) -> String {
    let t = raw.trimmingCharacters(in: .whitespacesAndNewlines)
    guard !t.isEmpty else { return "" }
    var decoded = t
    if t.count >= 8, !t.contains(" "), t.count % 4 == 0, t.range(of: "^[A-Za-z0-9+/=]+$", options: .regularExpression) != nil,
       let d = Data(base64Encoded: t), let s = String(data: d, encoding: .utf8), !s.contains("\u{FFFD}") {
        decoded = s
    }
    return stripHTML(decoded)
}

func stripHTML(_ html: String) -> String {
    var s = html.replacingOccurrences(of: "<br\\s*/?>", with: "\n", options: [.regularExpression, .caseInsensitive])
    s = s.replacingOccurrences(of: "</p>", with: "\n", options: .caseInsensitive)
    s = s.replacingOccurrences(of: "<li>", with: "• ", options: .caseInsensitive)
    s = s.replacingOccurrences(of: "<[^>]+>", with: "", options: .regularExpression)
    for (a, b) in ["&nbsp;": " ", "&amp;": "&", "&#039;": "'", "&quot;": "\"", "&lt;": "<", "&gt;": ">", "&rsquo;": "’", "&eacute;": "é", "&egrave;": "è", "&agrave;": "à"] {
        s = s.replacingOccurrences(of: a, with: b)
    }
    return s.replacingOccurrences(of: "\n{3,}", with: "\n\n", options: .regularExpression).trimmingCharacters(in: .whitespacesAndNewlines)
}

// MARK: - Account

struct Student: Identifiable, Hashable {
    let id: Int
    let firstName: String
    let lastName: String
    let className: String
    let photo: String
    let school: String
    var fullName: String { "\(firstName) \(lastName)".trimmingCharacters(in: .whitespaces) }
    var initials: String { (String(firstName.prefix(1)) + String(lastName.prefix(1))).uppercased() }
}

struct Account {
    let id: Int
    let type: String
    let firstName: String
    let lastName: String
    let school: String
    let schoolYear: String
    let students: [Student]
    var isParent: Bool { type != "E" }
    var fullName: String { "\(firstName) \(lastName)".trimmingCharacters(in: .whitespaces) }

    static func parse(_ data: JSON) throws -> Account {
        let accounts = data.objs("accounts")
        guard let acc = accounts.first(where: { $0.bool("main") }) ?? accounts.first else {
            throw EDError(code: -1, message: "Aucun compte n'a été trouvé.")
        }
        let profile = acc.obj("profile") ?? [:]
        let school = acc.str("nomEtablissement")
        let type = acc.str("typeCompte")
        let students: [Student]
        if type == "E" {
            students = [Student(id: acc.int("id"), firstName: acc.str("prenom"), lastName: acc.str("nom"),
                                className: profile.obj("classe")?.str("libelle") ?? "", photo: profile.str("photo"), school: school)]
        } else {
            students = profile.objs("eleves").map {
                Student(id: $0.int("id"), firstName: $0.str("prenom"), lastName: $0.str("nom"),
                        className: $0.obj("classe")?.str("libelle") ?? "", photo: $0.str("photo"),
                        school: $0.str("nomEtablissement").nonEmpty ?? school)
            }
        }
        return Account(id: acc.int("id"), type: type, firstName: acc.str("prenom"), lastName: acc.str("nom"), school: school,
                       schoolYear: acc.str("anneeScolaireCourante").nonEmpty ?? defaultSchoolYear(), students: students)
    }

    static func defaultSchoolYear(_ today: Date = Date()) -> String {
        let y = calendar.component(.year, from: today), m = calendar.component(.month, from: today)
        let start = m >= 8 ? y : y - 1
        return "\(start)-\(start + 1)"
    }
}

// MARK: - Grades

struct Grade: Identifiable, Hashable {
    let id: String
    let title: String
    let subjectCode: String
    let subjectName: String
    let periodCode: String
    let type: String
    let date: Date?
    let value: Double?
    let display: String
    let outOf: Double
    let coef: Double
    let classAvg: Double?
    let classMin: Double?
    let classMax: Double?
    let significant: Bool
    let comment: String
    var simulated = false

    var on20: Double? { value.flatMap { outOf > 0 ? $0 / outOf * 20 : nil } }
    var classOn20: Double? { classAvg.flatMap { outOf > 0 ? $0 / outOf * 20 : nil } }
    var counts: Bool { significant && on20 != nil && coef > 0 }
}

struct SubjectInfo: Hashable {
    let code: String
    let name: String
    let coef: Double
    let officialAvg: Double?
    let classAvg: Double?
    let min: Double?
    let max: Double?
    let teachers: [String]
    let appreciation: String
}

struct Period: Identifiable, Hashable {
    var id: String { code }
    let code: String
    let name: String
    let annual: Bool
    let start: Date?
    let end: Date?
    let closed: Bool
    let subjects: [SubjectInfo]
    let officialGeneral: Double?
    let classGeneral: Double?
    let generalAppreciation: String
}

struct GradesData {
    let periods: [Period]
    let grades: [Grade]

    static func parse(_ root: JSON) -> GradesData {
        let data = root.obj("data") ?? [:]
        let periods = data.objs("periodes").map { p -> Period in
            let ens = p.obj("ensembleMatieres") ?? [:]
            let subjects = ens.objs("disciplines").filter { !$0.bool("groupeMatiere") && !$0.bool("sousMatiere") }.map { d in
                SubjectInfo(code: d.str("codeMatiere"), name: d.str("discipline"), coef: d.dbl("coef") ?? 1,
                            officialAvg: d.dbl("moyenne"), classAvg: d.dbl("moyenneClasse"), min: d.dbl("moyenneMin"), max: d.dbl("moyenneMax"),
                            teachers: d.objs("professeurs").map { $0.str("nom") }.filter { !$0.isEmpty },
                            appreciation: d.objs("appreciations").map { edText($0.str("texte")) }.filter { !$0.isEmpty }.joined(separator: " "))
            }
            let gen = ["appreciationPP", "appreciationCE", "appreciationGenerale"].compactMap { k in ens.obj(k).map { edText($0.str("texte")) }?.nonEmpty }
            return Period(code: p.str("codePeriode").nonEmpty ?? p.str("idPeriode"), name: p.str("periode"), annual: p.bool("annuel"),
                          start: parseDay(p.str("dateDebut")), end: parseDay(p.str("dateFin")), closed: p.bool("cloture"),
                          subjects: subjects, officialGeneral: ens.dbl("moyenneGenerale"), classGeneral: ens.dbl("moyenneClasse"),
                          generalAppreciation: gen.joined(separator: "\n"))
        }
        let grades = data.objs("notes").map { n -> Grade in
            let raw = n.str("valeur").trimmingCharacters(in: .whitespaces)
            return Grade(id: n.str("id"), title: n.str("devoir").nonEmpty ?? "Évaluation", subjectCode: n.str("codeMatiere"),
                         subjectName: n.str("libelleMatiere"), periodCode: n.str("codePeriode"), type: n.str("typeDevoir"),
                         date: parseDay(n.str("date")), value: n.bool("enLettre") ? nil : raw.edDouble, display: raw.nonEmpty ?? "—",
                         outOf: n.dbl("noteSur") ?? 20, coef: n.dbl("coef") ?? 1, classAvg: n.dbl("moyenneClasse"),
                         classMin: n.dbl("minClasse"), classMax: n.dbl("maxClasse"), significant: !n.bool("nonSignificatif"),
                         comment: n.str("commentaire"))
        }
        return GradesData(periods: periods, grades: grades)
    }
}

struct SubjectView: Identifiable, Hashable {
    var id: String { code }
    let code: String
    let name: String
    let coef: Double
    let teachers: [String]
    let grades: [Grade]
    let average: Double?
    let officialAvg: Double?
    let classAvg: Double?
    let min: Double?
    let max: Double?
    let appreciation: String
    var shownAvg: Double? { grades.contains { $0.simulated } ? average : (officialAvg ?? average) }
}

enum Averages {
    static func currentPeriod(_ data: GradesData, today: Date = Date()) -> Period? {
        let normal = data.periods.filter { !$0.annual }
        func hasGrades(_ p: Period) -> Bool { data.grades.contains { $0.periodCode == p.code } || p.officialGeneral != nil }
        let now = normal.first { p in
            guard let s = p.start, let e = p.end else { return false }
            return today >= s && today <= e.addingTimeInterval(86_399)
        }
        if let now, hasGrades(now) { return now }
        return normal.last(where: hasGrades) ?? now ?? data.periods.first
    }

    static func subject(_ grades: [Grade]) -> Double? {
        let g = grades.filter(\.counts)
        let total = g.reduce(0) { $0 + $1.coef }
        guard !g.isEmpty, total > 0 else { return nil }
        return g.reduce(0) { $0 + $1.on20! * $1.coef } / total
    }

    static func classSubject(_ grades: [Grade]) -> Double? {
        let g = grades.filter { $0.significant && $0.classOn20 != nil && $0.coef > 0 }
        let total = g.reduce(0) { $0 + $1.coef }
        guard !g.isEmpty, total > 0 else { return nil }
        return g.reduce(0) { $0 + $1.classOn20! * $1.coef } / total
    }

    static func general(_ subjects: [(Double?, Double)]) -> Double? {
        let valid = subjects.compactMap { s in s.0.map { ($0, s.1) } }
        guard !valid.isEmpty else { return nil }
        let allZero = valid.allSatisfy { $0.1 <= 0 }
        let weights = valid.map { allZero ? 1 : max($0.1, 0) }
        let total = weights.reduce(0, +)
        guard total > 0 else { return nil }
        return zip(valid, weights).reduce(0) { $0 + $1.0.0 * $1.1 } / total
    }

    static func buildSubjects(_ period: Period, _ all: [Grade]) -> [SubjectView] {
        let grades = period.annual ? all : all.filter { $0.periodCode == period.code }
        let byCode = Dictionary(grouping: grades, by: \.subjectCode)
        let known = period.subjects.map { s -> SubjectView in
            let g = (byCode[s.code] ?? []).sorted { ($0.date ?? .distantPast) > ($1.date ?? .distantPast) }
            return SubjectView(code: s.code, name: s.name, coef: s.coef, teachers: s.teachers, grades: g, average: subject(g),
                               officialAvg: s.officialAvg, classAvg: s.classAvg ?? classSubject(g), min: s.min, max: s.max, appreciation: s.appreciation)
        }
        let knownCodes = Set(known.map(\.code))
        let extra = byCode.filter { !knownCodes.contains($0.key) }.map { code, g in
            SubjectView(code: code, name: g.first?.subjectName.nonEmpty ?? code, coef: 1, teachers: [],
                        grades: g.sorted { ($0.date ?? .distantPast) > ($1.date ?? .distantPast) }, average: subject(g),
                        officialAvg: nil, classAvg: classSubject(g), min: nil, max: nil, appreciation: "")
        }.sorted { $0.name < $1.name }
        return known + extra
    }

    static func generalOf(_ subjects: [SubjectView]) -> Double? { general(subjects.map { ($0.shownAvg, $0.coef) }) }

    static func evolution(_ period: Period, _ all: [Grade]) -> [(Date, Double)] {
        let grades = (period.annual ? all : all.filter { $0.periodCode == period.code }).filter { $0.counts && $0.date != nil }
        let dates = Array(Set(grades.compactMap(\.date))).sorted()
        let coefs = Dictionary(period.subjects.map { ($0.code, $0.coef) }, uniquingKeysWith: { a, _ in a })
        return dates.compactMap { d in
            let upTo = Dictionary(grouping: grades.filter { $0.date! <= d }, by: \.subjectCode)
            return general(upTo.map { (subject($0.value), coefs[$0.key] ?? 1) }).map { (d, $0) }
        }
    }

    static func current(_ data: GradesData?) -> (period: Period, general: Double?, classGeneral: Double?)? {
        guard let data, let p = currentPeriod(data) else { return nil }
        let subs = buildSubjects(p, data.grades)
        return (p, p.officialGeneral ?? generalOf(subs), p.classGeneral ?? general(subs.map { ($0.classAvg, $0.coef) }))
    }
}

// MARK: - Timetable

struct Lesson: Identifiable, Hashable {
    let id: String
    let subject: String
    let subjectCode: String
    let teacher: String
    let room: String
    let group: String
    let start: Date
    let end: Date
    let color: String
    let cancelled: Bool
    let modified: Bool
    let hasHomework: Bool

    static func parseList(_ root: JSON) -> [Lesson] {
        ((root["data"] as? [Any]) ?? []).compactMap { $0 as? JSON }.compactMap { c in
            guard let start = parseDateTime(c.str("start_date")) else { return nil }
            return Lesson(id: c.str("id"), subject: c.str("matiere").nonEmpty ?? c.str("text").nonEmpty ?? "Cours",
                          subjectCode: c.str("codeMatiere"), teacher: c.str("prof"), room: c.str("salle"),
                          group: c.str("groupe").nonEmpty ?? c.str("classe"), start: start,
                          end: parseDateTime(c.str("end_date")) ?? start.addingTimeInterval(3600), color: c.str("color"),
                          cancelled: c.bool("isAnnule"), modified: c.bool("isModifie"), hasHomework: c.bool("devoirAFaire"))
        }.sorted { $0.start < $1.start }
    }
}

// MARK: - Homework

struct Homework: Identifiable, Hashable {
    let id: Int
    let due: Date
    let subject: String
    let subjectCode: String
    let givenOn: Date?
    var done: Bool
    let isTest: Bool
    let online: Bool
    var teacher = ""
    var html = ""
    var sessionHtml = ""
    var attachments: [String] = []

    static func parseList(_ root: JSON) -> [Homework] {
        guard let data = root.obj("data") else { return [] }
        var out: [Homework] = []
        for (key, value) in data {
            guard let date = parseDay(key), let arr = value as? [Any] else { continue }
            for case let h as JSON in arr {
                if h["aFaire"] != nil && !h.bool("aFaire") { continue }
                out.append(Homework(id: h.int("idDevoir"), due: date, subject: h.str("matiere"), subjectCode: h.str("codeMatiere"),
                                    givenOn: parseDay(h.str("donneLe")), done: h.bool("effectue"), isTest: h.bool("interrogation"),
                                    online: h.bool("rendreEnLigne")))
            }
        }
        return out.sorted { ($0.due, $0.subject) < ($1.due, $1.subject) }
    }

    static func parseDetails(_ root: JSON) -> [Int: (html: String, session: String, docs: [String], teacher: String)] {
        guard let data = root.obj("data") else { return [:] }
        var out: [Int: (String, String, [String], String)] = [:]
        for m in data.objs("matieres") {
            guard let af = m.obj("aFaire") else { continue }
            let id = af["idDevoir"] != nil ? af.int("idDevoir") : m.int("id")
            let html = decodeB64(af.str("contenu"))
            let seance = decodeB64(af.obj("contenuDeSeance")?.str("contenu") ?? "").nonEmpty ?? decodeB64(m.obj("contenuDeSeance")?.str("contenu") ?? "")
            let docs = af.objs("documents").map { $0.str("libelle") }
            var teacher = m.str("nomProf").trimmingCharacters(in: .whitespaces)
            if teacher.hasPrefix("par ") { teacher = String(teacher.dropFirst(4)) }
            out[id] = (html, seance, docs, teacher)
        }
        return out
    }
}

// MARK: - Vie scolaire

struct AttendanceEvent: Identifiable, Hashable {
    let id: String
    let kind: String
    let date: Date?
    let display: String
    let label: String
    let reason: String
    let justified: Bool
}

struct Sanction: Identifiable, Hashable {
    let id: String
    let kind: String
    let date: Date?
    let display: String
    let label: String
    let reason: String
    let by: String
    var positive: Bool { kind.lowercased().contains("ncourag") }
}

struct SchoolLife {
    let events: [AttendanceEvent]
    let sanctions: [Sanction]
    var absences: [AttendanceEvent] { events.filter { $0.kind.lowercased() == "absence" } }
    var delays: [AttendanceEvent] { events.filter { $0.kind.lowercased() == "retard" } }

    static func parse(_ root: JSON) -> SchoolLife {
        let data = root.obj("data") ?? [:]
        let events = data.objs("absencesRetards").map {
            AttendanceEvent(id: $0.str("id"), kind: $0.str("typeElement"), date: parseDay($0.str("date")), display: $0.str("displayDate"),
                            label: $0.str("libelle"), reason: $0.str("motif"), justified: $0.bool("justifie"))
        }.sorted { ($0.date ?? .distantPast) > ($1.date ?? .distantPast) }
        let sanctions = data.objs("sanctionsEncouragements").map {
            Sanction(id: $0.str("id"), kind: $0.str("typeElement"), date: parseDay($0.str("date")), display: $0.str("displayDate"),
                     label: $0.str("libelle"), reason: $0.str("motif"), by: $0.str("par"))
        }.sorted { ($0.date ?? .distantPast) > ($1.date ?? .distantPast) }
        return SchoolLife(events: events, sanctions: sanctions)
    }
}

// MARK: - Messages

struct MessageItem: Identifiable, Hashable {
    let id: Int
    let subject: String
    let date: Date?
    let from: String
    var read: Bool
    let files: Int

    static func parseList(_ root: JSON) -> [MessageItem] {
        guard let msgs = root.obj("data")?.obj("messages") else { return [] }
        return msgs.objs("received").map { m in
            let f = m.obj("from") ?? [:]
            let name = f.str("name").nonEmpty ?? [f.str("civilite"), f.str("prenom"), f.str("nom")].filter { !$0.isEmpty }.joined(separator: " ")
            return MessageItem(id: m.int("id"), subject: m.str("subject").nonEmpty ?? "(Sans objet)", date: parseDateTime(m.str("date")),
                               from: name.nonEmpty ?? "Expéditeur inconnu", read: m.bool("read"), files: m.objs("files").count)
        }.sorted { ($0.date ?? .distantPast) > ($1.date ?? .distantPast) }
    }
}

struct MessageContent { let html: String; let files: [String] }

// MARK: - Home feed

struct Postit: Identifiable, Hashable { let id: String; let html: String; let author: String; let date: Date? }
struct TimelineItem: Identifiable, Hashable {
    var id: String { "\(date?.timeIntervalSince1970 ?? 0)\(title)\(subtitle)" }
    let date: Date?; let type: String; let title: String; let subtitle: String; let content: String
}
struct HomeFeed { var postits: [Postit]; var timeline: [TimelineItem] }

func parsePostits(_ root: JSON) -> [Postit] {
    (root.obj("data") ?? [:]).objs("postits").map {
        let a = $0.obj("auteur") ?? [:]
        return Postit(id: $0.str("id"), html: decodeB64($0.str("contenu")),
                      author: "\(a.str("prenom")) \(a.str("nom"))".trimmingCharacters(in: .whitespaces),
                      date: parseDay($0.str("dateCreation").nonEmpty ?? $0.str("dateDebut")))
    }
}

func parseTimeline(_ root: JSON) -> [TimelineItem] {
    ((root["data"] as? [Any]) ?? []).compactMap { $0 as? JSON }.map {
        TimelineItem(date: parseDay($0.str("date")), type: $0.str("typeElement"), title: $0.str("titre"), subtitle: $0.str("soustitre"), content: $0.str("contenu"))
    }
}
