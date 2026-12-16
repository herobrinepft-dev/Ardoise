import SwiftUI
import Charts

struct GradesView: View {
    @Environment(AppModel.self) private var model
    @State private var periodCode: String?
    @State private var mode = 0
    @State private var pastYear: String?
    @State private var pastData: GradesData?
    @State private var pastError: String?

    private var data: GradesData? { pastYear != nil ? pastData : model.grades.value }

    private var period: Period? {
        guard let d = data else { return nil }
        return d.periods.first { $0.code == periodCode } ?? Averages.currentPeriod(d)
    }

    private func allGrades(_ d: GradesData) -> [Grade] { d.grades + (pastYear == nil ? model.simulated.values.flatMap { $0 } : []) }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 16) {
                if let e = model.grades.error, model.grades.value == nil { ErrorBanner(text: e) { Task { await model.loadGrades() } } }
                if let e = pastError { ErrorBanner(text: e) }
                if model.grades.fromCache { CacheBadge(time: model.grades.time) }
                if let d = data, let p = period {
                    periodPicker(d)
                    let subjects = Averages.buildSubjects(p, allGrades(d))
                    summary(p, subjects, d)
                    Picker("Affichage", selection: $mode) { Text("Matières").tag(0); Text("Récentes").tag(1) }.pickerStyle(.segmented)
                    if mode == 0 {
                        ForEach(subjects) { s in
                            NavigationLink { SubjectDetailView(subject: s, period: p) } label: { SubjectRow(subject: s) }.buttonStyle(.plain)
                        }
                    } else {
                        let recent = (p.annual ? allGrades(d) : allGrades(d).filter { $0.periodCode == p.code }).sorted { ($0.date ?? .distantPast) > ($1.date ?? .distantPast) }
                        ForEach(recent) { g in NavigationLink { GradeDetailView(grade: g) } label: { GradeRow(grade: g, showSubject: true) }.buttonStyle(.plain) }
                    }
                    if p.generalAppreciation.nonEmpty != nil {
                        VStack(alignment: .leading, spacing: 6) {
                            Label("Appréciation générale", systemImage: "text.quote").font(.headline)
                            Text(p.generalAppreciation).font(.subheadline)
                        }.card()
                    }
                } else if model.grades.loading || (pastYear != nil && pastData == nil && pastError == nil) {
                    ProgressView().frame(maxWidth: .infinity).padding(40)
                } else {
                    EmptyState(symbol: "chart.bar", title: "Aucune note", message: "Les notes apparaîtront ici dès qu'elles seront publiées.")
                }
            }
            .padding().frame(maxWidth: 760).frame(maxWidth: .infinity)
        }
        .pageBackground()
        .navigationTitle(pastYear.map { "Notes \($0)" } ?? "Notes")
        .refreshable { if pastYear == nil { await model.loadGrades() } }
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    Picker("Année", selection: Binding(get: { pastYear ?? "" }, set: { select($0.isEmpty ? nil : $0) })) {
                        Text("Année en cours").tag("")
                        ForEach(previousYears, id: \.self) { Text($0).tag($0) }
                    }
                    if !model.simulated.isEmpty { Button("Effacer les simulations", systemImage: "trash", role: .destructive) { model.simulated = [:] } }
                } label: { Image(systemName: "ellipsis.circle") }
            }
        }
    }

    private var previousYears: [String] {
        let cur = model.account?.schoolYear ?? Account.defaultSchoolYear()
        guard let start = Int(cur.prefix(4)) else { return [] }
        return (1...3).map { "\(start - $0)-\(start - $0 + 1)" }
    }

    private func select(_ y: String?) {
        pastYear = y; pastData = nil; pastError = nil; periodCode = nil
        guard let y else { return }
        Task {
            do { pastData = try await model.gradesForYear(y); if pastData?.grades.isEmpty ?? true { pastError = "École Directe ne fournit pas de notes pour \(y)." } }
            catch { pastError = error.localizedDescription }
        }
    }

    private func periodPicker(_ d: GradesData) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(d.periods) { p in
                    let sel = p.code == period?.code
                    Button { withAnimation { periodCode = p.code } } label: {
                        Text(p.name).font(.subheadline.weight(.semibold)).padding(.horizontal, 14).padding(.vertical, 8)
                            .foregroundStyle(sel ? .white : .primary)
                            .background(sel ? AnyShapeStyle(model.accent) : AnyShapeStyle(Color(.secondarySystemGroupedBackground)), in: Capsule())
                    }
                }
            }
        }
    }

    private func summary(_ p: Period, _ subjects: [SubjectView], _ d: GradesData) -> some View {
        let simulating = !model.simulated.isEmpty && pastYear == nil
        let general = simulating ? Averages.generalOf(subjects) : (p.officialGeneral ?? Averages.generalOf(subjects))
        let cls = p.classGeneral ?? Averages.general(subjects.map { ($0.classAvg, $0.coef) })
        let evo = Averages.evolution(p, allGrades(d))
        return VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(simulating ? "Moyenne simulée" : "Moyenne générale").font(.subheadline).foregroundStyle(.secondary)
                    Text(general.map { fmt($0) } ?? "—").font(.system(size: 46, weight: .bold, design: .rounded)).foregroundStyle(gradeColor(general))
                        .contentTransition(.numericText())
                }
                Spacer()
                if model.settings.showClassAverage, let cls {
                    VStack(alignment: .trailing, spacing: 2) {
                        Text("Classe").font(.caption).foregroundStyle(.secondary)
                        Text(fmt(cls)).font(.title3.bold().monospacedDigit())
                        if let g = general {
                            let diff = g - cls
                            Text((diff >= 0 ? "+" : "") + fmt(diff)).font(.caption.bold()).foregroundStyle(diff >= 0 ? .green : .red)
                        }
                    }
                }
            }
            if evo.count >= 2 {
                Chart {
                    ForEach(evo, id: \.0) { pt in
                        LineMark(x: .value("Date", pt.0), y: .value("Moyenne", pt.1)).interpolationMethod(.catmullRom).foregroundStyle(model.accent)
                        AreaMark(x: .value("Date", pt.0), y: .value("Moyenne", pt.1)).interpolationMethod(.catmullRom)
                            .foregroundStyle(LinearGradient(colors: [model.accent.opacity(0.25), .clear], startPoint: .top, endPoint: .bottom))
                    }
                }
                .chartYScale(domain: max(0, (evo.map(\.1).min() ?? 0) - 2)...min(20, (evo.map(\.1).max() ?? 20) + 2))
                .chartXAxis { AxisMarks(values: .automatic(desiredCount: 4)) { AxisValueLabel(format: .dateTime.day().month(.abbreviated)) } }
                .frame(height: 120)
            }
            if simulating { Label("Inclut \(model.simulated.values.flatMap { $0 }.count) note(s) simulée(s)", systemImage: "wand.and.stars").font(.caption).foregroundStyle(.tint) }
        }
        .card()
    }
}

