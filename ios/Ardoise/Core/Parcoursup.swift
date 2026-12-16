import Foundation

/// Parcoursup open data (Licence Ouverte Etalab — MESR, data.enseignementsup-recherche.gouv.fr)
/// through the Opendatasoft Explore v2.1 API, plus Onisep open data for programmes and careers.
enum Parcoursup {
    static let base = "https://data.enseignementsup-recherche.gouv.fr/api/explore/v2.1/catalog/datasets"
    static let dataset = "fr-esr-parcoursup"
    static let session = "2025"
    static let history: [(String, String)] = [("2024", "fr-esr-parcoursup_2024"), ("2023", "fr-esr-parcoursup_2023"), ("2022", "fr-esr-parcoursup_2022"), ("2021", "fr-esr-parcoursup_2021")]
    static let specialtiesDS = "fr-esr-parcoursup-enseignements-de-specialite-bacheliers-generaux-3"
    static let onisep = "https://data.onisep.fr/api/v1/dataset"
    static let source = "Source : Open Data Parcoursup, MESR (Licence Ouverte Etalab) · Onisep"

    // MARK: Models

    struct Formation: Identifiable, Hashable {
        var id: String { code }
        var raw: JSON
        var code: String { raw.str("cod_aff_form") }
        var name: String { raw.str("lib_for_voe_ins") }
        var school: String { raw.str("g_ea_lib_vx") }
        var schoolShort: String { raw.str("detail_forma2") }
        var city: String { raw.str("ville_etab") }
        var department: String { raw.str("dep_lib") }
        var academy: String { raw.str("acad_mies") }
        var region: String { raw.str("region_etab_aff") }
        var filiere: String { raw.str("fili") }
        var diploma: String { raw.str("form_lib_voe_acc") }
        var detail: String { raw.str("detail_forma").nonEmpty ?? raw.str("fil_lib_voe_acc") }
        var selective: Bool { !raw.str("select_form").lowercased().contains("non") }
        var status: String { raw.str("contrat_etab") }
        private func i(_ k: String) -> Int? { raw.dbl(k).map { Int($0) } }
        var capacity: Int? { i("capa_fin") }
        var wishes: Int? { i("voe_tot") }
        var proposals: Int? { i("prop_tot") }
        var admitted: Int? { i("acc_tot") }
        var accessRate: Int? { i("taux_acces_ens") }
        var lastRanked: Int? { i("ran_grp1") }
        var lastRankedLabel: String { raw.str("lib_grp1") }
        var pctGirls: Double? { raw.dbl("pct_f") }
        var pctScholarship: Double? { raw.dbl("pct_bours") }
        var pctSameAcademy: Double? { raw.dbl("pct_aca_orig") }
        var pctGeneral: Double? { raw.dbl("pct_bg") }
        var pctTechno: Double? { raw.dbl("pct_bt") }
        var pctPro: Double? { raw.dbl("pct_bp") }
        var pctNoMention: Double? { raw.dbl("pct_sansmention") }
        var pctAB: Double? { raw.dbl("pct_ab") }
        var pctB: Double? { raw.dbl("pct_b") }
        var pctTB: Double? { raw.dbl("pct_tb") }
        var pctTBF: Double? { raw.dbl("pct_tbf") }
        var pctTBTotal: Double { (pctTB ?? 0) + (pctTBF ?? 0) }
        var lat: Double? { raw.obj("g_olocalisation_des_formations")?.dbl("lat") }
        var lon: Double? { raw.obj("g_olocalisation_des_formations")?.dbl("lon") }
        var url: String { raw.str("lien_form_psup") }
        var sessionYear: String { raw.str("session").nonEmpty ?? Parcoursup.session }
        var selectivity: Double? { guard let w = wishes, let c = capacity, c > 0 else { return nil }; return Double(w) / Double(c) }

        static func == (a: Formation, b: Formation) -> Bool { a.code == b.code }
        func hash(into h: inout Hasher) { h.combine(code) }
    }

    struct YearStat: Identifiable, Hashable { var id: String { session }; let session: String; let accessRate: Int?; let wishes: Int?; let capacity: Int?; let lastRanked: Int?; let admitted: Int? }
    struct SpecialtyStat: Hashable { let formation: String; let doublette: [String]; let wishes: Int; let proposals: Double; let accepted: Int
        var rate: Double? { wishes > 0 ? proposals / Double(wishes) * 100 : nil } }
    struct OnisepFormation: Hashable { let title, type, duration, level, domains, url: String }
    struct Job: Hashable { let title, domain, url: String }

