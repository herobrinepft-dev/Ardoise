import SwiftUI
import WatchConnectivity

@main
struct ArdoiseWatchApp: App {
    @State private var model = WatchModel()
    var body: some Scene {
        WindowGroup {
            WatchRoot().environment(model).tint(Palettes.color(model.payload.snapshot.palette))
        }
    }
}

@Observable
final class WatchModel: NSObject, WCSessionDelegate {
    var payload: WatchPayload = .empty
    var reachable = false

    override init() {
        super.init()
        if let d = UserDefaults.standard.data(forKey: "payload"), let p = WatchPayload.decode(d) { payload = p }
        if WCSession.isSupported() { WCSession.default.delegate = self; WCSession.default.activate() }
    }

    private func apply(_ ctx: [String: Any]) {
        guard let d = ctx["payload"] as? Data, let p = WatchPayload.decode(d) else { return }
        UserDefaults.standard.set(d, forKey: "payload")
        DispatchQueue.main.async { self.payload = p }
    }

    func refresh() { send(["action": "refresh"]) }

    func setDone(_ h: WatchPayload.Homework, _ done: Bool) {
        if let i = payload.homework.firstIndex(of: h) { payload.homework[i].done = done }
        send(["action": "hwdone", "id": h.id, "done": done])
    }

    private func send(_ m: [String: Any]) {
        let s = WCSession.default
        if s.isReachable { s.sendMessage(m, replyHandler: nil) { _ in s.transferUserInfo(m) } } else { s.transferUserInfo(m) }
    }

    func session(_ session: WCSession, activationDidCompleteWith activationState: WCSessionActivationState, error: Error?) {
        apply(session.receivedApplicationContext)
        DispatchQueue.main.async { self.reachable = session.isReachable }
    }
    func session(_ session: WCSession, didReceiveApplicationContext applicationContext: [String: Any]) { apply(applicationContext) }
    func sessionReachabilityDidChange(_ session: WCSession) { DispatchQueue.main.async { self.reachable = session.isReachable } }
}

func wfmt(_ v: Double?) -> String {
    guard let v else { return "—" }
    var s = String(format: "%.2f", v).replacingOccurrences(of: ".", with: ",")
    while s.hasSuffix("0") { s.removeLast() }
    if s.hasSuffix(",") { s.removeLast() }
    return s
}

func wGradeColor(_ v: Double?) -> Color {
    guard let v else { return .secondary }
    return v >= 16 ? .green : v >= 13 ? .teal : v >= 10 ? .orange : .red
}

struct WatchRoot: View {
    @Environment(WatchModel.self) private var model

    var body: some View {
        NavigationStack {
            List {
                if model.payload.snapshot.updated == .distantPast {
                    VStack(alignment: .leading, spacing: 6) {
                        Image(systemName: "iphone.and.arrow.forward").font(.title2).foregroundStyle(.tint)
                        Text("Ouvre Ardoise sur ton iPhone pour synchroniser la montre.").font(.footnote)
                    }
                }
                TimelineView(.periodic(from: .now, by: 30)) { ctx in NowRow(now: ctx.date) }
                NavigationLink { WatchGrades() } label: {
                    HStack {
                        Label("Moyenne", systemImage: "chart.bar.fill")
                        Spacer()
                        Text(wfmt(model.payload.snapshot.average)).bold().foregroundStyle(wGradeColor(model.payload.snapshot.average))
                    }
                }
                NavigationLink { WatchAgenda() } label: { Label("Agenda", systemImage: "calendar") }
                NavigationLink { WatchHomework() } label: {
                    HStack { Label("Devoirs", systemImage: "checklist"); Spacer(); Text("\(model.payload.homework.filter { !$0.done }.count)").foregroundStyle(.secondary) }
                }
                NavigationLink { WatchMessages() } label: {
                    HStack { Label("Messages", systemImage: "envelope.fill"); Spacer(); if model.payload.snapshot.unread > 0 { Text("\(model.payload.snapshot.unread)").foregroundStyle(.tint) } }
                }
                NavigationLink { WatchLife() } label: { Label("Vie scolaire", systemImage: "person.badge.clock") }
                Button { model.refresh() } label: { Label("Actualiser", systemImage: "arrow.clockwise") }
                if model.payload.snapshot.updated != .distantPast {
                    Text("Mis à jour \(model.payload.snapshot.updated.formatted(.relative(presentation: .named)))").font(.footnote).foregroundStyle(.secondary)
                }
            }
            .navigationTitle(model.payload.snapshot.student.isEmpty ? "Ardoise" : model.payload.snapshot.student)
        }
    }
}

struct NowRow: View {
    @Environment(WatchModel.self) private var model
    let now: Date
    var body: some View {
        let s = model.payload.snapshot
        if let l = s.current(at: now) ?? s.next(after: now) {
            let live = l.start <= now
            VStack(alignment: .leading, spacing: 4) {
                Text(live ? "EN COURS" : Calendar.current.isDateInToday(l.start) ? "PROCHAIN" : l.start.formatted(.dateTime.weekday(.wide)).uppercased())
                    .font(.caption2.weight(.heavy)).foregroundStyle(.tint)
                Text("\(subjectEmoji(l.subject)) \(l.subject)").font(.headline).lineLimit(2)
                Text([l.room.isEmpty ? nil : l.room, "\(l.start.hm)–\(l.end.hm)"].compactMap { $0 }.joined(separator: " · ")).font(.caption2).foregroundStyle(.secondary)
                if live {
                    Text(timerInterval: safeRange(now, l.end), countsDown: true).font(.title3.bold().monospacedDigit())
                    ProgressView(timerInterval: safeRange(l.start, l.end), countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }
                }
                if !l.with.isEmpty { Label("Avec \(l.with)", systemImage: "person.2.fill").font(.caption2).foregroundStyle(.tint) }
            }
            .padding(.vertical, 4)
        }
    }
}

