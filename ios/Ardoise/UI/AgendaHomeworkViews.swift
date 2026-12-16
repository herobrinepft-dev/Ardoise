import SwiftUI

// MARK: - Agenda

struct AgendaView: View {
    @Environment(AppModel.self) private var model
    @State private var day = Date().startOfDay

    private var monday: Date { day.monday }
    private var days: [Date] { (0..<7).map { monday.adding(days: $0) } }

    var body: some View {
        let state = model.weeks[monday]
        let lessons = (state?.value ?? []).filter { calendar.isDate($0.start, inSameDayAs: day) }
        VStack(spacing: 0) {
            weekStrip
            ScrollView {
                LazyVStack(spacing: 10) {
                    if let e = state?.error, state?.value == nil { ErrorBanner(text: e) { Task { await model.loadWeek(monday) } } }
                    if state?.fromCache == true { CacheBadge(time: state?.time) }
                    if lessons.isEmpty {
                        if state?.loading == true { ProgressView().padding(40) }
                        else { EmptyState(symbol: "sun.max", title: "Pas de cours", message: "Aucun cours prévu \(dayLabel(day)).") }
                    }
                    ForEach(Array(lessons.enumerated()), id: \.element.id) { i, l in
                        if i > 0, l.start.timeIntervalSince(lessons[i - 1].end) >= 15 * 60 {
                            let gap = Int(l.start.timeIntervalSince(lessons[i - 1].end) / 60)
                            Label(gap >= 60 ? "Pause de \(gap / 60) h\(gap % 60 > 0 ? String(format: "%02d", gap % 60) : "")" : "Pause de \(gap) min", systemImage: "cup.and.saucer")
                                .font(.caption).foregroundStyle(.secondary).frame(maxWidth: .infinity)
                        }
                        LessonCard(lesson: l)
                    }
                }
                .padding().frame(maxWidth: 760).frame(maxWidth: .infinity)
            }
            .refreshable { await model.loadWeek(monday) }
        }
        .pageBackground()
        .navigationTitle(day.formatted(.dateTime.month(.wide).year()).capFirst)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                if !calendar.isDateInToday(day) { Button("Aujourd'hui") { withAnimation { day = Date().startOfDay } } }
            }
        }
        .task(id: monday) { if model.weeks[monday]?.value == nil { await model.loadWeek(monday) } }
        .gesture(DragGesture(minimumDistance: 40).onEnded { v in
            guard abs(v.translation.width) > abs(v.translation.height) else { return }
            withAnimation { day = day.adding(days: v.translation.width < 0 ? 1 : -1) }
        })
    }

    private var weekStrip: some View {
        HStack(spacing: 4) {
            Button { withAnimation { day = day.adding(days: -7) } } label: { Image(systemName: "chevron.left") }.padding(.horizontal, 6)
            ForEach(days, id: \.self) { d in
                let sel = calendar.isDate(d, inSameDayAs: day)
                let has = (model.weeks[monday]?.value ?? []).contains { calendar.isDate($0.start, inSameDayAs: d) && !$0.cancelled }
                Button { withAnimation(.snappy) { day = d } } label: {
                    VStack(spacing: 4) {
                        Text(d.formatted(.dateTime.weekday(.abbreviated)).prefix(3).capitalized).font(.caption2.weight(.semibold))
                        Text(d.formatted(.dateTime.day())).font(.callout.weight(.bold).monospacedDigit())
                        Circle().fill(has ? (sel ? Color.white : model.accent) : .clear).frame(width: 4, height: 4)
                    }
                    .frame(maxWidth: .infinity).padding(.vertical, 8)
                    .foregroundStyle(sel ? .white : calendar.isDateInToday(d) ? model.accent : .primary)
                    .background(sel ? model.accent : .clear, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
                .buttonStyle(.plain)
            }
            Button { withAnimation { day = day.adding(days: 7) } } label: { Image(systemName: "chevron.right") }.padding(.horizontal, 6)
        }
        .padding(.horizontal, 6).padding(.vertical, 8)
        .background(.bar)
    }
}

struct LessonCard: View {
    @Environment(AppModel.self) private var model
    let lesson: Lesson
    var body: some View {
        let tint = subjectColor(lesson.subjectCode, lesson.color)
        let friends = Friends.commonWith(lesson, model.activeFriends)
        let now = Date()
        let live = lesson.start <= now && now < lesson.end && !lesson.cancelled
        HStack(alignment: .top, spacing: 12) {
            VStack(alignment: .trailing, spacing: 2) {
                Text(lesson.start.hm).font(.subheadline.weight(.bold).monospacedDigit())
                Text(lesson.end.hm).font(.caption.monospacedDigit()).foregroundStyle(.secondary)
            }
            .frame(width: 48, alignment: .trailing)
            RoundedRectangle(cornerRadius: 2).fill(tint).frame(width: 4)
            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Text(lesson.subject.cap).font(.headline).strikethrough(lesson.cancelled).lineLimit(1)
                    Spacer()
                    if lesson.cancelled { Tag(text: "Annulé", color: .red) }
                    else if lesson.modified { Tag(text: "Modifié", color: .orange) }
                    else if live { Tag(text: "En cours", color: tint) }
                }
                if !lesson.room.isEmpty || !lesson.teacher.isEmpty {
                    Text([lesson.room.isEmpty ? nil : "Salle \(lesson.room)", lesson.teacher.nonEmpty].compactMap { $0 }.joined(separator: " · "))
                        .font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                }
                if lesson.hasHomework { Label("Devoir à faire", systemImage: "book.closed").font(.caption).foregroundStyle(.orange) }
                if !friends.isEmpty { Label("Avec \(friends.map(\.name).joined(separator: ", "))", systemImage: "person.2.fill").font(.caption.weight(.semibold)).foregroundStyle(.tint) }
                if live { ProgressView(timerInterval: lesson.start...lesson.end, countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }.tint(tint) }
            }
        }
        .card(padding: 12)
        .opacity(lesson.cancelled ? 0.6 : 1)
    }
}