    struct Filters: Equatable {
        var query = ""
        var academy: String?
        var filiere: String?
        var diploma: String?
        var selective: Bool?
        var publicOnly = false
        var minAccess: Int?
        var department: String?
    }
    struct Facets { var filieres: [(String, Int)] = []; var academies: [(String, Int)] = []; var diplomas: [(String, Int)] = [] }

    // MARK: HTTP

    private static func get(_ path: String, _ items: [URLQueryItem]) async throws -> JSON {
        var c = URLComponents(string: path)!
        c.queryItems = items
        var r = URLRequest(url: c.url!); r.timeoutInterval = 25
        r.setValue("Ardoise-iOS", forHTTPHeaderField: "User-Agent")
        let (d, resp) = try await URLSession.shared.data(for: r)
        guard (resp as? HTTPURLResponse)?.statusCode == 200, let j = parseJSON(d) else {
            throw EDError(code: -1, message: "Open Data indisponible (HTTP \((resp as? HTTPURLResponse)?.statusCode ?? 0)).")
        }
        return j
    }

    private static func q(_ s: String) -> String { "\"" + s.replacingOccurrences(of: "\\", with: "").replacingOccurrences(of: "\"", with: "") + "\"" }

    private static func whereClause(_ f: Filters) -> String {
        var parts = ["session=\(q(session))"]
        for w in f.query.split(whereSeparator: \.isWhitespace).map(String.init).filter({ $0.count >= 2 }).prefix(6) {
            parts.append("(search(lib_comp_voe_ins, \(q(w))) or search(g_ea_lib_vx, \(q(w))) or search(ville_etab, \(q(w))))")
        }
        if let a = f.academy { parts.append("acad_mies=\(q(a))") }
        if let a = f.filiere { parts.append("fili=\(q(a))") }
        if let a = f.diploma { parts.append("form_lib_voe_acc=\(q(a))") }
        if let a = f.department { parts.append("dep_lib=\(q(a))") }
        if let s = f.selective { parts.append("select_form=\(q(s ? "formation sélective" : "formation non sélective"))") }
        if f.publicOnly { parts.append("contrat_etab=\(q("Public"))") }
        if let m = f.minAccess { parts.append("taux_acces_ens>=\(m)") }
        return parts.joined(separator: " and ")
    }

    static func search(_ f: Filters, offset: Int = 0, limit: Int = 30) async throws -> (Int, [Formation]) {
        let o = try await get("\(base)/\(dataset)/records", [.init(name: "where", value: whereClause(f)), .init(name: "order_by", value: "voe_tot desc"),
                                                               .init(name: "limit", value: "\(limit)"), .init(name: "offset", value: "\(offset)")])
        return (o.int("total_count"), o.objs("results").map { Formation(raw: $0) })
    }

    static func facets(_ f: Filters) async throws -> Facets {
        var g = f; g.academy = nil; g.filiere = nil; g.diploma = nil
        let o = try await get("\(base)/\(dataset)/facets", [.init(name: "where", value: whereClause(g)), .init(name: "facet", value: "fili"),
                                                              .init(name: "facet", value: "acad_mies"), .init(name: "facet", value: "form_lib_voe_acc")])
        func facet(_ n: String) -> [(String, Int)] {
            o.objs("facets").first { $0.str("name") == n }?.objs("facets").map { ($0.str("value"), $0.int("count")) } ?? []
        }
        return Facets(filieres: facet("fili"), academies: facet("acad_mies").sorted { $0.0 < $1.0 }, diplomas: facet("form_lib_voe_acc"))
    }

    static func formation(_ code: String) async throws -> Formation? {
        try await get("\(base)/\(dataset)/records", [.init(name: "where", value: "cod_aff_form=\(q(code)) and session=\(q(session))"), .init(name: "limit", value: "1")])
            .objs("results").first.map { Formation(raw: $0) }
    }

