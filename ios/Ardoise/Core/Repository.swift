import Foundation

struct Fetched<T> { var data: T; var fromCache: Bool; var time: Date }

enum LoginOutcome { case loggedIn(Account, offline: Bool), needQcm(QcmQuestion) }

/// Data access for one profile, with an offline fallback to the last cached response.
final class Repository: @unchecked Sendable {
    let profile: String
    let suffix: String
    let api = EDApi()
    let secure: Keychain
    let cache: DiskCache
    let settingsStore: SettingsStore
    let avatars: AvatarStore
    private(set) var account: Account?
    private var sessionCreds: (String, String)?
    private var pendingRemember = false

    init(profile: String = Profiles.active) {
        self.profile = profile
        suffix = Profiles.suffix(profile)
        secure = Keychain(suffix: suffix)
        cache = DiskCache(suffix: suffix)
        settingsStore = SettingsStore(suffix: suffix)
        avatars = AvatarStore(suffix: suffix)
        api.reloginHandler = { [weak self] in
            guard let self, let (u, p) = self.sessionCreds else { throw EDError(code: 525, message: EDApi.friendly(525, "")) }
            guard case .success = try await self.api.login(username: u, password: p, fa: self.storedFa()) else {
                throw EDError(code: 525, message: EDApi.friendly(525, ""))
            }
        }
    }

    private func storedFa() -> (cn: String, cv: String)? {
        guard let cn = secure.get("fa_cn"), let cv = secure.get("fa_cv") else { return nil }
        return (cn, cv)
    }

    var hasSavedLogin: Bool { secure.get("username") != nil && secure.get("password") != nil }

    func login(_ username: String, _ password: String, remember: Bool) async throws -> LoginOutcome {
        sessionCreds = (username, password)
        pendingRemember = remember
        switch try await api.login(username: username, password: password, fa: storedFa()) {
        case .success(let d): return try finish(d)
        case .doubleAuth: return .needQcm(try await api.qcmQuestion())
        }
    }

    func answerQcm(_ option: QcmOption) async throws -> LoginOutcome {
        let fa = try await api.qcmAnswer(option)
        secure.set("fa_cn", fa.cn)
        secure.set("fa_cv", fa.cv)
        guard let (u, p) = sessionCreds else { throw EDError(code: -1, message: "Session perdue, reconnecte-toi.") }
        switch try await api.login(username: u, password: p, fa: fa) {
        case .success(let d): return try finish(d)
        case .doubleAuth: return .needQcm(try await api.qcmQuestion())
        }
    }

    private func finish(_ data: JSON) throws -> LoginOutcome {
        let acc = try Account.parse(data)
        account = acc
        cache.put("account", jsonData(data))
        if pendingRemember, let (u, p) = sessionCreds {
            secure.set("username", u)
            secure.set("password", p)
        }
        return .loggedIn(acc, offline: false)
    }

    /// Silent login at startup; falls back to the cached account when offline.
    func autoLogin() async throws -> LoginOutcome? {
        guard let u = secure.get("username"), let p = secure.get("password") else { return nil }
        do { return try await login(u, p, remember: true) } catch let e as EDError where e.code == 505 {
            throw e
        } catch {
            if let o = offlineAccount() { return o }
            throw error
        }
    }

    private func offlineAccount() -> LoginOutcome? {
        guard let (d, _) = cache.get("account"), let j = parseJSON(d), let acc = try? Account.parse(j) else { return nil }
        account = acc
        return .loggedIn(acc, offline: true)
    }

    func logout() {
        secure.clear(); cache.clear(); avatars.clear()
        api.token = nil; account = nil; sessionCreds = nil
    }

    // MARK: Data

    private func fetch<T>(_ key: String, _ remote: () async throws -> JSON, _ parse: (JSON) -> T) async throws -> Fetched<T> {
        do {
            let json = try await remote()
            let parsed = parse(json)
            cache.put(key, jsonData(json))
            return Fetched(data: parsed, fromCache: false, time: Date())
        } catch {
            guard let (d, t) = cache.get(key), let j = parseJSON(d) else { throw error }
            return Fetched(data: parse(j), fromCache: true, time: t)
        }
    }

    func cached(_ key: String) -> JSON? { cache.get(key).flatMap { parseJSON($0.0) } }

    func grades(_ s: Student) async throws -> Fetched<GradesData> {
        try await fetch("grades_\(s.id)", { try await api.call("eleves/\(s.id)/notes.awp", payload: ["anneeScolaire": ""]) }, GradesData.parse)
    }

    func gradesForYear(_ s: Student, _ year: String) async throws -> Fetched<GradesData> {
        try await fetch("grades_\(s.id)_\(year)", { try await api.call("eleves/\(s.id)/notes.awp", payload: ["anneeScolaire": year]) }, GradesData.parse)
    }

