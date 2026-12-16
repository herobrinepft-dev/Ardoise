import SwiftUI
import PhotosUI

struct MoreView: View {
    @Environment(AppModel.self) private var model
    @State private var path = NavigationPath()

    var body: some View {
        List {
            if let s = model.student {
                Section {
                    NavigationLink { AccountView() } label: {
                        HStack(spacing: 14) {
                            AvatarView(student: s, size: 56)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(s.fullName.capitalized).font(.headline)
                                Text([s.className, s.school].filter { !$0.isEmpty }.joined(separator: " · ")).font(.caption).foregroundStyle(.secondary).lineLimit(2)
                            }
                        }
                        .padding(.vertical, 4)
                    }
                }
            }
            Section("Scolarité") {
                NavigationLink { MessagesView() } label: { row("Messagerie", "envelope.fill", .blue, badge: model.messages.value?.filter { !$0.read }.count ?? 0) }
                NavigationLink { SchoolLifeView() } label: { row("Vie scolaire", "person.badge.clock.fill", .purple) }
                NavigationLink { AssistantView() } label: { row("Assistant IA", "sparkles", .pink) }
            }
            Section("Social et orientation") {
                NavigationLink { FriendsView() } label: { row("Mes potes", "person.2.fill", .green, badge: model.friends.filter(\.isRequest).count) }
                NavigationLink { ParcoursupView() } label: { row("Parcoursup", "graduationcap.fill", .indigo) }
            }
            Section("Application") {
                NavigationLink { AccountsView() } label: { row("Comptes", "person.crop.circle.badge.plus", .teal) }
                NavigationLink { PersonalizeView() } label: { row("Personnalisation", "paintpalette.fill", .orange) }
                NavigationLink { UpdatesView() } label: { row("Mises à jour", "arrow.down.circle.fill", .cyan) }
                NavigationLink { SettingsView() } label: { row("Réglages", "gearshape.fill", .gray) }
            }
            Section {
                Button("Se déconnecter", role: .destructive) { Task { await model.logout() } }
            } footer: {
                Text("Ardoise \(Updates.current) · client non officiel pour École Directe").frame(maxWidth: .infinity).padding(.top, 8)
            }
        }
        .navigationTitle("Plus")
        .navigationDestination(isPresented: Binding(get: { pendingDestination != nil }, set: { if !$0 { model.route = nil } })) {
            switch pendingDestination {
            case "life": SchoolLifeView()
            case "updates": UpdatesView()
            default: MessagesView(openId: Int(pendingDestination?.replacingOccurrences(of: "msg:", with: "") ?? ""))
            }
        }
    }

    private var pendingDestination: String? {
        guard let r = model.route, r.hasPrefix("msg") || r == "life" || r == "updates" else { return nil }
        return r
    }

    private func row(_ title: String, _ symbol: String, _ color: Color, badge: Int = 0) -> some View {
        HStack(spacing: 12) {
            Image(systemName: symbol).font(.system(size: 15, weight: .semibold)).foregroundStyle(.white)
                .frame(width: 30, height: 30).background(color.gradient, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
            Text(title)
            Spacer()
            if badge > 0 { Text("\(badge)").font(.caption.bold()).foregroundStyle(.white).padding(.horizontal, 8).padding(.vertical, 2).background(.red, in: Capsule()) }
        }
    }
}

// MARK: - Account / avatar

struct AccountView: View {
    @Environment(AppModel.self) private var model
    @State private var pick: PhotosPickerItem?