    static func history(_ f: Formation) async -> [YearStat] {
        var out = [YearStat(session: f.sessionYear, accessRate: f.accessRate, wishes: f.wishes, capacity: f.capacity, lastRanked: f.lastRanked, admitted: f.admitted)]
        await withTaskGroup(of: YearStat?.self) { g in
            for (year, ds) in history {
                g.addTask {
                    guard let o = try? await get("\(base)/\(ds)/records", [.init(name: "where", value: "cod_aff_form=\(q(f.code))"),
                                                                          .init(name: "select", value: "session,taux_acces_ens,voe_tot,capa_fin,ran_grp1,acc_tot"),
                                                                          .init(name: "limit", value: "1")]).objs("results").first else { return nil }
                    func i(_ k: String) -> Int? { o.dbl(k).map { Int($0) } }
                    return YearStat(session: year, accessRate: i("taux_acces_ens"), wishes: i("voe_tot"), capacity: i("capa_fin"), lastRanked: i("ran_grp1"), admitted: i("acc_tot"))
                }
            }
            for await y in g { if let y { out.append(y) } }
        }
        return out.sorted { $0.session < $1.session }
    }

    static func specialties(_ f: Formation) async -> [SpecialtyStat] {
        let stop: Set<String> = ["formation", "formations", "parcours", "mention", "option", "spécialité"]
        let words = (f.filiere + " " + (f.detail.nonEmpty ?? f.diploma)).components(separatedBy: CharacterSet.letters.union(.decimalDigits).inverted)
            .filter { $0.count >= 4 && !stop.contains($0.lowercased()) }.prefix(3)
        guard !words.isEmpty else { return [] }
        guard let o = try? await get("\(base)/\(specialtiesDS)/records", [.init(name: "where", value: words.map { "search(formation, \(q($0)))" }.joined(separator: " and ")),
                                                                          .init(name: "order_by", value: "voeux desc"), .init(name: "limit", value: "100")]) else { return [] }
        return o.objs("results").map {
            SpecialtyStat(formation: $0.str("formation"), doublette: $0.strs("doublette"), wishes: $0.int("voeux"),
                          proposals: $0.dbl("propositions_d_admissions") ?? 0, accepted: $0.int("acceptations"))
        }.filter { $0.wishes > 0 }
    }

    static func onisepFormations(_ query: String) async -> [OnisepFormation] {
        guard let o = try? await get("\(onisep)/5fa591127f501/search", [.init(name: "q", value: query), .init(name: "size", value: "8")]) else { return [] }
        return o.objs("results").map {
            OnisepFormation(title: $0.str("libelle_formation_principal").capFirst, type: $0.str("libelle_type_formation"), duration: $0.str("duree"),
                            level: $0.str("niveau_de_sortie_indicatif"), domains: $0.str("domainesous-domaine"), url: $0.str("url_et_id_onisep"))
        }
    }

    static func jobs(_ query: String) async -> [Job] {
        guard let o = try? await get("\(onisep)/5fa5949243f97/search", [.init(name: "q", value: query), .init(name: "size", value: "10")]) else { return [] }
        return o.objs("results").map { Job(title: $0.str("libelle_metier").capFirst, domain: $0.str("domainesous-domaine"), url: $0.str("lien_site_onisepfr")) }
    }

    // MARK: Profile and indicative estimate

    enum BacType: String, Codable, CaseIterable, Identifiable {
        case GENERAL, TECHNO, PRO
        var id: String { rawValue }
        var label: String { self == .GENERAL ? "Bac général" : self == .TECHNO ? "Bac technologique" : "Bac professionnel" }
    }

    static let allSpecialties = [
        "Mathématiques", "Physique-Chimie", "Sciences de la vie et de la Terre", "Sciences économiques et sociales",
        "Histoire-géographie, géopolitique et sciences politiques", "Humanités, littérature et philosophie",
        "Langues, littératures et cultures étrangères et régionales", "Numérique et sciences informatiques",
        "Sciences de l'ingénieur", "Arts", "Biologie-écologie", "Éducation physique, pratiques et cultures sportives",
        "Littérature et langues et cultures de l'Antiquité",
    ]

    struct Profile: Codable, Equatable { var bac: BacType = .GENERAL; var specialties: [String] = []; var options = ""; var academy = ""; var scholarship = false }

    enum Level: String { case safe, realistic, ambitious, veryAmbitious, unknown
        var label: String { ["safe": "Sécurisé", "realistic": "Réaliste", "ambitious": "Ambitieux", "veryAmbitious": "Très ambitieux", "unknown": "Données insuffisantes"][rawValue]! }
        var emoji: String { ["safe": "🟢", "realistic": "🔵", "ambitious": "🟠", "veryAmbitious": "🔴", "unknown": "⚪"][rawValue]! }
    }

