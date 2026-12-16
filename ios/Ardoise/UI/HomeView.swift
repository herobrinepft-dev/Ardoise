import SwiftUI

struct HomeView: View {
    @Environment(AppModel.self) private var model

    private var greeting: String {
        let h = calendar.component(.hour, from: Date())
        return h < 5 ? "Bonne nuit" : h < 18 ? "Bonjour" : "Bonsoir"
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 18) {
                header
                if model.offline { CacheBadge(time: model.grades.time) }
                TimelineView(.periodic(from: .now, by: 30)) { ctx in NowCard(now: ctx.date) }
                summaryTiles
                upcomingHomework
                recentGrades
                news
            }
            .padding()
            .frame(maxWidth: 760).frame(maxWidth: .infinity)
        }
        .pageBackground()
        .navigationTitle("Accueil")
        .toolbar(.hidden, for: .navigationBar)
        .refreshable { await model.refreshAll() }
    }

    private var header: some View {
        HStack(spacing: 14) {
            VStack(alignment: .leading, spacing: 2) {
                Text(Date().formatted(.dateTime.weekday(.wide).day().month(.wide)).capFirst).font(.subheadline).foregroundStyle(.secondary)
                Text("\(greeting), \(model.student?.firstName.cap ?? "")").font(.largeTitle.bold()).lineLimit(1).minimumScaleFactor(0.7)
            }
            Spacer()
            if let s = model.student {
                NavigationLink { AccountView() } label: { AvatarView(student: s, size: 48) }
            }
        }
        .padding(.top, 8)
    }

    @ViewBuilder private var summaryTiles: some View {
        let avg = Averages.current(model.grades.value)
        let todo = (model.homework.value ?? []).filter { !$0.done && $0.due >= Date().startOfDay }
        let unread = (model.messages.value ?? []).filter { !$0.read }.count
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 12)], spacing: 12) {
            Button { model.tab = .grades } label: {
                StatTile(title: avg?.period.name ?? "Moyenne générale", value: avg?.general.map { fmt($0) } ?? "—", symbol: "chart.line.uptrend.xyaxis", tint: gradeColor(avg?.general))
            }
            Button { model.tab = .homework } label: {
                StatTile(title: todo.filter(\.isTest).isEmpty ? "Devoirs à faire" : "à faire · \(todo.filter(\.isTest).count) contrôle(s)", value: "\(todo.count)", symbol: "checklist", tint: .orange)
            }
            NavigationLink { MessagesView() } label: { StatTile(title: "Messages non lus", value: "\(unread)", symbol: "envelope.fill", tint: .blue) }
            NavigationLink { SchoolLifeView() } label: {
                StatTile(title: "Absences · retards", value: "\(model.life.value?.absences.count ?? 0) · \(model.life.value?.delays.count ?? 0)", symbol: "person.badge.clock", tint: .purple)
            }
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder private var upcomingHomework: some View {
        let list = (model.homework.value ?? []).filter { !$0.done && $0.due >= Date().startOfDay }.prefix(4)
        if !list.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "À faire bientôt", action: "Tout voir") { model.tab = .homework }
                VStack(spacing: 0) {
                    ForEach(Array(list)) { h in
                        HStack(spacing: 12) {
                            SubjectIcon(name: h.subject, code: h.subjectCode, size: 36)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(h.subject.cap).font(.subheadline.weight(.semibold))
                                Text(stripHTML(h.html).nonEmpty ?? "Voir le détail").font(.caption).foregroundStyle(.secondary).lineLimit(1)
                            }
                            Spacer()
                            VStack(alignment: .trailing, spacing: 2) {
                                Text(dayLabel(h.due).capFirst).font(.caption.weight(.semibold))
                                if h.isTest { Text("Contrôle").font(.caption2.bold()).foregroundStyle(.red) }
                            }
                        }
                        .padding(.vertical, 8)
                        if h.id != list.last?.id { Divider().padding(.leading, 48) }
                    }
                }
                .card(padding: 12)
            }
        }
    }

    @ViewBuilder private var recentGrades: some View {
        let g = (model.grades.value?.grades ?? []).sorted { ($0.date ?? .distantPast) > ($1.date ?? .distantPast) }.prefix(5)
        if !g.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Dernières notes", action: "Tout voir") { model.tab = .grades }
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 12) {
                        ForEach(Array(g)) { grade in
                            NavigationLink { GradeDetailView(grade: grade) } label: {
                                VStack(alignment: .leading, spacing: 8) {
                                    HStack { SubjectIcon(name: grade.subjectName, code: grade.subjectCode, size: 30); Spacer(); GradePill(text: "\(grade.display)/\(fmt(grade.outOf))", value: grade.on20) }
                                    Text(grade.subjectName.cap).font(.subheadline.weight(.semibold)).lineLimit(1)
                                    Text(grade.title).font(.caption).foregroundStyle(.secondary).lineLimit(2, reservesSpace: true)
                                }
                                .frame(width: 190).card(padding: 12)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 2)
                }
            }
        }
    }

    @ViewBuilder private var news: some View {
        if let f = model.feed.value, !(f.postits.isEmpty && f.timeline.isEmpty) {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Actualités")
                ForEach(f.postits) { p in
                    VStack(alignment: .leading, spacing: 6) {
                        Label(p.author.nonEmpty ?? "Établissement", systemImage: "pin.fill").font(.caption.weight(.semibold)).foregroundStyle(.tint)
                        HTMLText(html: p.html).font(.subheadline)
                    }
                    .card(padding: 14)
                }
                ForEach(f.timeline.prefix(6)) { t in
                    HStack(alignment: .top, spacing: 12) {
                        Image(systemName: "bell.badge").foregroundStyle(.tint)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(t.title).font(.subheadline.weight(.semibold))
                            if !t.subtitle.isEmpty { Text(t.subtitle).font(.caption).foregroundStyle(.secondary) }
                        }
                        Spacer()
                        if let d = t.date { Text(shortDay.string(from: d)).font(.caption).foregroundStyle(.secondary) }
                    }
                    .card(padding: 12)
                }
            }
        }
    }
}

