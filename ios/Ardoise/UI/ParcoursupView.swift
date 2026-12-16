import SwiftUI
import Charts
import MapKit

struct ParcoursupView: View {
    @Environment(AppModel.self) private var model
    @State private var tab = 0

    var body: some View {
        VStack(spacing: 0) {
            Picker("Section", selection: $tab) {
                Text("Rechercher").tag(0); Text("Mes vœux").tag(1); Text("Dossier").tag(2); Text("Métiers").tag(3)
            }
            .pickerStyle(.segmented).padding(.horizontal).padding(.vertical, 8)
            switch tab {
            case 0: PsupSearch()
            case 1: PsupWishes()
            case 2: PsupDossier()
            default: PsupJobs()
            }
        }
        .pageBackground()
        .navigationTitle("Parcoursup")
        .navigationBarTitleDisplayMode(.inline)
    }
}

// MARK: Search

struct PsupSearch: View {
    @State private var filters = Parcoursup.Filters()
    @State private var results: [Parcoursup.Formation] = []
    @State private var total = 0
    @State private var facets = Parcoursup.Facets()
    @State private var loading = false
    @State private var error: String?
    @State private var showFilters = false

    var body: some View {
        List {
            Section {
                HStack {
                    Text("\(total.formatted()) formations").font(.subheadline.weight(.semibold))
                    Spacer()
                    Button { showFilters = true } label: { Label("Filtres\(activeFilters > 0 ? " (\(activeFilters))" : "")", systemImage: "line.3.horizontal.decrease.circle") }
                }
                if let error { Label(error, systemImage: "wifi.exclamationmark").foregroundStyle(.orange) }
            } footer: { Text(Parcoursup.source + " — session \(Parcoursup.session).") }
            ForEach(results) { f in
                NavigationLink { FormationView(formation: f) } label: { FormationRow(f: f) }
            }
            if results.count < total && !loading {
                Button("Afficher plus") { Task { await load(more: true) } }.frame(maxWidth: .infinity)
            }
            if loading { ProgressView().frame(maxWidth: .infinity) }
        }
        .searchable(text: $filters.query, prompt: "BTS, licence droit, Lyon…")
        .task(id: filters) {
            try? await Task.sleep(for: .milliseconds(350))
            guard !Task.isCancelled else { return }
            await load(more: false)
        }
        .sheet(isPresented: $showFilters) { FiltersSheet(filters: $filters, facets: facets) }
    }

    private var activeFilters: Int {
        [filters.academy != nil, filters.filiere != nil, filters.diploma != nil, filters.selective != nil, filters.publicOnly, filters.minAccess != nil].filter { $0 }.count
    }

    private func load(more: Bool) async {
        loading = true; error = nil
        defer { loading = false }
        do {
            let (t, r) = try await Parcoursup.search(filters, offset: more ? results.count : 0)
            total = t
            results = more ? results + r : r
            if !more { facets = (try? await Parcoursup.facets(filters)) ?? facets }
        } catch { self.error = error.localizedDescription }
    }
}

struct FiltersSheet: View {
    @Binding var filters: Parcoursup.Filters
    let facets: Parcoursup.Facets
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Picker("Filière", selection: $filters.filiere) {
                    Text("Toutes").tag(String?.none)
                    ForEach(facets.filieres, id: \.0) { Text("\($0.0) (\($0.1))").tag(Optional($0.0)) }
                }
                Picker("Académie", selection: $filters.academy) {
                    Text("Toutes").tag(String?.none)
                    ForEach(facets.academies, id: \.0) { Text("\($0.0) (\($0.1))").tag(Optional($0.0)) }
                }
                Picker("Type de diplôme", selection: $filters.diploma) {
                    Text("Tous").tag(String?.none)
                    ForEach(facets.diplomas.prefix(60), id: \.0) { Text("\($0.0) (\($0.1))").tag(Optional($0.0)) }
                }
                Picker("Sélectivité", selection: $filters.selective) {
                    Text("Toutes").tag(Bool?.none); Text("Sélectives").tag(Bool?.some(true)); Text("Non sélectives").tag(Bool?.some(false))
                }
                Toggle("Public uniquement", isOn: $filters.publicOnly)
                Picker("Taux d'accès minimum", selection: $filters.minAccess) {
                    Text("Aucun").tag(Int?.none)
                    ForEach([20, 40, 60, 80], id: \.self) { Text("\($0) %").tag(Int?.some($0)) }
                }
                Button("Réinitialiser", role: .destructive) { let q = filters.query; filters = .init(); filters.query = q }
            }
            .navigationTitle("Filtres").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("OK") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }
}