struct SubjectRow: View {
    @Environment(AppModel.self) private var model
    let subject: SubjectView
    var body: some View {
        HStack(spacing: 12) {
            SubjectIcon(name: subject.name, code: subject.code)
            VStack(alignment: .leading, spacing: 3) {
                Text(subject.name.cap).font(.subheadline.weight(.semibold)).lineLimit(1)
                HStack(spacing: 6) {
                    Text("Coef \(fmt(subject.coef))")
                    if model.settings.showClassAverage, let c = subject.classAvg { Text("· Classe \(fmt(c))") }
                    Text("· \(subject.grades.count) note\(subject.grades.count > 1 ? "s" : "")")
                }
                .font(.caption).foregroundStyle(.secondary)
                if !model.settings.compactGrades, !subject.grades.isEmpty {
                    HStack(spacing: 4) {
                        ForEach(subject.grades.prefix(6)) { g in
                            Text(g.display).font(.caption2.weight(.semibold).monospacedDigit()).foregroundStyle(gradeColor(g.on20))
                                .padding(.horizontal, 5).padding(.vertical, 2).background(gradeColor(g.on20).opacity(0.12), in: Capsule())
                        }
                    }
                }
            }
            Spacer()
            GradePill(text: subject.shownAvg.map { fmt($0) } ?? "—", value: subject.shownAvg)
        }
        .card(padding: 12)
    }
}