    var body: some View {
        if let s = model.student, let a = model.account {
            let style = model.avatarStyle(s)
            List {
                Section {
                    VStack(spacing: 10) {
                        AvatarView(student: s, size: 110)
                        Text(s.fullName.capitalized).font(.title2.bold())
                        Text(s.className).foregroundStyle(.secondary)
                    }
                    .frame(maxWidth: .infinity).padding(.vertical, 8)
                }
                Section("Avatar") {
                    Picker("Style", selection: Binding(get: { style.kind }, set: { var st = style; st.kind = $0; model.setAvatar(s, st) })) {
                        Text("Photo de l'établissement").tag(AvatarKind.schoolPhoto)
                        Text("Ma photo").tag(AvatarKind.customPhoto)
                        Text("Icône").tag(AvatarKind.icon)
                        Text("Initiales").tag(AvatarKind.initials)
                    }
                    PhotosPicker(selection: $pick, matching: .images) { Label("Choisir une photo", systemImage: "photo.on.rectangle") }
                    if style.kind == .icon {
                        LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 6), spacing: 10) {
                            ForEach(AvatarStyle.icons.indices, id: \.self) { i in
                                Button { var st = style; st.icon = i; model.setAvatar(s, st) } label: {
                                    Image(systemName: AvatarStyle.icons[i]).frame(width: 40, height: 40)
                                        .background(i == style.icon ? model.accent.opacity(0.25) : Color(.tertiarySystemFill), in: Circle())
                                }.buttonStyle(.plain)
                            }
                        }
                    }
                    if style.kind == .icon || style.kind == .initials {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack { ForEach(Palettes.all.indices, id: \.self) { i in
                                Circle().fill(Palettes.color(i)).frame(width: 30, height: 30)
                                    .overlay(Circle().strokeBorder(.primary, lineWidth: i == style.color ? 2 : 0))
                                    .onTapGesture { var st = style; st.color = i; model.setAvatar(s, st) }
                            } }
                        }
                    }
                }
                if a.students.count > 1 {
                    Section("Enfant affiché") {
                        ForEach(a.students.indices, id: \.self) { i in
                            Button { model.selectStudent(i) } label: {
                                HStack { AvatarView(student: a.students[i], size: 32); Text(a.students[i].fullName.capitalized).foregroundStyle(.primary); Spacer()
                                    if a.students[i].id == s.id { Image(systemName: "checkmark").foregroundStyle(.tint) } }
                            }
                        }
                    }
                }
                Section("Compte") {
                    LabeledContent("Type", value: a.isParent ? "Parent" : "Élève")
                    LabeledContent("Établissement", value: s.school)
                    LabeledContent("Année scolaire", value: a.schoolYear)
                }
            }
            .navigationTitle("Mon compte").navigationBarTitleDisplayMode(.inline)
            .onChange(of: pick) { _, item in
                Task {
                    guard let item, let d = try? await item.loadTransferable(type: Data.self), let img = UIImage(data: d) else { return }
                    model.setCustomPhoto(s, img.resized(400).jpegData(compressionQuality: 0.85))
                }
            }
        }
    }
}

extension UIImage {
    func resized(_ maxSide: CGFloat) -> UIImage {
        let scale = min(1, maxSide / max(size.width, size.height))
        let target = CGSize(width: size.width * scale, height: size.height * scale)
        return UIGraphicsImageRenderer(size: target).image { _ in draw(in: CGRect(origin: .zero, size: target)) }
    }
}

// MARK: - School life

