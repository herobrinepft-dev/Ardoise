import SwiftUI
import Observation
import WidgetKit

enum Phase: Equatable { case starting, login, qcm, ready }
enum Tab: Hashable { case home, grades, agenda, homework, more }

struct LoadState<T> {
    var value: T?
    var loading = false
    var error: String?
    var fromCache = false
    var time: Date?
}

@Observable @MainActor
final class AppModel {
    var repo = Repository()
    var settings = AppSettings() { didSet { if settings != oldValue { repo.settingsStore.save(settings); settingsChanged(oldValue) } } }
    var phase: Phase = .starting
    var account: Account?
    var offline = false
    var qcm: QcmQuestion?
    var loginError: String?
    var loginBusy = false
    var tab: Tab = .home
    var route: String?

    var grades = LoadState<GradesData>()
    var homework = LoadState<[Homework]>()
    var weeks: [Date: LoadState<[Lesson]>] = [:]
    var life = LoadState<SchoolLife>()
    var messages = LoadState<[MessageItem]>()
    var feed = LoadState<HomeFeed>()
    var photos: [Int: UIImage] = [:]
    var avatarVersion = 0

    // Simulated grades (grade simulator), by subject code.
    var simulated: [String: [Grade]] = [:]

    // Friends
    var friends: [Friends.Friend] = []
    var pendingFriendCode: String?
    var friendResult: String?

    // AI
    var conversations: [Conversation] = []
    var conversation: Conversation?
    private var aiTask: Task<Void, Never>?
    var aiBusy: Bool { aiTask != nil }

    // Parcoursup
    var psupFavorites: [Parcoursup.Formation] = []
    var psupRuns: [String: AIRun] = [:]
    private var psupTasks: [String: Task<Void, Never>] = [:]

    // Profiles
    var profilesVersion = 0

    struct AIRun { var text = ""; var running = false; var error: String? }

    init() {
        settings = repo.settingsStore.load()
        WatchSync.shared.onRefresh = { [weak self] in Task { await self?.refreshAll() } }
        WatchSync.shared.onHomeworkDone = { [weak self] id, done in
            guard let self, let h = self.homework.value?.first(where: { $0.id == id }) else { return }
            Task { await self.toggleHomework(h, done: done) }
        }
        WatchSync.shared.payloadBuilder = { [weak self] in self?.watchPayload() }
    }

    var student: Student? {
        guard let a = account, !a.students.isEmpty else { return nil }
        return a.students[min(max(settings.selectedStudent, 0), a.students.count - 1)]
    }
    var accent: Color { Palettes.color(settings.accent) }
    var suffix: String { repo.suffix }

    // MARK: Session

    func start() async {
        guard phase == .starting else { return }
        reloadLocal()
        guard repo.hasSavedLogin else { phase = .login; return }
        do {
            if let o = try await repo.autoLogin() { handle(o) } else { phase = .login }
        } catch {
            loginError = error.localizedDescription
            phase = .login
        }
    }

    func login(_ u: String, _ p: String, remember: Bool) async {
        loginBusy = true; loginError = nil
        defer { loginBusy = false }
        do { handle(try await repo.login(u, p, remember: remember)) } catch { loginError = error.localizedDescription }
    }

    func answer(_ o: QcmOption) async {
        loginBusy = true; loginError = nil
        defer { loginBusy = false }
        do { handle(try await repo.answerQcm(o)) } catch { loginError = error.localizedDescription; if (error as? EDError)?.code != 505 { phase = .login } }
    }

    private func handle(_ o: LoginOutcome) {
        switch o {
        case .needQcm(let q): qcm = q; phase = .qcm
        case .loggedIn(let a, let off):
            account = a; offline = off; qcm = nil
            Profiles.onLoggedIn(a)
            profilesVersion += 1
            phase = .ready
            reloadLocal()
            BackgroundRefresh.schedule()
            Task {
                _ = await Notifier.requestPermission()
                await refreshAll()
                await Updates.autoCheckIfNeeded()
            }
        }
    }

