import Foundation
import UserNotifications
import BackgroundTasks
import WidgetKit
#if canImport(ActivityKit)
import ActivityKit
#endif

// MARK: - Notifications

enum Notifier {
    static func requestPermission() async -> Bool {
        (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])) ?? false
    }

    static func post(_ id: String, _ title: String, _ body: String, route: String, thread: String) {
        let c = UNMutableNotificationContent()
        c.title = title; c.body = body; c.sound = .default
        c.threadIdentifier = thread
        c.userInfo = ["route": route]
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: id, content: c, trigger: nil))
    }
}

/// Background refresh: silent login, fresh data compared with the cache, notifications for anything new.
enum BackgroundRefresh {
    static let id = "fr.ardoise.app.refresh"

    static func register() {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: id, using: nil) { task in
            schedule()
            let work = Task { await run(); task.setTaskCompleted(success: true) }
            task.expirationHandler = { work.cancel() }
        }
    }

    static func schedule() {
        let r = BGAppRefreshTaskRequest(identifier: id)
        r.earliestBeginDate = Date(timeIntervalSinceNow: 30 * 60)
        try? BGTaskScheduler.shared.submit(r)
    }

    static func run() async {
        let repo = Repository()
        let s = repo.settingsStore.load()
        guard repo.hasSavedLogin else { return }
        guard case .loggedIn(let account, let offline)? = try? await repo.autoLogin(), !offline else { return }
        let multi = account.students.count > 1
        if s.notifEnabled {
            for st in account.students {
                let who = multi ? "\(st.firstName) · " : ""
                if s.notifGrades { await grades(repo, st, who) }
                if s.notifHomework { await homework(repo, st, who) }
                if s.notifMessages { await messages(repo, st, who) }
                if s.notifSchoolLife { await schoolLife(repo, st, who) }
                if s.notifTimetable { await timetable(repo, st, who) }
            }
        }
        let st = account.students.indices.contains(s.selectedStudent) ? account.students[s.selectedStudent] : account.students.first
        if let st { await LiveLesson.refresh(repo: repo, account: account, student: st, settings: s) }
    }

    private static func grades(_ repo: Repository, _ st: Student, _ who: String) async {
        guard let old = repo.cached("grades_\(st.id)").map(GradesData.parse) else { _ = try? await repo.grades(st); return }
        guard let fresh = try? await repo.grades(st), !fresh.fromCache else { return }
        let known = Set(old.grades.map(\.id))
        let added = fresh.data.grades.filter { !known.contains($0.id) }
        if added.count > 4 {
            Notifier.post("grades_\(st.id)_\(Date().timeIntervalSince1970)", "\(who)\(added.count) nouvelles notes",
                          added.map { "\($0.subjectName.cap) \($0.display)/\(fmt($0.outOf))" }.joined(separator: ", "), route: "grades", thread: "grades")
        } else {
            for g in added {
                Notifier.post("grade_\(g.id)", "\(who)Nouvelle note en \(g.subjectName.cap)",
                              "\(g.display)/\(fmt(g.outOf)) — \(g.title)\(g.classAvg.map { " · classe \(fmt($0))" } ?? "")", route: "grades", thread: "grades")
            }
        }
    }

    private static func homework(_ repo: Repository, _ st: Student, _ who: String) async {
        guard let old = repo.cached("hw_\(st.id)").map(Homework.parseList) else { _ = try? await repo.homework(st, details: false); return }
        guard let fresh = try? await repo.homework(st, details: false), !fresh.fromCache else { return }
        let known = Set(old.map(\.id))
        let added = fresh.data.filter { !known.contains($0.id) && !$0.done }
        guard let first = added.first else { return }
        let tests = added.filter(\.isTest)
        let title = !tests.isEmpty ? "\(who)Contrôle prévu en \(tests[0].subject.lowercased())"
            : added.count == 1 ? "\(who)Nouveau devoir en \(first.subject.lowercased())" : "\(who)\(added.count) nouveaux devoirs"
        Notifier.post("hw_\(st.id)_\(first.id)", title,
                      added.map { "• \($0.subject.cap) — pour \(dayLabel($0.due))\($0.isTest ? " (contrôle)" : "")" }.joined(separator: "\n"), route: "homework", thread: "homework")
    }

    private static func messages(_ repo: Repository, _ st: Student, _ who: String) async {
        guard let old = repo.cached("msg_\(st.id)").map(MessageItem.parseList) else { _ = try? await repo.messages(st); return }
        guard let fresh = try? await repo.messages(st), !fresh.fromCache else { return }
        let known = Set(old.map(\.id))
        for m in fresh.data.filter({ !known.contains($0.id) && !$0.read }).prefix(5) {
            Notifier.post("msg_\(m.id)", "\(who)\(m.from)", m.subject, route: "msg:\(m.id)", thread: "messages")
        }
    }

    private static func schoolLife(_ repo: Repository, _ st: Student, _ who: String) async {
        guard let old = repo.cached("vs_\(st.id)").map(SchoolLife.parse) else { _ = try? await repo.schoolLife(st); return }
        guard let fresh = try? await repo.schoolLife(st), !fresh.fromCache else { return }
        let knownE = Set(old.events.map { $0.kind + $0.id }), knownS = Set(old.sanctions.map(\.id))
        for e in fresh.data.events.filter({ !knownE.contains($0.kind + $0.id) }).prefix(3) {
            let late = e.kind.lowercased() == "retard"
            Notifier.post("vs_\(e.kind)\(e.id)", "\(who)\(late ? "Retard enregistré" : "Absence enregistrée")",
                          [e.display, e.reason].filter { !$0.isEmpty }.joined(separator: " · "), route: "life", thread: "life")
        }
        for s in fresh.data.sanctions.filter({ !knownS.contains($0.id) }).prefix(3) {
            Notifier.post("sc_\(s.id)", "\(who)\(s.positive ? "Encouragement" : (s.kind.nonEmpty ?? "Sanction"))",
                          [s.label, s.reason].filter { !$0.isEmpty }.joined(separator: " · "), route: "life", thread: "life")
        }
    }

    private static func timetable(_ repo: Repository, _ st: Student, _ who: String) async {
        let monday = Date().monday
        for m in [monday, monday.adding(days: 7)] {
            let old = repo.cachedTimetable(st, monday: m)
            guard let fresh = try? await repo.timetable(st, monday: m), let old, !fresh.fromCache else { continue }
            let was = Set(old.filter(\.cancelled).map(\.id))
            for l in fresh.data.filter({ $0.cancelled && !was.contains($0.id) && $0.start > Date() }).prefix(4) {
                Notifier.post("tt_\(l.id)_\(l.start.timeIntervalSince1970)", "\(who)Cours annulé : \(l.subject.cap)",
                              "\(dayLabel(l.start).capFirst) de \(l.start.hm) à \(l.end.hm)", route: "agenda", thread: "agenda")
            }
        }
    }
}