struct WatchGrades: View {
    @Environment(WatchModel.self) private var model
    var body: some View {
        List {
            Section {
                VStack(alignment: .leading) {
                    Text(wfmt(model.payload.snapshot.average)).font(.system(size: 36, weight: .bold, design: .rounded)).foregroundStyle(wGradeColor(model.payload.snapshot.average))
                    if let c = model.payload.snapshot.classAverage { Text("Classe \(wfmt(c))").font(.caption).foregroundStyle(.secondary) }
                    Text(model.payload.snapshot.period).font(.caption2).foregroundStyle(.secondary)
                }
            }
            Section("Matières") {
                ForEach(model.payload.subjects) { s in
                    NavigationLink {
                        List(model.payload.grades.filter { $0.code == s.code }) { g in
                            VStack(alignment: .leading) {
                                HStack { Text("\(g.value)/\(wfmt(g.outOf))").bold().foregroundStyle(wGradeColor(g.on20)); Spacer(); if let d = g.date { Text(d.formatted(.dateTime.day().month())).font(.caption2) } }
                                Text(g.title).font(.caption2).foregroundStyle(.secondary)
                            }
                        }.navigationTitle(s.name.cap)
                    } label: {
                        HStack { Text(s.name.cap).lineLimit(1); Spacer(); Text(wfmt(s.avg)).bold().foregroundStyle(wGradeColor(s.avg)) }
                    }
                }
            }
            Section("Récentes") {
                ForEach(model.payload.grades.prefix(10)) { g in
                    HStack { VStack(alignment: .leading) { Text(g.subject.cap).font(.caption).lineLimit(1); Text(g.title).font(.caption2).foregroundStyle(.secondary).lineLimit(1) }
                        Spacer(); Text(g.value).bold().foregroundStyle(wGradeColor(g.on20)) }
                }
            }
        }
        .navigationTitle("Notes")
    }
}

struct WatchAgenda: View {
    @Environment(WatchModel.self) private var model
    var body: some View {
        let byDay = Dictionary(grouping: model.payload.snapshot.lessons.filter { $0.end > Date() }) { Calendar.current.startOfDay(for: $0.start) }
        List {
            if byDay.isEmpty { Text("Aucun cours à venir.").foregroundStyle(.secondary) }
            ForEach(byDay.keys.sorted().prefix(7), id: \.self) { d in
                Section(d.formatted(.dateTime.weekday(.wide).day().month()).cap) {
                    ForEach(byDay[d]!) { l in
                        VStack(alignment: .leading, spacing: 2) {
                            Text("\(subjectEmoji(l.subject)) \(l.subject)").font(.footnote.weight(.semibold)).strikethrough(l.cancelled).lineLimit(1)
                            Text([ "\(l.start.hm)–\(l.end.hm)", l.room.isEmpty ? nil : l.room].compactMap { $0 }.joined(separator: " · ")).font(.caption2).foregroundStyle(.secondary)
                            if l.cancelled { Text("Annulé").font(.caption2.bold()).foregroundStyle(.red) }
                            if !l.with.isEmpty { Text("👥 \(l.with)").font(.caption2).foregroundStyle(.tint) }
                        }
                    }
                }
            }
        }
        .navigationTitle("Agenda")
    }
}

struct WatchHomework: View {
    @Environment(WatchModel.self) private var model
    var body: some View {
        List {
            if model.payload.homework.isEmpty { Text("Aucun devoir 🎉").foregroundStyle(.secondary) }
            ForEach(model.payload.homework) { h in
                NavigationLink {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 8) {
                            Text(h.subject.cap).font(.headline)
                            Text("Pour le \(h.due.formatted(.dateTime.weekday(.wide).day().month()))").font(.caption).foregroundStyle(.secondary)
                            if h.test { Text("Contrôle").font(.caption.bold()).foregroundStyle(.red) }
                            Text(h.text.isEmpty ? "Pas de détail." : h.text).font(.footnote)
                            Button(h.done ? "Marquer à faire" : "Marquer fait") { model.setDone(h, !h.done) }.tint(h.done ? .gray : .green)
                        }
                    }.navigationTitle("Devoir")
                } label: {
                    HStack {
                        Image(systemName: h.done ? "checkmark.circle.fill" : "circle").foregroundStyle(h.done ? .green : .secondary)
                        VStack(alignment: .leading) {
                            Text(h.subject.cap).font(.footnote.weight(.semibold)).lineLimit(1)
                            Text(h.due.formatted(.dateTime.weekday(.abbreviated).day()) + (h.test ? " · contrôle" : "")).font(.caption2).foregroundStyle(h.test ? .red : .secondary)
                        }
                    }
                }
            }
        }
        .navigationTitle("Devoirs")
    }
}

struct WatchMessages: View {
    @Environment(WatchModel.self) private var model
    var body: some View {
        List(model.payload.messages) { m in
            VStack(alignment: .leading, spacing: 2) {
                Text(m.from).font(.footnote.weight(m.read ? .regular : .bold)).lineLimit(1)
                Text(m.subject).font(.caption2).foregroundStyle(.secondary).lineLimit(2)
            }
        }
        .navigationTitle("Messages")
    }
}

struct WatchLife: View {
    @Environment(WatchModel.self) private var model
    var body: some View {
        let p = model.payload
        List {
            LabeledContent("Absences", value: "\(p.absences)")
            LabeledContent("Non justifiées", value: "\(p.unjustified)")
            LabeledContent("Retards", value: "\(p.delays)")
            LabeledContent("Sanctions", value: "\(p.sanctions)")
        }
        .navigationTitle("Vie scolaire")
    }
}