    struct Estimate { let level: Level; let mentionBand: String; let shareAbove: Double?; let bacShare: Double?; let sameAcademy: Bool; let reasons: [String] }

    static func mentionFor(_ avg: Double?) -> String {
        guard let a = avg else { return "?" }
        return a >= 18 ? "TB félicitations" : a >= 16 ? "TB" : a >= 14 ? "B" : a >= 12 ? "AB" : "Sans mention"
    }

    /// Heuristic from public aggregate data — not an admission probability.
    static func estimate(_ f: Formation, average: Double?, profile p: Profile) -> Estimate {
        var reasons: [String] = []
        let band = mentionFor(average)
        let above: Double? = switch band {
        case "TB félicitations": 0
        case "TB": f.pctTBF
        case "B": f.pctTBTotal
        case "AB": f.pctTBTotal + (f.pctB ?? 0)
        case "Sans mention": f.pctTBTotal + (f.pctB ?? 0) + (f.pctAB ?? 0)
        default: nil
        }
        let bacShare = p.bac == .GENERAL ? f.pctGeneral : p.bac == .TECHNO ? f.pctTechno : f.pctPro
        guard let access = f.accessRate, let above else {
            return Estimate(level: .unknown, mentionBand: band, shareAbove: above, bacShare: bacShare, sameAcademy: false, reasons: ["Moyenne ou statistiques manquantes."])
        }
        var score = access >= 80 ? 3 : access >= 50 ? 2 : access >= 20 ? 1 : 0
        if above <= 25 { score += 2; reasons.append("Ta moyenne te place parmi les profils les plus fréquents des admis (\(Int(above)) % ont une meilleure mention).") }
        else if above <= 55 { score += 1; reasons.append("\(Int(above)) % des admis avaient une meilleure mention que celle visée par ta moyenne.") }
        else if above <= 80 { reasons.append("La majorité des admis (\(Int(above)) %) avaient une meilleure mention.") }
        else { score -= 1; reasons.append("Presque tous les admis (\(Int(above)) %) avaient une meilleure mention.") }
        reasons.append("Taux d'accès : \(access) % des candidats ont reçu une proposition.")
        if let b = bacShare {
            if b < 5 { score -= 1; reasons.append("Seulement \(Int(b)) % des admis venaient d'un \(p.bac.label.lowercased()).") }
            else { reasons.append("\(Int(b)) % des admis venaient d'un \(p.bac.label.lowercased()).") }
        }
        let same = !p.academy.isEmpty && p.academy.caseInsensitiveCompare(f.academy) == .orderedSame
        if same && !f.selective { score += 1; reasons.append("Formation de ton académie : priorité possible pour les formations non sélectives.") }
        if !f.selective && access >= 90 { score = max(score, 4) }
        let level: Level = score >= 5 ? .safe : score >= 3 ? .realistic : score >= 1 ? .ambitious : .veryAmbitious
        return Estimate(level: level, mentionBand: band, shareAbove: above, bacShare: bacShare, sameAcademy: same, reasons: reasons)
    }

    private static func o<T>(_ v: T?) -> String { v.map { "\($0)" } ?? "?" }

