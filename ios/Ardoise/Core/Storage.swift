import Foundation
import Security
import UIKit

// MARK: - Keychain (credentials, 2FA answers)

struct Keychain {
    let service: String
    init(suffix: String) { service = "fr.ardoise.app.secure" + suffix }

    func set(_ name: String, _ value: String?) {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: name]
        SecItemDelete(q as CFDictionary)
        guard let value else { return }
        var add = q
        add[kSecValueData as String] = Data(value.utf8)
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(add as CFDictionary, nil)
    }

    func get(_ name: String) -> String? {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
                                kSecAttrAccount as String: name, kSecReturnData as String: true, kSecMatchLimit as String: kSecMatchLimitOne]
        var out: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let d = out as? Data else { return nil }
        return String(data: d, encoding: .utf8)
    }

    func clear() {
        SecItemDelete([kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service] as CFDictionary)
    }
}

// MARK: - Files

enum Files {
    static var root: URL { FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0] }
    static func dir(_ name: String) -> URL {
        let u = root.appendingPathComponent(name, isDirectory: true)
        try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true)
        return u
    }
}

/// Raw JSON responses kept on disk so the app keeps working offline.
struct DiskCache {
    let dir: URL
    init(suffix: String) { dir = Files.dir("ed_cache" + suffix) }

    private func file(_ key: String) -> URL {
        dir.appendingPathComponent(key.replacingOccurrences(of: "[^A-Za-z0-9_.-]", with: "_", options: .regularExpression) + ".json")
    }

    func put(_ key: String, _ data: Data) { try? data.write(to: file(key), options: .atomic) }

    func get(_ key: String) -> (Data, Date)? {
        let f = file(key)
        guard let d = try? Data(contentsOf: f) else { return nil }
        let date = (try? FileManager.default.attributesOfItem(atPath: f.path)[.modificationDate] as? Date) ?? Date()
        return (d, date)
    }

    func clear() { try? FileManager.default.removeItem(at: dir); try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true) }
}

// MARK: - Settings

enum ThemeMode: String, Codable, CaseIterable { case system, light, dark
    var label: String { ["system": "Système", "light": "Clair", "dark": "Sombre"][rawValue]! }
}

let defaultAIURL = "http://38.247.187.124:18080"

struct AppSettings: Codable, Equatable {
    var themeMode: ThemeMode = .system
    var accent: Int = 0
    var showClassAverage = true
    var compactGrades = false
    var liquidGlass = false
    var liveLesson = true
    var notifEnabled = true
    var notifGrades = true
    var notifHomework = true
    var notifMessages = true
    var notifSchoolLife = true
    var notifTimetable = true
    var aiURL = defaultAIURL
    var aiConsent = false
    var aiThinking = false
    var aiIncludeData = true
    var selectedStudent = 0

    init() {}
    init(from decoder: Decoder) throws {
        // Tolerant decoding: unknown / missing keys fall back to defaults.
        let c = try decoder.container(keyedBy: CodingKeys.self)
        func v<T: Decodable>(_ k: CodingKeys, _ d: T) -> T { (try? c.decodeIfPresent(T.self, forKey: k)) ?? d }
        themeMode = v(.themeMode, .system); accent = v(.accent, 0); showClassAverage = v(.showClassAverage, true)
        compactGrades = v(.compactGrades, false); liquidGlass = v(.liquidGlass, false); liveLesson = v(.liveLesson, true)
        notifEnabled = v(.notifEnabled, true); notifGrades = v(.notifGrades, true); notifHomework = v(.notifHomework, true)
        notifMessages = v(.notifMessages, true); notifSchoolLife = v(.notifSchoolLife, true); notifTimetable = v(.notifTimetable, true)
        aiURL = v(.aiURL, defaultAIURL); aiConsent = v(.aiConsent, false); aiThinking = v(.aiThinking, false)
        aiIncludeData = v(.aiIncludeData, true); selectedStudent = v(.selectedStudent, 0)
    }
}

struct SettingsStore {
    let key: String
    init(suffix: String) { key = "settings" + suffix }
    func load() -> AppSettings {
        guard let d = UserDefaults.standard.data(forKey: key), let s = try? JSONDecoder().decode(AppSettings.self, from: d) else { return AppSettings() }
        return s
    }
    func save(_ s: AppSettings) { UserDefaults.standard.set(try? JSONEncoder().encode(s), forKey: key) }
    func clear() { UserDefaults.standard.removeObject(forKey: key) }
}

// MARK: - Avatars

enum AvatarKind: String, Codable, CaseIterable { case schoolPhoto, customPhoto, icon, initials }