    func logout() async {
        await LiveLesson.endAll()
        let id = repo.profile
        repo.logout()
        resetData()
        let others = Profiles.list().filter { $0.id != id }
        if !others.isEmpty {
            Profiles.remove(id)
            switchRepo()
            await start()
        } else {
            SharedStore.save(.empty); WidgetCenter.shared.reloadAllTimelines()
            phase = .login
        }
    }

    private func resetData() {
        account = nil; grades = .init(); homework = .init(); weeks = [:]; life = .init(); messages = .init(); feed = .init()
        photos = [:]; simulated = [:]; conversation = nil; aiTask?.cancel(); aiTask = nil
    }

    // MARK: Profiles

    var otherProfiles: [Profiles.Profile] { _ = profilesVersion; return Profiles.list().filter { $0.id != repo.profile } }

    private func switchRepo() {
        repo = Repository()
        settings = repo.settingsStore.load()
        phase = .starting
        reloadLocal()
    }

    func switchProfile(_ id: String) async {
        guard id != repo.profile else { return }
        await LiveLesson.endAll()
        resetData()
        Profiles.active = id
        switchRepo()
        await start()
    }

    func addProfile() async {
        await LiveLesson.endAll()
        resetData()
        Profiles.active = Profiles.create()
        switchRepo()
        phase = .login
    }

    func removeProfile(_ id: String) { Profiles.remove(id); profilesVersion += 1 }
    func renameProfile(_ id: String, _ label: String) { Profiles.update(id) { $0.label = label }; profilesVersion += 1 }
    func setProfilePhoto(_ id: String, _ data: Data?) {
        if let data { try? data.write(to: Profiles.photoURL(id)) } else { try? FileManager.default.removeItem(at: Profiles.photoURL(id)) }
        profilesVersion += 1
    }

    // MARK: Data

    func selectStudent(_ i: Int) {
        settings.selectedStudent = i
        grades = .init(); homework = .init(); weeks = [:]; life = .init(); messages = .init(); feed = .init(); simulated = [:]
        Task { await refreshAll() }
    }

    func refreshAll() async {
        guard let st = student else { return }
        async let a: Void = loadGrades()
        async let b: Void = loadHomework()
        async let c: Void = loadWeek(Date().monday)
        async let d: Void = loadWeek(Date().monday.adding(days: 7), quiet: true)
        async let e: Void = loadLife()
        async let f: Void = loadMessages()
        async let g: Void = loadFeed()
        async let h: Void = loadPhoto(st)
        _ = await (a, b, c, d, e, f, g, h)
        await pushWidgets()
    }

    private func load<T>(_ state: ReferenceWritableKeyPath<AppModel, LoadState<T>>, _ f: @escaping () async throws -> Fetched<T>) async {
        self[keyPath: state].loading = true
        do {
            let r = try await f()
            self[keyPath: state] = LoadState(value: r.data, loading: false, error: nil, fromCache: r.fromCache, time: r.time)
        } catch {
            self[keyPath: state].loading = false
            self[keyPath: state].error = error.localizedDescription
        }
    }

    func loadGrades() async { guard let s = student else { return }; let r = repo; await load(\.grades) { try await r.grades(s) } }
    func loadHomework() async { guard let s = student else { return }; let r = repo; await load(\.homework) { try await r.homework(s) } }
    func loadLife() async { guard let s = student else { return }; let r = repo; await load(\.life) { try await r.schoolLife(s) } }
    func loadMessages() async { guard let s = student else { return }; let r = repo; await load(\.messages) { try await r.messages(s) } }
    func loadFeed() async { guard let s = student else { return }; let r = repo; await load(\.feed) { try await r.homeFeed(s) } }

    func loadWeek(_ monday: Date, quiet: Bool = false) async {
        guard let s = student else { return }
        var st = weeks[monday] ?? LoadState(value: repo.cachedTimetable(s, monday: monday))
        st.loading = true; weeks[monday] = st
        do {
            let r = try await repo.timetable(s, monday: monday)
            weeks[monday] = LoadState(value: r.data, loading: false, error: nil, fromCache: r.fromCache, time: r.time)
        } catch {
            st.loading = false; st.error = quiet ? nil : error.localizedDescription; weeks[monday] = st
        }
    }