struct GradeRow: View {
    @Environment(AppModel.self) private var model
    let grade: Grade
    var showSubject = false
    var body: some View {
        HStack(spacing: 12) {
            if showSubject { SubjectIcon(name: grade.subjectName, code: grade.subjectCode, size: 36) }
            VStack(alignment: .leading, spacing: 3) {
                Text(showSubject ? grade.subjectName.cap : grade.title).font(.subheadline.weight(.semibold)).lineLimit(1)
                HStack(spacing: 4) {
                    if showSubject { Text(grade.title).lineLimit(1) }
                    if let d = grade.date { Text(showSubject ? "· \(shortDay.string(from: d))" : d.formatted(date: .abbreviated, time: .omitted)) }
                    if grade.coef != 1 { Text("· coef \(fmt(grade.coef))") }
                    if !grade.significant { Text("· non significative") }
                    if grade.simulated { Text("· simulée").foregroundStyle(.tint) }
                }
                .font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            VStack(alignment: .trailing, spacing: 2) {
                GradePill(text: "\(grade.display)/\(fmt(grade.outOf))", value: grade.on20)
                if model.settings.showClassAverage, let c = grade.classAvg { Text("Classe \(fmt(c))").font(.caption2).foregroundStyle(.secondary) }
            }
        }
        .card(padding: 12)
        .opacity(grade.significant ? 1 : 0.6)
    }
}

struct SubjectDetailView: View {
    @Environment(AppModel.self) private var model
    let subject: SubjectView
    let period: Period
    @State private var simValue = 15.0
    @State private var simOutOf = 20.0
    @State private var simCoef = 1.0
    @State private var showSim = false

    private var current: SubjectView {
        let g = (model.grades.value?.grades ?? []) + model.simulated.values.flatMap { $0 }
        return Averages.buildSubjects(period, g).first { $0.code == subject.code } ?? subject
    }