struct Tag: View {
    let text: String
    let color: Color
    var body: some View {
        Text(text).font(.caption2.weight(.bold)).foregroundStyle(color).padding(.horizontal, 7).padding(.vertical, 3).background(color.opacity(0.15), in: Capsule())
    }
}

// MARK: - Homework

struct HomeworkView: View {
    @Environment(AppModel.self) private var model
    @State private var filter = 0

    var body: some View {
        let all = model.homework.value ?? []
        let today = Date().startOfDay
        let list = all.filter { h in
            switch filter {
            case 1: return h.due >= today && !h.done
            case 2: return h.isTest && h.due >= today
            case 3: return h.due < today
            default: return h.due >= today
            }
        }
        let grouped = Dictionary(grouping: list) { $0.due }.sorted { filter == 3 ? $0.key > $1.key : $0.key < $1.key }
        List {
            Section {
                Picker("Filtre", selection: $filter) { Text("À venir").tag(0); Text("À faire").tag(1); Text("Contrôles").tag(2); Text("Passés").tag(3) }
                    .pickerStyle(.segmented).listRowBackground(Color.clear).listRowInsets(EdgeInsets())
            }
            if let e = model.homework.error { Section { Label(e, systemImage: "exclamationmark.triangle").foregroundStyle(.orange) } }
            if list.isEmpty && !model.homework.loading {
                EmptyState(symbol: "checkmark.seal", title: filter == 1 ? "Tout est fait 🎉" : "Rien ici", message: "Aucun devoir dans cette liste.").listRowBackground(Color.clear)
            }
            ForEach(grouped, id: \.key) { day, items in
                Section {
                    ForEach(items) { h in
                        NavigationLink { HomeworkDetailView(id: h.id) } label: { HomeworkRow(h: h) }
                            .swipeActions(edge: .leading) {
                                Button { Task { await model.toggleHomework(h) } } label: { Label(h.done ? "À faire" : "Fait", systemImage: h.done ? "arrow.uturn.backward" : "checkmark") }.tint(.green)
                            }
                    }
                } header: {
                    HStack {
                        Text(dayLabel(day).capFirst)
                        Spacer()
                        Text("\(items.filter(\.done).count)/\(items.count)").monospacedDigit()
                    }
                }
            }
        }
        .scrollContentBackground(model.settings.liquidGlass ? .hidden : .automatic)
        .pageBackground()
        .navigationTitle("Devoirs")
        .refreshable { await model.loadHomework() }
        .overlay { if model.homework.loading && model.homework.value == nil { ProgressView() } }
    }
}

struct HomeworkRow: View {
    @Environment(AppModel.self) private var model
    let h: Homework
    var body: some View {
        HStack(spacing: 12) {
            Button { Task { await model.toggleHomework(h) } } label: {
                Image(systemName: h.done ? "checkmark.circle.fill" : "circle").font(.title2).foregroundStyle(h.done ? .green : .secondary)
                    .contentTransition(.symbolEffect(.replace))
            }
            .buttonStyle(.plain)
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(h.subject.cap).font(.subheadline.weight(.semibold))
                    if h.isTest { Tag(text: "Contrôle", color: .red) }
                    if h.online { Tag(text: "En ligne", color: .blue) }
                }
                Text(stripHTML(h.html).nonEmpty ?? "Voir le détail").font(.caption).foregroundStyle(.secondary).lineLimit(2)
            }
            .opacity(h.done ? 0.55 : 1)
        }
    }
}

struct HomeworkDetailView: View {
    @Environment(AppModel.self) private var model
    let id: Int
    var body: some View {
        if let h = model.homework.value?.first(where: { $0.id == id }) {
            List {
                Section {
                    HStack(spacing: 14) {
                        SubjectIcon(name: h.subject, code: h.subjectCode, size: 50)
                        VStack(alignment: .leading) {
                            Text(h.subject.cap).font(.title3.bold())
                            Text("Pour \(dayLabel(h.due))").foregroundStyle(.secondary)
                        }
                    }
                    Toggle(isOn: Binding(get: { h.done }, set: { v in Task { await model.toggleHomework(h, done: v) } })) { Label("Fait", systemImage: "checkmark.circle") }
                }
                Section("Travail à faire") { if h.html.isEmpty { Text("Aucun détail.").foregroundStyle(.secondary) } else { HTMLText(html: h.html) } }
                if !h.sessionHtml.isEmpty { Section("Contenu de séance") { HTMLText(html: h.sessionHtml) } }
                if !h.attachments.isEmpty { Section("Pièces jointes") { ForEach(h.attachments, id: \.self) { Label($0, systemImage: "paperclip") } } }
                Section {
                    if let g = h.givenOn { LabeledContent("Donné le", value: g.formatted(date: .long, time: .omitted)) }
                    if !h.teacher.isEmpty { LabeledContent("Professeur", value: h.teacher) }
                    if h.isTest { LabeledContent("Type", value: "Contrôle") }
                }
                Section {
                    NavigationLink { AssistantView(prefill: "Aide-moi à faire ce devoir de \(h.subject.lowercased()) sans me donner directement la réponse : \(stripHTML(h.html).prefix(600))") } label: {
                        Label("Demander de l'aide à l'IA", systemImage: "sparkles")
                    }
                }
            }
            .navigationTitle("Devoir").navigationBarTitleDisplayMode(.inline)
        } else {
            EmptyState(symbol: "questionmark", title: "Devoir introuvable")
        }
    }
}