    func timetable(_ s: Student, monday: Date) async throws -> Fetched<[Lesson]> {
        let end = calendar.date(byAdding: .day, value: 6, to: monday)!
        return try await fetch("tt_\(s.id)_\(dayKey(monday))", {
            try await api.call("E/\(s.id)/emploidutemps.awp", payload: ["dateDebut": dayKey(monday), "dateFin": dayKey(end), "avecTrous": false])
        }, Lesson.parseList)
    }

    func cachedTimetable(_ s: Student, monday: Date) -> [Lesson]? { cached("tt_\(s.id)_\(dayKey(monday))").map(Lesson.parseList) }

    func homework(_ s: Student, details: Bool = true) async throws -> Fetched<[Homework]> {
        var list = try await fetch("hw_\(s.id)", { try await api.call("Eleves/\(s.id)/cahierdetexte.awp") }, Homework.parseList)
        guard details else { return list }
        let dates = Array(Set(list.data.map { dayKey($0.due) }))
        var all: [Int: (html: String, session: String, docs: [String], teacher: String)] = [:]
        await withTaskGroup(of: [Int: (html: String, session: String, docs: [String], teacher: String)].self) { g in
            for d in dates {
                g.addTask { [self] in
                    (try? await fetch("hwday_\(s.id)_\(d)", { try await api.call("Eleves/\(s.id)/cahierdetexte/\(d).awp") }, Homework.parseDetails))?.data ?? [:]
                }
            }
            for await m in g { all.merge(m) { a, _ in a } }
        }
        list.data = list.data.map { h in
            guard let d = all[h.id] else { return h }
            var h = h; h.html = d.html; h.sessionHtml = d.session; h.attachments = d.docs; h.teacher = d.teacher; return h
        }
        return list
    }

    func setHomeworkDone(_ s: Student, _ id: Int, _ done: Bool) async throws {
        _ = try await api.call("Eleves/\(s.id)/cahierdetexte.awp", verbe: "put",
                               payload: ["idDevoirsEffectues": done ? [id] : [], "idDevoirsNonEffectues": done ? [] : [id]])
    }

    func schoolLife(_ s: Student) async throws -> Fetched<SchoolLife> {
        try await fetch("vs_\(s.id)", { try await api.call("eleves/\(s.id)/viescolaire.awp") }, SchoolLife.parse)
    }

    private func messagesBase(_ s: Student) -> String {
        if let a = account, a.isParent { return "familles/\(a.id)" }
        return "eleves/\(s.id)"
    }
    private var year: String { account?.schoolYear ?? Account.defaultSchoolYear() }

    func messages(_ s: Student) async throws -> Fetched<[MessageItem]> {
        try await fetch("msg_\(s.id)", {
            try await api.call("\(messagesBase(s))/messages.awp?force=false&typeRecuperation=received&idClasseur=0&orderBy=date&order=desc&query=&onlyRead=&page=0&itemsPerPage=100&getAll=0",
                               payload: ["anneeMessages": year])
        }, MessageItem.parseList)
    }

    func message(_ s: Student, _ id: Int) async throws -> Fetched<MessageContent> {
        try await fetch("msgc_\(s.id)_\(id)", {
            try await api.call("\(messagesBase(s))/messages/\(id).awp", payload: ["anneeMessages": year], query: "&mode=destinataire")
        }) { root in
            let d = root.obj("data") ?? [:]
            return MessageContent(html: decodeB64(d.str("content")), files: d.objs("files").map { $0.str("libelle") })
        }
    }

    func homeFeed(_ s: Student) async throws -> Fetched<HomeFeed> {
        async let p = try? fetch("postits_\(s.id)", { try await api.call("E/\(s.id)/timelineAccueilCommun.awp") }, parsePostits)
        async let t = try? fetch("timeline_\(s.id)", { try await api.call("eleves/\(s.id)/timeline.awp") }, parseTimeline)
        let (pp, tt) = await (p, t)
        if pp == nil && tt == nil { throw EDError(code: -1, message: "Impossible de charger les actualités.") }
        return Fetched(data: HomeFeed(postits: pp?.data ?? [], timeline: tt?.data ?? []),
                       fromCache: (pp?.fromCache ?? true) && (tt?.fromCache ?? true),
                       time: max(pp?.time ?? .distantPast, tt?.time ?? .distantPast))
    }

    func photo(_ url: String) async -> Data? { url.isEmpty ? nil : await api.download(url) }
}

extension Date {
    var monday: Date {
        let start = calendar.startOfDay(for: self)
        let wd = calendar.component(.weekday, from: start) // 1 = Sunday
        return calendar.date(byAdding: .day, value: -((wd + 5) % 7), to: start)!
    }
    func adding(days: Int) -> Date { calendar.date(byAdding: .day, value: days, to: self)! }
    var startOfDay: Date { calendar.startOfDay(for: self) }
}