struct SchoolLifeView: View {
    @Environment(AppModel.self) private var model
    var body: some View {
        List {
            if let l = model.life.value {
                Section {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 140))], spacing: 12) {
                        StatTile(title: "Absences", value: "\(l.absences.count)", symbol: "person.fill.xmark", tint: .red)
                        StatTile(title: "Non justifiées", value: "\(l.absences.filter { !$0.justified }.count)", symbol: "exclamationmark.circle", tint: .orange)
                        StatTile(title: "Retards", value: "\(l.delays.count)", symbol: "clock.badge.exclamationmark", tint: .yellow)
                        StatTile(title: "Encouragements", value: "\(l.sanctions.filter(\.positive).count)", symbol: "star.fill", tint: .green)
                    }
                    .listRowBackground(Color.clear).listRowInsets(EdgeInsets())
                }
                Section("Absences et retards") {
                    if l.events.isEmpty { Text("Aucune absence ni retard 👏").foregroundStyle(.secondary) }
                    ForEach(l.events) { e in
                        HStack {
                            Image(systemName: e.kind.lowercased() == "retard" ? "clock.fill" : "person.fill.xmark").foregroundStyle(e.justified ? Color.secondary : Color.orange)
                            VStack(alignment: .leading) {
                                Text(e.display.nonEmpty ?? e.date?.formatted(date: .long, time: .omitted) ?? e.kind)
                                Text([e.kind, e.reason, e.label].filter { !$0.isEmpty }.joined(separator: " · ")).font(.caption).foregroundStyle(.secondary)
                            }
                            Spacer()
                            Tag(text: e.justified ? "Justifié" : "Non justifié", color: e.justified ? .green : .orange)
                        }
                    }
                }
                Section("Sanctions et encouragements") {
                    if l.sanctions.isEmpty { Text("Rien à signaler.").foregroundStyle(.secondary) }
                    ForEach(l.sanctions) { s in
                        VStack(alignment: .leading, spacing: 2) {
                            Label(s.label.nonEmpty ?? s.kind, systemImage: s.positive ? "star.fill" : "exclamationmark.triangle.fill").foregroundStyle(s.positive ? .green : .red)
                            Text([s.display, s.reason, s.by].filter { !$0.isEmpty }.joined(separator: " · ")).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            } else if let e = model.life.error {
                ErrorBanner(text: e) { Task { await model.loadLife() } }
            } else { ProgressView().frame(maxWidth: .infinity) }
        }
        .navigationTitle("Vie scolaire")
        .refreshable { await model.loadLife() }
    }
}

// MARK: - Messages

struct MessagesView: View {
    @Environment(AppModel.self) private var model
    var openId: Int? = nil
    @State private var search = ""
    @State private var opened: Int?

    var body: some View {
        let list = (model.messages.value ?? []).filter { search.isEmpty || $0.subject.localizedCaseInsensitiveContains(search) || $0.from.localizedCaseInsensitiveContains(search) }
        List(list) { m in
            NavigationLink(tag: m.id, selection: $opened) { MessageDetailView(item: m) } label: {
                HStack(alignment: .top, spacing: 10) {
                    Circle().fill(m.read ? .clear : model.accent).frame(width: 8, height: 8).padding(.top, 6)
                    VStack(alignment: .leading, spacing: 3) {
                        HStack {
                            Text(m.from).font(.subheadline.weight(m.read ? .regular : .bold)).lineLimit(1)
                            Spacer()
                            if let d = m.date { Text(d.formatted(.relative(presentation: .named))).font(.caption).foregroundStyle(.secondary) }
                        }
                        HStack {
                            Text(m.subject).font(.subheadline).foregroundStyle(m.read ? .secondary : .primary).lineLimit(2)
                            if m.files > 0 { Image(systemName: "paperclip").font(.caption).foregroundStyle(.secondary) }
                        }
                    }
                }
            }
        }
        .overlay {
            if model.messages.value?.isEmpty ?? false { EmptyState(symbol: "tray", title: "Aucun message") }
            else if model.messages.value == nil, let e = model.messages.error { ErrorBanner(text: e) { Task { await model.loadMessages() } }.padding() }
            else if model.messages.value == nil { ProgressView() }
        }
        .searchable(text: $search, prompt: "Rechercher")
        .navigationTitle("Messagerie")
        .refreshable { await model.loadMessages() }
        .onAppear { if let openId { opened = openId; model.route = nil } }
    }
}