    var body: some View {
        let s = current
        List {
            Section {
                HStack {
                    VStack(alignment: .leading) {
                        Text("Moyenne").font(.subheadline).foregroundStyle(.secondary)
                        Text(s.shownAvg.map { fmt($0) } ?? "—").font(.system(size: 40, weight: .bold, design: .rounded)).foregroundStyle(gradeColor(s.shownAvg))
                    }
                    Spacer()
                    VStack(alignment: .trailing, spacing: 4) {
                        if let c = s.classAvg { LabeledContent("Classe", value: fmt(c)) }
                        if let mi = s.min, let ma = s.max { LabeledContent("Min · Max", value: "\(fmt(mi)) · \(fmt(ma))") }
                        LabeledContent("Coefficient", value: fmt(s.coef))
                    }
                    .font(.caption)
                    .frame(maxWidth: 170)
                }
                if !s.teachers.isEmpty { Label(s.teachers.joined(separator: ", "), systemImage: "person.fill").font(.subheadline) }
                if !s.appreciation.isEmpty { Label { Text(s.appreciation) } icon: { Image(systemName: "text.quote") }.font(.subheadline) }
            }
            if s.grades.filter(\.counts).count >= 2 {
                Section("Évolution") {
                    Chart(s.grades.filter(\.counts).sorted { ($0.date ?? .distantPast) < ($1.date ?? .distantPast) }) { g in
                        PointMark(x: .value("Date", g.date ?? Date()), y: .value("Note", g.on20 ?? 0)).foregroundStyle(gradeColor(g.on20))
                        if let c = g.classOn20 { PointMark(x: .value("Date", g.date ?? Date()), y: .value("Note", c)).foregroundStyle(.gray.opacity(0.5)).symbolSize(20) }
                    }
                    .chartYScale(domain: 0...20).frame(height: 140)
                }
            }
            Section("Notes") {
                ForEach(s.grades) { g in
                    NavigationLink { GradeDetailView(grade: g) } label: {
                        HStack {
                            VStack(alignment: .leading) {
                                Text(g.title).lineLimit(2)
                                Text([g.date.map { shortDay.string(from: $0) }, g.coef != 1 ? "coef \(fmt(g.coef))" : nil, g.simulated ? "simulée" : nil].compactMap { $0 }.joined(separator: " · "))
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                            Spacer()
                            GradePill(text: "\(g.display)/\(fmt(g.outOf))", value: g.on20)
                        }
                    }
                    .swipeActions { if g.simulated { Button("Supprimer", role: .destructive) { model.simulated[subject.code]?.removeAll { $0.id == g.id } } } }
                }
            }
            Section {
                DisclosureGroup("Simuler une note", isExpanded: $showSim) {
                    Stepper("Note : \(fmt(simValue))", value: $simValue, in: 0...simOutOf, step: 0.5)
                    Stepper("Sur : \(fmt(simOutOf))", value: $simOutOf, in: 5...100, step: 5)
                    Stepper("Coefficient : \(fmt(simCoef))", value: $simCoef, in: 0.5...10, step: 0.5)
                    let preview = Averages.subject(s.grades + [simGrade()])
                    LabeledContent("Nouvelle moyenne", value: preview.map { fmt($0) } ?? "—").bold()
                    Button("Ajouter la note simulée", systemImage: "plus.circle.fill") {
                        model.simulated[subject.code, default: []].append(simGrade())
                    }
                }
            } footer: { Text("Les notes simulées restent sur ton appareil et ne sont jamais envoyées à École Directe.") }
        }
        .navigationTitle(subject.name.cap)
        .navigationBarTitleDisplayMode(.inline)
    }

    private func simGrade() -> Grade {
        Grade(id: "sim-\(UUID().uuidString)", title: "Note simulée", subjectCode: subject.code, subjectName: subject.name, periodCode: period.code,
              type: "", date: Date(), value: simValue, display: fmt(simValue), outOf: simOutOf, coef: simCoef, classAvg: nil, classMin: nil, classMax: nil,
              significant: true, comment: "", simulated: true)
    }
}

struct GradeDetailView: View {
    @Environment(AppModel.self) private var model
    let grade: Grade
    var body: some View {
        List {
            Section {
                VStack(spacing: 8) {
                    SubjectIcon(name: grade.subjectName, code: grade.subjectCode, size: 56)
                    Text(grade.display).font(.system(size: 56, weight: .bold, design: .rounded)).foregroundStyle(gradeColor(grade.on20))
                    + Text("/\(fmt(grade.outOf))").font(.title2).foregroundStyle(.secondary)
                    Text(grade.title).font(.headline).multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity).padding(.vertical, 8)
            }
            Section {
                LabeledContent("Matière", value: grade.subjectName.cap)
                if let d = grade.date { LabeledContent("Date", value: d.formatted(date: .long, time: .omitted)) }
                if !grade.type.isEmpty { LabeledContent("Type", value: grade.type) }
                LabeledContent("Coefficient", value: fmt(grade.coef))
                if let v = grade.on20, grade.outOf != 20 { LabeledContent("Sur 20", value: fmt(v)) }
                if !grade.significant { LabeledContent("Prise en compte", value: "Non significative") }
            }
            if grade.classAvg != nil || grade.classMin != nil {
                Section("Classe") {
                    if let c = grade.classAvg { LabeledContent("Moyenne", value: fmt(c)) }
                    if let c = grade.classMin { LabeledContent("Plus basse", value: fmt(c)) }
                    if let c = grade.classMax { LabeledContent("Plus haute", value: fmt(c)) }
                    if let v = grade.value, let mi = grade.classMin, let ma = grade.classMax, ma > mi {
                        Gauge(value: min(max(v, mi), ma), in: mi...ma) { Text("Position") } currentValueLabel: { Text(grade.display) }
                            .gaugeStyle(.accessoryLinear).tint(gradeColor(grade.on20))
                    }
                }
            }
            if !grade.comment.isEmpty { Section("Commentaire") { Text(edText(grade.comment)) } }
        }
        .navigationTitle("Note").navigationBarTitleDisplayMode(.inline)
    }
}