    func loadPhoto(_ s: Student) async {
        guard photos[s.id] == nil, !s.photo.isEmpty, let d = await repo.photo(s.photo), let img = UIImage(data: d) else { return }
        photos[s.id] = img
    }

    func message(_ id: Int) async throws -> MessageContent {
        guard let s = student else { throw EDError(code: -1, message: "Aucun élève") }
        let r = try await repo.message(s, id)
        if let i = messages.value?.firstIndex(where: { $0.id == id }) { messages.value?[i].read = true }
        return r.data
    }

    func toggleHomework(_ h: Homework, done: Bool? = nil) async {
        guard let s = student, let i = homework.value?.firstIndex(where: { $0.id == h.id }) else { return }
        let target = done ?? !h.done
        homework.value?[i].done = target
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        do { try await repo.setHomeworkDone(s, h.id, target) } catch {
            homework.value?[i].done = !target
            homework.error = error.localizedDescription
        }
        await pushWidgets()
    }

    func gradesForYear(_ year: String) async throws -> GradesData {
        guard let s = student else { throw EDError(code: -1, message: "Aucun élève") }
        return try await repo.gradesForYear(s, year).data
    }

    var lessonsAround: [Lesson] {
        let m = Date().monday
        return (weeks[m]?.value ?? []) + (weeks[m.adding(days: 7)]?.value ?? [])
    }

    func pushWidgets() async {
        guard let a = account, let s = student else { return }
        await LiveLesson.refresh(repo: repo, account: a, student: s, settings: settings, lessons: lessonsAround.isEmpty ? nil : lessonsAround)
    }

    private func settingsChanged(_ old: AppSettings) {
        if old.liveLesson != settings.liveLesson || old.accent != settings.accent { Task { await pushWidgets() } }
    }

    // MARK: Avatars

    func avatarStyle(_ s: Student) -> AvatarStyle { _ = avatarVersion; return repo.avatars.load(s.id) }
    func setAvatar(_ s: Student, _ st: AvatarStyle) { repo.avatars.save(s.id, st); avatarVersion += 1 }
    func setCustomPhoto(_ s: Student, _ d: Data?) {
        repo.avatars.setPhoto(s.id, d)
        var st = repo.avatars.load(s.id); st.kind = d == nil ? .schoolPhoto : .customPhoto
        repo.avatars.save(s.id, st); avatarVersion += 1
    }
    func customPhoto(_ s: Student) -> UIImage? { _ = avatarVersion; return repo.avatars.photo(s.id) }

    // MARK: Local stores

    func reloadLocal() {
        friends = Friends.list(suffix)
        conversations = ConversationStore(suffix: suffix).list()
        psupFavorites = Parcoursup.favorites(suffix)
    }

    // MARK: Friends

    func myShare() -> Friends.MyShare { Friends.myShare(suffix, defaultName: student?.firstName.cap ?? "") }
    func saveShare(_ s: Friends.MyShare) { Friends.saveShare(suffix, s) }

    func buildFriendCode(_ share: Friends.MyShare, request: Bool) async -> String? {
        guard let s = student else { return nil }
        if share.weeks > 1 { for w in 1...share.weeks { await loadWeek(Date().monday.adding(days: 7 * w), quiet: true) } }
        return Friends.buildCode(repo, s, share, request: request)
    }

    func handleLink(_ url: URL) {
        guard url.scheme == "ardoise" else { return }
        if let code = Friends.extractCode(url.absoluteString) {
            if phase == .ready { importFriend(code) } else { pendingFriendCode = code }
        } else if url.host == "route" {
            route = url.lastPathComponent
        }
    }