private let longDayFmt: DateFormatter = { let f = DateFormatter(); f.locale = Locale(identifier: "fr_FR"); f.dateFormat = "EEEE d MMMM"; return f }()

func dayLabel(_ d: Date) -> String {
    if calendar.isDateInToday(d) { return "aujourd'hui" }
    if calendar.isDateInTomorrow(d) { return "demain" }
    return "le " + longDayFmt.string(from: d)
}

// MARK: - Live lesson: widgets snapshot + Live Activity

enum LiveLesson {
    /// Lessons of this week and the next, from the cache (fetching if needed).
    static func lessons(_ repo: Repository, _ st: Student, fetch: Bool) async -> [Lesson] {
        let monday = Date().monday
        var out: [Lesson] = []
        for m in [monday, monday.adding(days: 7)] {
            if fetch, let f = try? await repo.timetable(st, monday: m) { out += f.data }
            else { out += repo.cachedTimetable(st, monday: m) ?? [] }
        }
        return out
    }

    @MainActor
    static func refresh(repo: Repository, account: Account, student st: Student, settings: AppSettings, lessons given: [Lesson]? = nil) async {
        let lessons: [Lesson]
        if let given { lessons = given } else { lessons = await self.lessons(repo, st, fetch: false) }
        let friends = Friends.active(repo.suffix)
        let shared = lessons.filter { $0.end > Date().addingTimeInterval(-3600) }.prefix(80).map { l in
            SharedLesson(subject: l.subject.cap, code: l.subjectCode, room: l.room, teacher: l.teacher, start: l.start, end: l.end,
                         cancelled: l.cancelled, with: Friends.commonWith(l, friends).map(\.name).joined(separator: ", "))
        }
        let grades = repo.cached("grades_\(st.id)").map(GradesData.parse)
        let avg = Averages.current(grades)
        let hw = repo.cached("hw_\(st.id)").map(Homework.parseList) ?? []
        let upcoming = hw.filter { $0.due >= Date().startOfDay && !$0.done }
        let unread = (repo.cached("msg_\(st.id)").map(MessageItem.parseList) ?? []).filter { !$0.read }.count
        let snap = WidgetSnapshot(updated: Date(), student: st.firstName, lessons: Array(shared), average: avg?.general, classAverage: avg?.classGeneral,
                                  period: avg?.period.name ?? "", todo: upcoming.count, tests: upcoming.filter(\.isTest).count, unread: unread, palette: settings.accent)
        SharedStore.save(snap)
        WidgetCenter.shared.reloadAllTimelines()
        WatchSync.shared.push(snap, homework: upcoming, account: account)
        await updateActivity(snap, enabled: settings.liveLesson)
    }

    @MainActor
    static func updateActivity(_ snap: WidgetSnapshot, enabled: Bool) async {
        #if canImport(ActivityKit)
        let now = Date()
        let lesson = snap.current(at: now) ?? snap.next(after: now).flatMap { $0.start.timeIntervalSince(now) < 45 * 60 ? $0 : nil }
        let running = Activity<LessonActivityAttributes>.activities
        guard enabled, ActivityAuthorizationInfo().areActivitiesEnabled, let l = lesson else {
            for a in running { await a.end(nil, dismissalPolicy: .immediate) }
            return
        }
        let next = snap.lessons.filter { !$0.cancelled && $0.start >= l.end }.min { $0.start < $1.start }
        let state = LessonActivityAttributes.ContentState(
            subject: l.subject, emoji: subjectEmoji(l.subject), room: l.room, teacher: l.teacher, start: l.start, end: l.end,
            live: l.start <= now, next: next.map { "\($0.start.hm) · \($0.subject)\($0.room.isEmpty ? "" : " · \($0.room)")" } ?? "", palette: snap.palette)
        let content = ActivityContent(state: state, staleDate: l.end.addingTimeInterval(60))
        if let a = running.first {
            await a.update(content)
            for extra in running.dropFirst() { await extra.end(nil, dismissalPolicy: .immediate) }
        } else {
            _ = try? Activity.request(attributes: LessonActivityAttributes(student: snap.student), content: content, pushType: nil)
        }
        #endif
    }

    @MainActor
    static func endAll() async {
        #if canImport(ActivityKit)
        for a in Activity<LessonActivityAttributes>.activities { await a.end(nil, dismissalPolicy: .immediate) }
        #endif
    }
}