struct FormationRow: View {
    @Environment(AppModel.self) private var model
    let f: Parcoursup.Formation
    var body: some View {
        let est = Parcoursup.estimate(f, average: model.currentAverage, profile: Parcoursup.profile(model.suffix))
        VStack(alignment: .leading, spacing: 4) {
            HStack(alignment: .top) {
                Text(f.name).font(.subheadline.weight(.semibold)).lineLimit(2)
                Spacer()
                if model.isFavorite(f) { Image(systemName: "star.fill").foregroundStyle(.yellow).font(.caption) }
            }
            Text("\(f.school) · \(f.city)").font(.caption).foregroundStyle(.secondary).lineLimit(1)
            HStack(spacing: 6) {
                if let a = f.accessRate { Tag(text: "Accès \(a) %", color: a >= 70 ? .green : a >= 35 ? .orange : .red) }
                Tag(text: f.selective ? "Sélective" : "Non sélective", color: .gray)
                if let c = f.capacity { Text("\(c) places").font(.caption2).foregroundStyle(.secondary) }
                Spacer()
                if est.level != .unknown { Text("\(est.level.emoji) \(est.level.label)").font(.caption2) }
            }
        }
    }
}

// MARK: Formation detail

struct FormationView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    let formation: Parcoursup.Formation
    @State private var history: [Parcoursup.YearStat] = []
    @State private var specs: [Parcoursup.SpecialtyStat] = []
    @State private var onisep: [Parcoursup.OnisepFormation] = []

    var body: some View {
        let f = formation
        let profile = Parcoursup.profile(model.suffix)
        let est = Parcoursup.estimate(f, average: model.currentAverage, profile: profile)
        let key = "f_\(f.code)"
        List {
            Section {
                VStack(alignment: .leading, spacing: 6) {
                    Text(f.name).font(.title3.bold())
                    Text(f.school).font(.subheadline)
                    Text("\(f.city) · \(f.department) · académie de \(f.academy)").font(.caption).foregroundStyle(.secondary)
                    HStack { Tag(text: f.filiere, color: model.accent); Tag(text: f.selective ? "Sélective" : "Non sélective", color: .gray); Tag(text: f.status, color: .gray) }
                }
                HStack {
                    Button { model.toggleFavorite(f) } label: { Label(model.isFavorite(f) ? "Dans mes vœux" : "Ajouter à mes vœux", systemImage: model.isFavorite(f) ? "star.fill" : "star") }
                    Spacer()
                    if let u = URL(string: f.url), !f.url.isEmpty { Button { openURL(u) } label: { Image(systemName: "safari") } }
                }
                .buttonStyle(.borderless)
            }
            Section("Chiffres clés · session \(f.sessionYear)") {
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                    kpi("Taux d'accès", f.accessRate.map { "\($0) %" })
                    kpi("Places", f.capacity.map(String.init))
                    kpi("Vœux", f.wishes.map { $0.formatted() })
                    kpi("Propositions", f.proposals.map { $0.formatted() })
                    kpi("Admis", f.admitted.map(String.init))
                    kpi("Dernier appelé", f.lastRanked.map { $0.formatted() })
                }
            }
            Section {
                VStack(alignment: .leading, spacing: 8) {
                    Text("\(est.level.emoji) \(est.level.label)").font(.title3.bold())
                    Text("Moyenne actuelle : \(fmt(model.currentAverage)) → mention visée : \(est.mentionBand)").font(.caption).foregroundStyle(.secondary)
                    ForEach(est.reasons, id: \.self) { Label($0, systemImage: "circle.fill").labelStyle(BulletLabel()).font(.subheadline) }
                }
            } header: { Text("Estimation indicative") } footer: {
                Text("Calcul fait par Ardoise à partir des statistiques publiques des admis de l'an dernier. Ce n'est pas une probabilité d'admission : bulletins, appréciations, projet motivé et attendus de la formation comptent aussi.")
            }
            Section("Profil des admis") {
                Chart {
                    ForEach(mentionData(f), id: \.0) { BarMark(x: .value("Part", $0.1), y: .value("Mention", $0.0)).foregroundStyle(model.accent.gradient) }
                }
                .chartXAxisLabel("% des admis").frame(height: 150)
                Chart {
                    ForEach(bacData(f), id: \.0) { SectorMark(angle: .value("Part", $0.1), innerRadius: .ratio(0.55)).foregroundStyle(by: .value("Bac", $0.0)) }
                }
                .frame(height: 150)
                if let b = f.pctScholarship { LabeledContent("Boursiers", value: "\(fmt(b)) %") }
                if let s = f.pctSameAcademy { LabeledContent("Même académie", value: "\(fmt(s)) %") }
                if let g = f.pctGirls { LabeledContent("Filles", value: "\(fmt(g)) %") }
            }
            if history.count > 1 {
                Section("Évolution") {
                    Chart(history.filter { $0.accessRate != nil }) { y in
                        LineMark(x: .value("Session", y.session), y: .value("Accès", y.accessRate ?? 0)).foregroundStyle(model.accent).symbol(.circle)
                    }
                    .chartYAxisLabel("Taux d'accès %").frame(height: 140)
                    ForEach(history) { y in
                        LabeledContent(y.session, value: "\(y.wishes.map { $0.formatted() } ?? "?") vœux · \(y.capacity.map(String.init) ?? "?") places")
                    }
                }
            }
            if !specs.isEmpty {
                Section("Spécialités des admis (bac général)") {
                    ForEach(specs.sorted { $0.accepted > $1.accepted }.prefix(6), id: \.self) { s in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(s.doublette.joined(separator: " + ")).font(.subheadline)
                            Text("\(s.accepted) admis · \(s.rate.map { "\(Int($0)) %" } ?? "?") de propositions").font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            if let lat = f.lat, let lon = f.lon {
                Section("Localisation") {
                    Map(initialPosition: .region(MKCoordinateRegion(center: .init(latitude: lat, longitude: lon), latitudinalMeters: 3000, longitudinalMeters: 3000))) {
                        Marker(f.school, coordinate: .init(latitude: lat, longitude: lon))
                    }
                    .frame(height: 180).listRowInsets(EdgeInsets())
                }
            }
            Section {
                AIConsentInline {
                    AIResultCard(run: model.psupRun(key), start: { model.analyzeFormation(f, history: history, specs: specs) }, stop: { model.stopPsup(key) },
                                 title: "Analyser mes chances avec l'IA")
                }
            } header: { Text("Analyse de ton dossier") }
            if !onisep.isEmpty {
                Section("Pour aller plus loin (Onisep)") {
                    ForEach(onisep, id: \.self) { o in
                        Button { if let u = URL(string: o.url) { openURL(u) } } label: {
                            VStack(alignment: .leading) {
                                Text(o.title).foregroundStyle(.primary)
                                Text([o.type, o.duration, o.level].filter { !$0.isEmpty }.joined(separator: " · ")).font(.caption).foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            }
        }
        .navigationTitle(f.filiere).navigationBarTitleDisplayMode(.inline)
        .task {
            async let h = Parcoursup.history(f)
            async let s = Parcoursup.specialties(f)
            async let o = Parcoursup.onisepFormations(f.detail.nonEmpty ?? f.name)
            (history, specs, onisep) = await (h, s, o)
        }
    }

    private func kpi(_ t: String, _ v: String?) -> some View {
        VStack(spacing: 2) {
            Text(v ?? "—").font(.headline.monospacedDigit())
            Text(t).font(.caption2).foregroundStyle(.secondary).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
    }

    private func mentionData(_ f: Parcoursup.Formation) -> [(String, Double)] {
        [("Sans mention", f.pctNoMention), ("AB", f.pctAB), ("B", f.pctB), ("TB", f.pctTB), ("TB fél.", f.pctTBF)].compactMap { n, v in v.map { (n, $0) } }
    }
    private func bacData(_ f: Parcoursup.Formation) -> [(String, Double)] {
        [("Général", f.pctGeneral), ("Techno", f.pctTechno), ("Pro", f.pctPro)].compactMap { n, v in v.flatMap { $0 > 0 ? (n, $0) : nil } }
    }
}

struct BulletLabel: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) { Text("•").foregroundStyle(.tint); configuration.title }
    }
}

/// Inline consent for AI features inside a list.
struct AIConsentInline<Content: View>: View {
    @Environment(AppModel.self) private var model
    @ViewBuilder var content: () -> Content
    var body: some View {
        if model.settings.aiConsent { content() } else {
            VStack(alignment: .leading, spacing: 8) {
                Text("L'analyse envoie au serveur IA ta classe, tes moyennes et appréciations, ton profil Parcoursup et les statistiques de la formation — jamais ton nom, ton identifiant ni ton établissement.").font(.caption)
                Button("J'accepte") { model.settings.aiConsent = true }.buttonStyle(.bordered)
            }
        }
    }
}

struct AIResultCard: View {
    let run: AppModel.AIRun?
    let start: () -> Void
    let stop: () -> Void
    let title: String

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let r = run, !r.text.isEmpty { MarkdownView(text: r.text).font(.subheadline) }
            if let e = run?.error { Label(e, systemImage: "exclamationmark.triangle").font(.caption).foregroundStyle(.orange) }
            if run?.running == true {
                HStack { ProgressView(); Text("Analyse en cours…").font(.caption).foregroundStyle(.secondary); Spacer(); Button("Arrêter", action: stop).font(.caption) }
            } else {
                Button(action: start) { Label(run?.text.isEmpty == false ? "Relancer l'analyse" : title, systemImage: "sparkles") }
            }
            if run?.text.isEmpty == false { Text("Analyse indicative générée par IA : à confronter avec tes professeurs et ton conseiller d'orientation.").font(.caption2).foregroundStyle(.secondary) }
        }
    }
}

// MARK: Wish list

struct PsupWishes: View {
    @Environment(AppModel.self) private var model
    @State private var interests = ""

    var body: some View {
        let profile = Parcoursup.profile(model.suffix)
        let groups = Dictionary(grouping: model.psupFavorites) { Parcoursup.estimate($0, average: model.currentAverage, profile: profile).level }
        List {
            if model.psupFavorites.isEmpty {
                EmptyState(symbol: "star", title: "Aucun vœu", message: "Ajoute des formations depuis la recherche avec l'étoile.").listRowBackground(Color.clear)
            } else {
                Section {
                    HStack {
                        ForEach([Parcoursup.Level.safe, .realistic, .ambitious, .veryAmbitious], id: \.self) { l in
                            VStack { Text("\(groups[l]?.count ?? 0)").font(.title3.bold()); Text("\(l.emoji) \(l.label)").font(.caption2).multilineTextAlignment(.center) }.frame(maxWidth: .infinity)
                        }
                    }
                } footer: { Text("Une liste équilibrée mélange des formations sécurisées, réalistes et ambitieuses.") }
                ForEach([Parcoursup.Level.safe, .realistic, .ambitious, .veryAmbitious, .unknown], id: \.self) { l in
                    if let list = groups[l], !list.isEmpty {
                        Section("\(l.emoji) \(l.label)") {
                            ForEach(list) { f in NavigationLink { FormationView(formation: f) } label: { FormationRow(f: f) } }
                                .onDelete { idx in idx.map { list[$0] }.forEach(model.toggleFavorite) }
                        }
                    }
                }
            }
            Section {
                TextField("Tes centres d'intérêt, ton projet…", text: $interests, axis: .vertical).lineLimit(2...5)
                AIConsentInline {
                    AIResultCard(run: model.psupRun("wishlist"), start: { model.buildWishList(interests: interests) }, stop: { model.stopPsup("wishlist") },
                                 title: "Construire ma liste avec l'IA")
                }
            } header: { Text("Conseils IA") }
        }
    }
}

// MARK: Dossier

struct PsupDossier: View {
    @Environment(AppModel.self) private var model
    @State private var p = Parcoursup.Profile()
    @State private var loaded = false

    var body: some View {
        Form {
            Section {
                LabeledContent("Moyenne générale actuelle", value: fmt(model.currentAverage))
                LabeledContent("Mention visée", value: Parcoursup.mentionFor(model.currentAverage))
                LabeledContent("Classe", value: model.student?.className ?? "—")
            } header: { Text("Tes résultats (École Directe)") }
            Section("Profil") {
                Picker("Bac", selection: $p.bac) { ForEach(Parcoursup.BacType.allCases) { Text($0.label).tag($0) } }
                TextField("Académie (ex. Lyon)", text: $p.academy)
                Toggle("Boursier", isOn: $p.scholarship)
                TextField("Options (latin, euro…)", text: $p.options)
            }
            if p.bac == .GENERAL {
                Section {
                    ForEach(Parcoursup.allSpecialties, id: \.self) { s in
                        Button {
                            if p.specialties.contains(s) { p.specialties.removeAll { $0 == s } } else { p.specialties.append(s) }
                        } label: {
                            HStack { Text(s).foregroundStyle(.primary); Spacer(); if p.specialties.contains(s) { Image(systemName: "checkmark").foregroundStyle(.tint) } }
                        }
                    }
                } header: { Text("Spécialités") } footer: {
                    if !model.guessedSpecialties.isEmpty { Button("Détecter depuis mon bulletin") { p.specialties = model.guessedSpecialties } }
                }
            }
            Section {
                Text(model.dossier()).font(.caption.monospaced()).foregroundStyle(.secondary)
            } header: { Text("Ce que voit l'IA (anonymisé)") }
        }
        .onAppear { if !loaded { p = Parcoursup.profile(model.suffix); loaded = true } }
        .onChange(of: p) { _, v in Parcoursup.saveProfile(model.suffix, v) }
    }
}

// MARK: Jobs (Onisep)

struct PsupJobs: View {
    @Environment(\.openURL) private var openURL
    @State private var query = ""
    @State private var jobs: [Parcoursup.Job] = []
    @State private var formations: [Parcoursup.OnisepFormation] = []
    @State private var loading = false

    var body: some View {
        List {
            if query.count < 3 {
                EmptyState(symbol: "briefcase", title: "Explore les métiers", message: "Cherche un métier ou un domaine (ex. infirmier, design, informatique) pour voir les fiches Onisep et les formations associées.")
                    .listRowBackground(Color.clear)
            }
            if loading { ProgressView().frame(maxWidth: .infinity) }
            if !jobs.isEmpty {
                Section("Métiers") {
                    ForEach(jobs, id: \.self) { j in
                        Button { if let u = URL(string: j.url) { openURL(u) } } label: {
                            VStack(alignment: .leading) { Text(j.title).foregroundStyle(.primary); Text(j.domain).font(.caption).foregroundStyle(.secondary).lineLimit(2) }
                        }
                    }
                }
            }
            if !formations.isEmpty {
                Section("Formations") {
                    ForEach(formations, id: \.self) { o in
                        Button { if let u = URL(string: o.url) { openURL(u) } } label: {
                            VStack(alignment: .leading) {
                                Text(o.title).foregroundStyle(.primary)
                                Text([o.type, o.duration, o.level].filter { !$0.isEmpty }.joined(separator: " · ")).font(.caption).foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            }
            Section { } footer: { Text("Source : Onisep (data.onisep.fr), licence ouverte.") }
        }
        .searchable(text: $query, prompt: "Métier ou domaine")
        .task(id: query) {
            guard query.count >= 3 else { jobs = []; formations = []; return }
            try? await Task.sleep(for: .milliseconds(400))
            guard !Task.isCancelled else { return }
            loading = true
            async let j = Parcoursup.jobs(query)
            async let f = Parcoursup.onisepFormations(query)
            (jobs, formations) = await (j, f)
            loading = false
        }
    }
}