    @discardableResult
    func importFriend(_ text: String) -> Bool {
        guard let code = Friends.extractCode(text) else { friendResult = "Aucun code Ardoise trouvé."; return false }
        switch Friends.importCode(suffix, code, me: student) {
        case .added(let f, let known):
            friends = Friends.list(suffix)
            friendResult = known ? "Emploi du temps de \(f.name) mis à jour." : "\(f.name) a été ajouté·e à tes potes !"
            Task { await pushWidgets() }
            return true
        case .refused(let r):
            friendResult = r
            return false
        }
    }

    func acceptFriend(_ id: String) { Friends.accept(suffix, id); friends = Friends.list(suffix) }
    func removeFriend(_ id: String) { Friends.remove(suffix, id); friends = Friends.list(suffix); Task { await pushWidgets() } }
    func hideFriend(_ id: String, _ hidden: Bool) { Friends.update(suffix, id) { $0.hidden = hidden }; friends = Friends.list(suffix) }
    func markSharedBack(_ id: String) { Friends.update(suffix, id) { $0.sharedBack = true }; friends = Friends.list(suffix) }
    var activeFriends: [Friends.Friend] { friends.filter { !$0.isRequest && !$0.expired && !$0.hidden } }

    // MARK: AI assistant

    func aiContext() -> String? {
        guard settings.aiIncludeData else { return nil }
        return AIContext.build(className: student?.className ?? "", grades: grades.value, homework: homework.value ?? [],
                               lessons: weeks[Date().monday]?.value ?? [], life: life.value)
    }

    func newConversation() { aiTask?.cancel(); aiTask = nil; conversation = nil }
    func openConversation(_ c: Conversation) { aiTask?.cancel(); aiTask = nil; conversation = c }
    func deleteConversation(_ c: Conversation) {
        ConversationStore(suffix: suffix).delete(c.id)
        conversations = ConversationStore(suffix: suffix).list()
        if conversation?.id == c.id { conversation = nil }
    }

    func send(_ text: String, display: String = "") {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.isEmpty, aiTask == nil else { return }
        let now = Date().timeIntervalSince1970 * 1000
        var c = conversation ?? Conversation(id: now, title: String((display.nonEmpty ?? t).prefix(60)), updated: now, messages: [], withData: settings.aiIncludeData)
        c.messages.append(AIMessage(id: now, role: "user", text: t, display: display))
        c.messages.append(AIMessage(id: now + 1, role: "assistant", text: "", streaming: true))
        conversation = c
        let turns = [ChatTurn(role: "system", content: AIContext.systemPrompt(c.withData ? aiContext() : nil))]
            + c.messages.dropLast().filter { $0.error == nil }.map { ChatTurn(role: $0.role, content: $0.text) }
        let url = settings.aiURL, thinking = settings.aiThinking
        aiTask = Task { [weak self] in
            var raw = "", reasoning = ""
            do {
                for try await d in AIClient.stream(url, turns, thinking: thinking) {
                    raw += d.content; reasoning += d.reasoning
                    let split = splitThinking(raw)
                    self?.updateLast { $0.text = split.answer; $0.thinking = reasoning + split.thinking }
                }
                self?.updateLast { $0.streaming = false; if $0.text.isEmpty { $0.error = "Réponse vide du serveur IA." } }
            } catch {
                self?.updateLast { $0.streaming = false; $0.error = "Impossible de joindre l'IA : \(error.localizedDescription)" }
            }
            self?.finishAI()
        }
    }

    private func updateLast(_ f: (inout AIMessage) -> Void) {
        guard var c = conversation, !c.messages.isEmpty else { return }
        f(&c.messages[c.messages.count - 1])
        conversation = c
    }

    private func finishAI() {
        aiTask = nil
        updateLast { $0.streaming = false }
        guard var c = conversation else { return }
        c.updated = Date().timeIntervalSince1970 * 1000
        conversation = c
        ConversationStore(suffix: suffix).save(c)
        conversations = ConversationStore(suffix: suffix).list()
    }

    func stopAI() {
        aiTask?.cancel(); aiTask = nil
        updateLast { $0.streaming = false }
        if let c = conversation { ConversationStore(suffix: suffix).save(c); conversations = ConversationStore(suffix: suffix).list() }
    }

