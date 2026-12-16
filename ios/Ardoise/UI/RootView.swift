import SwiftUI

struct RootView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        Group {
            switch model.phase {
            case .starting:
                VStack(spacing: 16) {
                    Image(systemName: "graduationcap.fill").font(.system(size: 56)).foregroundStyle(model.accent.gradient)
                    ProgressView()
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity).pageBackground()
            case .login: LoginView()
            case .qcm: QcmView()
            case .ready: MainTabs()
            }
        }
        .animation(.smooth, value: model.phase)
    }
}

struct MainTabs: View {
    @Environment(AppModel.self) private var model
    @State private var friendAlert = false

    var body: some View {
        @Bindable var model = model
        TabView(selection: $model.tab) {
            NavigationStack { HomeView() }.tabItem { Label("Accueil", systemImage: "house.fill") }.tag(Tab.home)
            NavigationStack { GradesView() }.tabItem { Label("Notes", systemImage: "chart.bar.fill") }.tag(Tab.grades)
            NavigationStack { AgendaView() }.tabItem { Label("Agenda", systemImage: "calendar") }.tag(Tab.agenda)
            NavigationStack { HomeworkView() }.tabItem { Label("Devoirs", systemImage: "checklist") }
                .badge(model.homework.value?.filter { !$0.done && $0.due >= Date().startOfDay && $0.due < Date().startOfDay.adding(days: 2) }.count ?? 0)
                .tag(Tab.homework)
            NavigationStack { MoreView() }.tabItem { Label("Plus", systemImage: "square.grid.2x2.fill") }
                .badge(model.messages.value?.filter { !$0.read }.count ?? 0)
                .tag(Tab.more)
        }
        .onAppear(perform: consumePending)
        .onChange(of: model.route) { _, r in if let r { open(r) } }
        .onChange(of: model.friendResult) { _, r in friendAlert = r != nil }
        .alert("Tes potes", isPresented: $friendAlert) {
            Button("OK") { model.friendResult = nil }
        } message: { Text(model.friendResult ?? "") }
    }

    private func consumePending() {
        if let code = model.pendingFriendCode { model.pendingFriendCode = nil; model.importFriend(code) }
        if let r = model.route { open(r) }
    }

    private func open(_ r: String) {
        if r.hasPrefix("msg") || r == "life" || r == "updates" {
            model.tab = .more  // MoreView consumes the route
            return
        }
        switch r {
        case "grades": model.tab = .grades
        case "homework": model.tab = .homework
        case "agenda": model.tab = .agenda
        default: model.tab = .home
        }
        model.route = nil
    }
}

// MARK: - Login

struct LoginView: View {
    @Environment(AppModel.self) private var model
    @State private var username = ""
    @State private var password = ""
    @State private var remember = true
    @FocusState private var focus: Int?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 24) {
                    VStack(spacing: 10) {
                        Image(systemName: "graduationcap.fill").font(.system(size: 54, weight: .semibold))
                            .foregroundStyle(.white).frame(width: 96, height: 96)
                            .background(model.accent.gradient, in: RoundedRectangle(cornerRadius: 26, style: .continuous))
                            .shadow(color: model.accent.opacity(0.4), radius: 16, y: 8)
                        Text("Ardoise").font(.largeTitle.bold())
                        Text("Ton espace École Directe, en mieux.").foregroundStyle(.secondary)
                    }
                    .padding(.top, 30)

                    VStack(spacing: 0) {
                        TextField("Identifiant", text: $username)
                            .textContentType(.username).textInputAutocapitalization(.never).autocorrectionDisabled()
                            .focused($focus, equals: 0).submitLabel(.next).onSubmit { focus = 1 }
                            .padding()
                        Divider().padding(.leading)
                        SecureField("Mot de passe", text: $password)
                            .textContentType(.password).focused($focus, equals: 1).submitLabel(.go).onSubmit(submit)
                            .padding()
                    }
                    .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16, style: .continuous))

                    Toggle("Rester connecté", isOn: $remember).padding(.horizontal, 4)

                    if let e = model.loginError {
                        Label(e, systemImage: "exclamationmark.circle.fill").foregroundStyle(.red).font(.subheadline)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }

                    Button(action: submit) {
                        Group { if model.loginBusy { ProgressView().tint(.white) } else { Text("Se connecter").bold() } }
                            .frame(maxWidth: .infinity).padding(.vertical, 6)
                    }
                    .buttonStyle(.borderedProminent).controlSize(.large)
                    .disabled(username.isEmpty || password.isEmpty || model.loginBusy)

                    if !model.otherProfiles.isEmpty {
                        VStack(alignment: .leading, spacing: 10) {
                            Text("Comptes enregistrés").font(.headline)
                            ForEach(model.otherProfiles) { p in
                                Button { Task { await model.switchProfile(p.id) } } label: {
                                    HStack(spacing: 12) {
                                        ProfileBadge(profile: p, size: 36)
                                        VStack(alignment: .leading) {
                                            Text(p.title).foregroundStyle(.primary)
                                            if !p.detail.isEmpty { Text(p.detail).font(.caption).foregroundStyle(.secondary) }
                                        }
                                        Spacer()
                                        Image(systemName: "chevron.right").foregroundStyle(.tertiary)
                                    }
                                    .card(padding: 12)
                                }
                            }
                        }
                    }

                    Text("Tes identifiants sont envoyés uniquement à École Directe et stockés chiffrés dans le trousseau de l'appareil.")
                        .font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
                }
                .padding(20)
                .frame(maxWidth: 520)
                .frame(maxWidth: .infinity)
            }
            .scrollDismissesKeyboard(.interactively)
            .pageBackground()
        }
    }

    private func submit() {
        guard !username.isEmpty, !password.isEmpty else { return }
        Task { await model.login(username.trimmingCharacters(in: .whitespaces), password, remember: remember) }
    }
}

struct QcmView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    Label("Vérification de sécurité", systemImage: "lock.shield.fill").font(.title2.bold()).foregroundStyle(.tint)
                    Text("École Directe demande de confirmer ton identité. Réponds à la question :").foregroundStyle(.secondary)
                    Text(model.qcm?.question ?? "").font(.title3.weight(.semibold))
                    ForEach(model.qcm?.options ?? [], id: \.self) { o in
                        Button { Task { await model.answer(o) } } label: {
                            HStack { Text(o.label).foregroundStyle(.primary); Spacer(); Image(systemName: "chevron.right").foregroundStyle(.tertiary) }
                                .card(padding: 14)
                        }
                        .disabled(model.loginBusy)
                    }
                    if model.loginBusy { ProgressView().frame(maxWidth: .infinity) }
                    if let e = model.loginError { Label(e, systemImage: "exclamationmark.circle.fill").foregroundStyle(.red) }
                    Button("Annuler") { model.phase = .login }.frame(maxWidth: .infinity)
                }
                .padding(20).frame(maxWidth: 560).frame(maxWidth: .infinity)
            }
            .pageBackground()
        }
    }
}