struct AvatarStyle: Codable, Equatable {
    var kind: AvatarKind = .schoolPhoto
    var icon = 0
    var color = 0
    static let icons = ["graduationcap.fill", "book.fill", "pencil", "star.fill", "bolt.fill", "heart.fill", "leaf.fill", "flame.fill",
                        "music.note", "gamecontroller.fill", "paintpalette.fill", "sportscourt.fill", "atom", "globe.europe.africa.fill", "pawprint.fill", "moon.stars.fill"]
}

struct AvatarStore {
    let suffix: String
    let dir: URL
    init(suffix: String) { self.suffix = suffix; dir = Files.dir("avatars" + suffix) }

    func photoURL(_ studentId: Int) -> URL { dir.appendingPathComponent("\(studentId).jpg") }
    func photo(_ studentId: Int) -> UIImage? { UIImage(contentsOfFile: photoURL(studentId).path) }
    func setPhoto(_ studentId: Int, _ data: Data?) {
        if let data { try? data.write(to: photoURL(studentId)) } else { try? FileManager.default.removeItem(at: photoURL(studentId)) }
    }

    func load(_ studentId: Int) -> AvatarStyle {
        guard let d = UserDefaults.standard.data(forKey: "avatar\(suffix)_\(studentId)"), let s = try? JSONDecoder().decode(AvatarStyle.self, from: d) else { return AvatarStyle() }
        return s
    }
    func save(_ studentId: Int, _ s: AvatarStyle) { UserDefaults.standard.set(try? JSONEncoder().encode(s), forKey: "avatar\(suffix)_\(studentId)") }
    func clear() { try? FileManager.default.removeItem(at: dir) }
}

// MARK: - Profiles

/// Several École Directe accounts on the same device. Each profile has its own credentials,
/// cache, settings, avatars, AI conversations, friends and Parcoursup data (suffix on every store).
enum Profiles {
    struct Profile: Codable, Identifiable, Hashable {
        var id: String
        var label = ""
        var name = ""
        var detail = ""
        var studentId = 0
        var title: String { label.nonEmpty ?? name.nonEmpty ?? "Nouveau compte" }
    }

    private static var d: UserDefaults { .standard }
    static var active: String {
        get { d.string(forKey: "profiles.active") ?? "default" }
        set { d.set(newValue, forKey: "profiles.active") }
    }
    static func suffix(_ id: String = active) -> String { id == "default" ? "" : "_\(id)" }

    static func list() -> [Profile] {
        var out = (d.data(forKey: "profiles.list").flatMap { try? JSONDecoder().decode([Profile].self, from: $0) }) ?? []
        if !out.contains(where: { $0.id == active }) { out.insert(Profile(id: active), at: 0) }
        return out
    }
    private static func save(_ l: [Profile]) { d.set(try? JSONEncoder().encode(l), forKey: "profiles.list") }

    static func update(_ id: String, _ f: (inout Profile) -> Void) {
        save(list().map { var p = $0; if p.id == id { f(&p) }; return p })
    }

    static func onLoggedIn(_ a: Account) {
        let st = a.students.first
        update(active) {
            $0.name = a.fullName
            $0.detail = a.isParent ? "Compte parent · \(a.students.count) enfant(s)" : [st?.className, st?.school].compactMap { $0?.nonEmpty }.joined(separator: " · ")
            $0.studentId = st?.id ?? 0
        }
    }

    static func create() -> String {
        let id = String(UUID().uuidString.lowercased().prefix(8))
        save(list() + [Profile(id: id)])
        return id
    }

    static func photoURL(_ id: String) -> URL { Files.dir("profiles").appendingPathComponent("\(id).jpg") }
    static func photo(_ id: String) -> UIImage? { UIImage(contentsOfFile: photoURL(id).path) }
    static func hasLogin(_ id: String) -> Bool { Keychain(suffix: suffix(id)).get("password") != nil }

    static func remove(_ id: String) {
        let s = suffix(id)
        Keychain(suffix: s).clear()
        SettingsStore(suffix: s).clear()
        for n in ["ed_cache", "avatars", "ai", "friends", "psup"] { try? FileManager.default.removeItem(at: Files.root.appendingPathComponent(n + s)) }
        try? FileManager.default.removeItem(at: photoURL(id))
        save(list().filter { $0.id != id })
        if active == id { active = list().first { $0.id != id }?.id ?? "default" }
    }
}

// MARK: - Global (not per profile)

enum GlobalPrefs {
    static var appIcon: Int {
        get { UserDefaults.standard.integer(forKey: "global.icon") }
        set { UserDefaults.standard.set(newValue, forKey: "global.icon") }
    }
}