    // MARK: Parcoursup

    func toggleFavorite(_ f: Parcoursup.Formation) { Parcoursup.toggleFavorite(suffix, f); psupFavorites = Parcoursup.favorites(suffix) }
    func isFavorite(_ f: Parcoursup.Formation) -> Bool { psupFavorites.contains(f) }

    var currentAverage: Double? { Averages.current(grades.value)?.general }
    var guessedSpecialties: [String] {
        guard let g = grades.value, let p = Averages.currentPeriod(g) else { return [] }
        return Parcoursup.guessSpecialties(p.subjects.map(\.name))
    }

    /// Anonymised student dossier for the AI: class, averages by subject, Parcoursup profile.
    func dossier() -> String {
        let p = Parcoursup.profile(suffix)
        var s = "Classe : \(student?.className ?? "?"). \(p.bac.label)."
        if !p.specialties.isEmpty { s += " Spécialités : \(p.specialties.joined(separator: ", "))." }
        if !p.options.isEmpty { s += " Options : \(p.options)." }
        if !p.academy.isEmpty { s += " Académie : \(p.academy)." }
        if p.scholarship { s += " Boursier." }
        if let g = grades.value, let per = Averages.currentPeriod(g) {
            let subs = Averages.buildSubjects(per, g.grades)
            s += "\nMoyenne générale (\(per.name)) : \(fmt(per.officialGeneral ?? Averages.generalOf(subs)))/20, classe \(fmt(per.classGeneral)).\n"
            s += subs.map { "- \($0.name) : \(fmt($0.shownAvg)) (classe \(fmt($0.classAvg)), coef \(fmt($0.coef)))" + ($0.appreciation.isEmpty ? "" : " — appréciation : \($0.appreciation.prefix(200))") }.joined(separator: "\n")
            if !per.generalAppreciation.isEmpty { s += "\nAppréciation générale : \(per.generalAppreciation.prefix(400))" }
        }
        return s
    }

    func runPsup(_ key: String, system: String, prompt: String) {
        psupTasks[key]?.cancel()
        psupRuns[key] = AIRun(text: "", running: true)
        let url = settings.aiURL, sx = suffix
        psupTasks[key] = Task { [weak self] in
            var raw = ""
            do {
                for try await d in AIClient.stream(url, [ChatTurn(role: "system", content: system), ChatTurn(role: "user", content: prompt)], thinking: false) {
                    raw += d.content
                    self?.psupRuns[key]?.text = splitThinking(raw).answer
                }
                let final = splitThinking(raw).answer
                self?.psupRuns[key] = AIRun(text: final, running: false, error: final.isEmpty ? "Réponse vide du serveur IA." : nil)
                if !final.isEmpty { Parcoursup.saveAnalysis(sx, key, final) }
            } catch {
                self?.psupRuns[key] = AIRun(text: splitThinking(raw).answer, running: false, error: "Impossible de joindre l'IA : \(error.localizedDescription)")
            }
            self?.psupTasks[key] = nil
        }
    }

    func stopPsup(_ key: String) { psupTasks[key]?.cancel(); psupTasks[key] = nil; psupRuns[key]?.running = false }

    func psupRun(_ key: String) -> AIRun? {
        if let r = psupRuns[key] { return r }
        return Parcoursup.analysis(suffix, key).map { AIRun(text: $0) }
    }

    static let psupSystem = """
    Tu es un conseiller d'orientation expert de Parcoursup, bienveillant et honnête, qui s'adresse à un lycéen en le tutoyant.
    Tu t'appuies UNIQUEMENT sur les données fournies (statistiques officielles Open Data Parcoursup et dossier scolaire anonymisé).
    Règles : présente toujours tes estimations comme indicatives (jamais une probabilité garantie), explique ton raisonnement, signale les données manquantes,
    rappelle que les bulletins, appréciations, le projet de formation motivé et les attendus locaux comptent aussi. Réponds en Markdown clair (## titres, listes, **gras**), sans LaTeX.
    """