    static func describe(_ f: Formation, history: [YearStat], specs: [SpecialtyStat], mySpecs: [String]) -> String {
        var s = "Formation : \(f.name) — \(f.school) (\(f.city), académie de \(f.academy)). Filière : \(f.filiere). \(f.selective ? "Sélective" : "Non sélective"), \(f.status).\n"
        s += "Session \(f.sessionYear) : \(o(f.capacity)) places, \(o(f.wishes)) vœux, taux d'accès \(o(f.accessRate)) %, \(o(f.proposals)) propositions, \(o(f.admitted)) admis, rang du dernier appelé (\(f.lastRankedLabel.nonEmpty ?? "groupe principal")) : \(o(f.lastRanked)).\n"
        s += "Profil des admis : bac général \(o(f.pctGeneral)) %, techno \(o(f.pctTechno)) %, pro \(o(f.pctPro)) % ; mentions — sans \(o(f.pctNoMention)) %, AB \(o(f.pctAB)) %, B \(o(f.pctB)) %, TB \(o(f.pctTB)) %, TB félicitations \(o(f.pctTBF)) % ; boursiers \(o(f.pctScholarship)) %, même académie \(o(f.pctSameAcademy)) %, filles \(o(f.pctGirls)) %.\n"
        if history.count > 1 { s += "Évolution : " + history.map { "\($0.session) : accès \(o($0.accessRate)) %, \(o($0.wishes)) vœux, \(o($0.capacity)) places" }.joined(separator: " ; ") + ".\n" }
        if let first = specs.first {
            let top = specs.sorted { $0.accepted > $1.accepted }.prefix(5)
            s += "Doublettes de spécialités les plus représentées chez les admis (type « \(first.formation) ») : " + top.map { "\($0.doublette.joined(separator: " + ")) : \($0.accepted) admis, \($0.rate.map { "\(Int($0))" } ?? "?") % de propositions" }.joined(separator: " ; ") + ".\n"
            let mine = specs.filter { sp in !mySpecs.isEmpty && sp.doublette.allSatisfy { d in mySpecs.contains { $0.lowercased().hasPrefix(d.prefix(10).lowercased()) || d.lowercased().hasPrefix($0.prefix(10).lowercased()) } } }
            if !mine.isEmpty { s += "Pour la doublette de l'élève : " + mine.map { "\($0.wishes) vœux, \($0.rate.map { "\(Int($0))" } ?? "?") % de propositions, \($0.accepted) admis" }.joined(separator: " ; ") + ".\n" }
        }
        return s
    }

    // MARK: Local storage (wish list, profile, AI analyses)

    private static func file(_ sx: String) -> URL { Files.dir("psup" + sx).appendingPathComponent("psup.json") }
    private static func root(_ sx: String) -> JSON { (try? Data(contentsOf: file(sx))).flatMap(parseJSON) ?? [:] }
    private static func write(_ sx: String, _ o: JSON) { try? jsonData(o).write(to: file(sx), options: .atomic) }

    static func favorites(_ sx: String) -> [Formation] { root(sx).objs("fav").map { Formation(raw: $0) } }
    static func toggleFavorite(_ sx: String, _ f: Formation) {
        let l = favorites(sx)
        let next = l.contains(f) ? l.filter { $0 != f } : l + [f]
        var r = root(sx); r["fav"] = next.map(\.raw); write(sx, r)
    }

    static func profile(_ sx: String) -> Profile {
        guard let d = (root(sx)["profile"]).flatMap({ try? JSONSerialization.data(withJSONObject: $0) }),
              let p = try? JSONDecoder().decode(Profile.self, from: d) else { return Profile() }
        return p
    }
    static func saveProfile(_ sx: String, _ p: Profile) {
        var r = root(sx)
        r["profile"] = (try? JSONEncoder().encode(p)).flatMap { try? JSONSerialization.jsonObject(with: $0) }
        write(sx, r)
    }

    static func analysis(_ sx: String, _ key: String) -> String? { root(sx).obj("ai")?.str(key).nonEmpty }
    static func saveAnalysis(_ sx: String, _ key: String, _ text: String) {
        var r = root(sx); var ai = r.obj("ai") ?? [:]; ai[key] = text; r["ai"] = ai; write(sx, r)
    }

    static func guessSpecialties(_ names: [String]) -> [String] {
        let n = names.map { $0.lowercased() }
        func has(_ k: String...) -> Bool { n.contains { x in k.contains { x.contains($0) } } }
        var out: [String] = []
        if has("spé", "spe ", "spécialité", "specialite") {
            if has("math") { out.append("Mathématiques") }
            if has("physique") { out.append("Physique-Chimie") }
            if has("svt", "vie et de la terre") { out.append("Sciences de la vie et de la Terre") }
            if has("ses", "économiques") { out.append("Sciences économiques et sociales") }
        }
        if has("hggsp", "géopolitique") { out.append("Histoire-géographie, géopolitique et sciences politiques") }
        if has("hlp", "humanités") { out.append("Humanités, littérature et philosophie") }
        if has("llcer", "littératures et cultures") { out.append("Langues, littératures et cultures étrangères et régionales") }
        if has("nsi", "numérique et sciences") { out.append("Numérique et sciences informatiques") }
        if has("sciences de l'ingénieur", "sci. ingénieur") { out.append("Sciences de l'ingénieur") }
        return out
    }
}

extension String {
    var capFirst: String { prefix(1).uppercased() + dropFirst() }
}