/// Current or next lesson, with a live countdown (same information as the Live Activity).
struct NowCard: View {
    @Environment(AppModel.self) private var model
    let now: Date

    var body: some View {
        let lessons = model.lessonsAround.filter { !$0.cancelled }
        let current = lessons.first { $0.start <= now && now < $0.end }
        let next = lessons.first { $0.start > now }
        if let l = current ?? next {
            let friends = Friends.commonWith(l, model.activeFriends)
            let tint = subjectColor(l.subjectCode, l.color)
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Label(current != nil ? "EN COURS" : (calendar.isDateInToday(l.start) ? "PROCHAIN COURS" : dayLabel(l.start).uppercased()),
                          systemImage: current != nil ? "dot.radiowaves.left.and.right" : "clock")
                        .font(.caption.weight(.bold)).foregroundStyle(tint)
                    Spacer()
                    Text("\(l.start.hm) – \(l.end.hm)").font(.caption.monospacedDigit()).foregroundStyle(.secondary)
                }
                HStack(spacing: 14) {
                    SubjectIcon(name: l.subject, code: l.subjectCode, color: l.color, size: 52)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(l.subject.cap).font(.title3.bold()).lineLimit(1)
                        Text([l.room.isEmpty ? nil : "Salle \(l.room)", l.teacher.nonEmpty].compactMap { $0 }.joined(separator: " · "))
                            .font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                    }
                    Spacer()
                    VStack(alignment: .trailing) {
                        Text(timerInterval: now...(current != nil ? l.end : l.start), countsDown: true)
                            .font(.title2.bold().monospacedDigit()).multilineTextAlignment(.trailing).frame(maxWidth: 110, alignment: .trailing)
                        Text(current != nil ? "restantes" : "avant le début").font(.caption2).foregroundStyle(.secondary)
                    }
                }
                if current != nil {
                    ProgressView(timerInterval: l.start...l.end, countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }.tint(tint)
                }
                if !friends.isEmpty {
                    Label("Avec \(friends.map(\.name).joined(separator: ", "))", systemImage: "person.2.fill").font(.caption.weight(.semibold)).foregroundStyle(.tint)
                }
            }
            .card()
        }
    }
}