    func analyzeFormation(_ f: Parcoursup.Formation, history: [Parcoursup.YearStat], specs: [Parcoursup.SpecialtyStat]) {
        let p = Parcoursup.profile(suffix)
        let est = Parcoursup.estimate(f, average: currentAverage, profile: p)
        let prompt = """
        Analyse mes chances pour cette formation et conseille-moi.

        # Données de la formation
        \(Parcoursup.describe(f, history: history, specs: specs, mySpecs: p.specialties))
        # Estimation calculée par l'application
        Niveau : \(est.level.label) (mention visée d'après la moyenne : \(est.mentionBand)). \(est.reasons.joined(separator: " "))

        # Mon dossier (anonymisé)
        \(dossier())

        Structure : ## En bref (2-3 phrases), ## Points forts de ton dossier, ## Points à renforcer, ## Ce que regardent les admissions, ## Conseils concrets (lettre de motivation, notes à remonter, alternatives proches).
        """
        runPsup("f_\(f.code)", system: Self.psupSystem, prompt: prompt)
    }

    func buildWishList(interests: String) {
        let p = Parcoursup.profile(suffix)
        let favs = psupFavorites.map { f -> String in
            let e = Parcoursup.estimate(f, average: currentAverage, profile: p)
            return "- \(f.name) — \(f.school), \(f.city) : accès \(f.accessRate.map(String.init) ?? "?") %, \(f.selective ? "sélective" : "non sélective"), estimation \(e.level.label)"
        }.joined(separator: "\n")
        let prompt = """
        Aide-moi à construire une liste de vœux Parcoursup équilibrée.

        # Mon dossier (anonymisé)
        \(dossier())

        # Mes centres d'intérêt / projet
        \(interests.isEmpty ? "Non précisé." : interests)

        # Formations déjà dans mes favoris
        \(favs.isEmpty ? "Aucune." : favs)

        Structure : ## Analyse de mon profil, ## Équilibre de ma liste (sécurisés / réalistes / ambitieux), ## Types de formations à envisager (avec pourquoi), ## Points de vigilance, ## Prochaines étapes (calendrier Parcoursup, journées portes ouvertes, lettre de motivation).
        """
        runPsup("wishlist", system: Self.psupSystem, prompt: prompt)
    }

    // MARK: Watch

    func watchPayload() -> WatchPayload? {
        guard let s = student else { return nil }
        var p = WatchPayload.empty
        p.className = s.className
        if let g = grades.value, let per = Averages.currentPeriod(g) {
            let subs = Averages.buildSubjects(per, g.grades)
            p.subjects = subs.compactMap { x in x.shownAvg.map { WatchPayload.Subject(name: x.name, code: x.code, avg: $0, classAvg: x.classAvg) } }
            p.grades = (per.annual ? g.grades : g.grades.filter { $0.periodCode == per.code })
                .sorted { ($0.date ?? .distantPast) > ($1.date ?? .distantPast) }.prefix(60)
                .map { WatchPayload.Grade(id: $0.id, subject: $0.subjectName, code: $0.subjectCode, value: $0.display, outOf: $0.outOf, on20: $0.on20,
                                          title: $0.title, date: $0.date, classAvg: $0.classAvg, coef: $0.coef) }
        }
        p.homework = (homework.value ?? []).filter { $0.due >= Date().startOfDay }.prefix(15).map {
            WatchPayload.Homework(id: $0.id, subject: $0.subject, code: $0.subjectCode, due: $0.due, text: String(stripHTML($0.html).prefix(600)), test: $0.isTest, done: $0.done)
        }
        p.messages = (messages.value ?? []).prefix(10).map { WatchPayload.Message(id: $0.id, from: $0.from, subject: $0.subject, date: $0.date, read: $0.read) }
        if let l = life.value {
            p.absences = l.absences.count; p.unjustified = l.absences.filter { !$0.justified }.count
            p.delays = l.delays.count; p.sanctions = l.sanctions.filter { !$0.positive }.count
        }
        return p
    }
}