struct MessageDetailView: View {
    @Environment(AppModel.self) private var model
    let item: MessageItem
    @State private var content: MessageContent?
    @State private var error: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text(item.subject).font(.title2.bold())
                HStack {
                    Image(systemName: "person.crop.circle.fill").font(.title).foregroundStyle(.tint)
                    VStack(alignment: .leading) {
                        Text(item.from).font(.subheadline.weight(.semibold))
                        if let d = item.date { Text(d.formatted(date: .long, time: .shortened)).font(.caption).foregroundStyle(.secondary) }
                    }
                }
                Divider()
                if let c = content {
                    HTMLText(html: c.html)
                    if !c.files.isEmpty {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("Pièces jointes").font(.headline)
                            ForEach(c.files, id: \.self) { Label($0, systemImage: "paperclip").font(.subheadline) }
                            Text("Les pièces jointes sont consultables sur le site École Directe.").font(.caption).foregroundStyle(.secondary)
                        }.card(padding: 12)
                    }
                } else if let error { ErrorBanner(text: error) } else { ProgressView().frame(maxWidth: .infinity) }
            }
            .padding().frame(maxWidth: 760).frame(maxWidth: .infinity)
        }
        .navigationBarTitleDisplayMode(.inline)
        .task { do { content = try await model.message(item.id) } catch { self.error = error.localizedDescription } }
    }
}

// MARK: - Settings

struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @State private var aiStatus: String?

    var body: some View {
        @Bindable var model = model
        Form {
            Section("Apparence") {
                Picker("Thème", selection: $model.settings.themeMode) { ForEach(ThemeMode.allCases, id: \.self) { Text($0.label).tag($0) } }
                Toggle("Style Liquid Glass", isOn: $model.settings.liquidGlass)
                NavigationLink("Palettes et icône") { PersonalizeView() }
            }
            Section("Notes") {
                Toggle("Afficher la moyenne de classe", isOn: $model.settings.showClassAverage)
                Toggle("Affichage compact", isOn: $model.settings.compactGrades)
            }
            Section {
                Toggle("Cours en direct", isOn: $model.settings.liveLesson)
            } header: { Text("Écran verrouillé") } footer: {
                Text("Affiche le cours en cours ou le prochain cours avec le temps restant sur l'écran verrouillé et dans la Dynamic Island (Activité en direct). Ajoute aussi le widget Ardoise à ton écran d'accueil ou verrouillé.")
            }
            Section {
                Toggle("Notifications", isOn: $model.settings.notifEnabled)
                if model.settings.notifEnabled {
                    Toggle("Nouvelles notes", isOn: $model.settings.notifGrades)
                    Toggle("Devoirs", isOn: $model.settings.notifHomework)
                    Toggle("Messages", isOn: $model.settings.notifMessages)
                    Toggle("Vie scolaire", isOn: $model.settings.notifSchoolLife)
                    Toggle("Cours annulés", isOn: $model.settings.notifTimetable)
                    Button("Vérifier maintenant") { Task { await BackgroundRefresh.run() } }
                }
            } header: { Text("Notifications") } footer: {
                Text("iOS décide du moment des vérifications en arrière-plan selon ton utilisation d'Ardoise (en général plusieurs fois par jour).")
            }
            Section {
                TextField("Adresse du serveur", text: $model.settings.aiURL).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                Toggle("Partager mes données scolaires avec l'IA", isOn: $model.settings.aiIncludeData)
                Toggle("Mode réflexion", isOn: $model.settings.aiThinking)
                Button("Tester la connexion") {
                    aiStatus = "Connexion…"
                    Task { do { aiStatus = "✅ Connecté : \(try await AIClient.ping(model.settings.aiURL))" } catch { aiStatus = "❌ \(error.localizedDescription)" } }
                }
                if let aiStatus { Text(aiStatus).font(.caption) }
                if model.settings.aiConsent { Button("Retirer mon consentement", role: .destructive) { model.settings.aiConsent = false } }
                Button("Effacer les conversations", role: .destructive) { ConversationStore(suffix: model.suffix).clear(); model.reloadLocal(); model.newConversation() }
            } header: { Text("Assistant IA") } footer: {
                Text("Seuls ta classe, tes notes, devoirs et emploi du temps sont envoyés au serveur IA, jamais ton nom, ton identifiant ni ton établissement.")
            }
        }
        .navigationTitle("Réglages")
    }
}
