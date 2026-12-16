import Foundation
import UIKit

struct Release: Identifiable, Hashable {
    var id: String { version }
    let version: String
    let title: String
    let notes: String
    let date: Date?
    var ipaURL: String? = nil
    var ipaSize: Int = 0
    var pageURL: String? = nil
}

enum Changelog {
    private static func d(_ s: String) -> Date? { parseDay(s) }
    static let entries: [Release] = [
        Release(version: "1.3.0", title: "Comptes, amis, Parcoursup et iPhone", notes: """
        - **Version iPhone et iPad** : toute l'application en SwiftUI, widgets, Activité en direct et Apple Watch.
        - **Plusieurs comptes** : ajoute tes comptes École Directe et passe de l'un à l'autre sans te reconnecter.
        - **Tes potes dans ton planning** : partage ton emploi du temps par QR code ou lien, vois vos cours en commun, vos permanences et vos créneaux libres.
        - **Parcoursup** : recherche parmi les ~14 000 formations (Open Data officiel), statistiques d'admission et analyse de ton dossier par l'IA.
        - **Personnalisation** : 11 palettes, 15 icônes d'application, aperçu avant d'appliquer.
        - **Mises à jour** : vérification des nouvelles versions et nouveautés.
        """, date: d("2026-12-16")),
        Release(version: "1.2.0", title: "Cours en direct et montre", notes: """
        - **Cours en direct** sur l'écran verrouillé : matière, salle et temps restant.
        - **Widget** « Cours en direct » pour l'écran d'accueil.
        - **Montre** : nouvelle interface.
        """, date: d("2026-12-14")),
        Release(version: "1.1.0", title: "IA, notifications et Liquid Glass", notes: """
        - **Assistant IA** : analyse des notes, fiches de révision, exercices personnalisés.
        - **Notifications** : nouvelles notes, devoirs, messages, vie scolaire, cours annulés.
        - **Photo et icône de profil** personnalisables.
        - **Style Liquid Glass** optionnel.
        """, date: d("2026-12-10")),
        Release(version: "1.0.0", title: "Première version", notes: "- Notes, moyennes, emploi du temps, devoirs, vie scolaire et messagerie École Directe.", date: d("2026-12-08")),
    ]
}

enum Updates {
    static let defaultRepo = "herobrinepft-dev/Ardoise"
    static var current: String { Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.3.0" }

    static var repo: String {
        get { UserDefaults.standard.string(forKey: "global.updateRepo") ?? defaultRepo }
        set {
            var r = newValue.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: "https://github.com/", with: "")
            while r.hasSuffix("/") { r.removeLast() }
            UserDefaults.standard.set(r, forKey: "global.updateRepo")
        }
    }
    static var autoCheck: Bool {
        get { UserDefaults.standard.object(forKey: "global.updateAuto") as? Bool ?? true }
        set { UserDefaults.standard.set(newValue, forKey: "global.updateAuto") }
    }
    static var lastNotified: String {
        get { UserDefaults.standard.string(forKey: "global.updateNotified") ?? "" }
        set { UserDefaults.standard.set(newValue, forKey: "global.updateNotified") }
    }

    static func isNewer(_ a: String, than b: String) -> Bool {
        func parts(_ v: String) -> [Int] {
            var s = v.trimmingCharacters(in: .whitespaces); if s.hasPrefix("v") { s.removeFirst() }
            return s.split(whereSeparator: { $0 == "." || $0 == "-" }).compactMap { Int($0) }
        }
        let x = parts(a), y = parts(b)
        for i in 0..<max(x.count, y.count) {
            let p = i < x.count ? x[i] : 0, q = i < y.count ? y[i] : 0
            if p != q { return p > q }
        }
        return false
    }

    static func fetchReleases() async throws -> [Release] {
        let r = repo
        guard r.range(of: "^[\\w.-]+/[\\w.-]+$", options: .regularExpression) != nil, let url = URL(string: "https://api.github.com/repos/\(r)/releases?per_page=15") else {
            throw EDError(code: -1, message: "Aucun dépôt de mises à jour configuré.")
        }
        var req = URLRequest(url: url)
        req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        req.setValue("Ardoise-iOS", forHTTPHeaderField: "User-Agent")
        let (d, resp) = try await URLSession.shared.data(for: req)
        let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
        if code == 404 { throw EDError(code: 404, message: "Dépôt « \(r) » introuvable.") }
        guard code == 200, let arr = (try? JSONSerialization.jsonObject(with: d)) as? [JSON] else { throw EDError(code: code, message: "GitHub a répondu \(code).") }
        let iso = ISO8601DateFormatter()
        return arr.filter { !$0.bool("draft") && !$0.bool("prerelease") }.map { o in
            let ipa = o.objs("assets").first { $0.str("name").lowercased().hasSuffix(".ipa") }
            var v = o.str("tag_name"); if v.hasPrefix("v") { v.removeFirst() }
            return Release(version: v, title: o.str("name").nonEmpty ?? o.str("tag_name"), notes: o.str("body"), date: iso.date(from: o.str("published_at")),
                           ipaURL: ipa?.str("browser_download_url"), ipaSize: ipa?.int("size") ?? 0, pageURL: o.str("html_url"))
        }
    }

    /// Newest release newer than the installed version, if any.
    static func check() async throws -> Release? {
        try await fetchReleases().first { isNewer($0.version, than: current) }
    }

    /// Called at launch: a notification once per new version (iOS apps cannot install an IPA themselves).
    static func autoCheckIfNeeded() async {
        guard autoCheck, let r = try? await check(), lastNotified != r.version else { return }
        lastNotified = r.version
        Notifier.post("update_\(r.version)", "Ardoise \(r.version) est disponible", r.title + " — ouvre Ardoise pour voir les nouveautés.", route: "updates", thread: "updates")
    }
}

// MARK: - Alternate app icons

enum AppIcons {
    static let names = ["Classique", "Océan", "Émeraude", "Corail", "Améthyste", "Ambre", "Nuit", "Neige", "Tableau", "Arc-en-ciel", "Crayon", "Livre", "Diplôme", "Étoile", "Éclair"]

    static func assetName(_ i: Int) -> String? { i == 0 ? nil : "AppIcon\(i)" }
    static func previewName(_ i: Int) -> String { "IconPreview\(i)" }

    @MainActor
    static var current: Int {
        guard let n = UIApplication.shared.alternateIconName, let i = Int(n.replacingOccurrences(of: "AppIcon", with: "")) else { return 0 }
        return i
    }

    @MainActor
    static func apply(_ i: Int) async throws {
        guard UIApplication.shared.supportsAlternateIcons else { throw EDError(code: -1, message: "Les icônes alternatives ne sont pas disponibles sur cet appareil.") }
        try await UIApplication.shared.setAlternateIconName(assetName(i))
        GlobalPrefs.appIcon = i
    }
}
