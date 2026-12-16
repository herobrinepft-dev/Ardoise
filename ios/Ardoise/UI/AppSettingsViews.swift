import SwiftUI
import PhotosUI

// MARK: - Personalization

struct PersonalizeView: View {
    @Environment(AppModel.self) private var model
    @State private var palette = 0
    @State private var icon = 0
    @State private var iconError: String?
    @State private var applied = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                preview
                SectionTitle(title: "Palette")
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 96), spacing: 12)], spacing: 12) {
                    ForEach(Palettes.all.indices, id: \.self) { i in
                        Button { withAnimation(.snappy) { palette = i } } label: {
                            VStack(spacing: 8) {
                                ZStack {
                                    Circle().fill(Palettes.color(i).gradient).frame(width: 48, height: 48)
                                    if palette == i { Image(systemName: "checkmark").font(.headline.bold()).foregroundStyle(.white) }
                                }
                                Text(Palettes.all[i].name).font(.caption.weight(.medium)).foregroundStyle(.primary)
                            }
                            .frame(maxWidth: .infinity).padding(.vertical, 10)
                            .background(RoundedRectangle(cornerRadius: 16).strokeBorder(palette == i ? Palettes.color(i) : .clear, lineWidth: 2))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .card(padding: 10)

                SectionTitle(title: "Icône de l'application")
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 80), spacing: 12)], spacing: 14) {
                    ForEach(AppIcons.names.indices, id: \.self) { i in
                        Button { withAnimation(.snappy) { icon = i } } label: {
                            VStack(spacing: 6) {
                                Image(AppIcons.previewName(i)).resizable().frame(width: 60, height: 60)
                                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                                    .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(icon == i ? model.accent : .clear, lineWidth: 3).padding(-4))
                                Text(AppIcons.names[i]).font(.caption2).foregroundStyle(.primary).lineLimit(1)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
                .card(padding: 14)
                if let iconError { Label(iconError, systemImage: "exclamationmark.triangle").font(.caption).foregroundStyle(.orange) }

                Button {
                    model.settings.accent = palette
                    Task {
                        if icon != AppIcons.current {
                            do { try await AppIcons.apply(icon) } catch { iconError = error.localizedDescription }
                        }
                        applied = true
                    }
                } label: { Text("Appliquer").bold().frame(maxWidth: .infinity).padding(.vertical, 6) }
                .buttonStyle(.borderedProminent).controlSize(.large).tint(Palettes.color(palette))
                .disabled(palette == model.settings.accent && icon == AppIcons.current)
                Text("La palette s'applique aussi aux widgets, à l'Activité en direct et à l'Apple Watch.").font(.footnote).foregroundStyle(.secondary)
            }
            .padding().frame(maxWidth: 760).frame(maxWidth: .infinity)
        }
        .pageBackground()
        .navigationTitle("Personnalisation")
        .onAppear { palette = model.settings.accent; icon = AppIcons.current }
        .sensoryFeedback(.success, trigger: applied)
    }

    /// Live preview of the selected palette and icon before applying.
    private var preview: some View {
        let c = Palettes.color(palette)
        return HStack(spacing: 16) {
            Image(AppIcons.previewName(icon)).resizable().frame(width: 72, height: 72)
                .clipShape(RoundedRectangle(cornerRadius: 17, style: .continuous)).shadow(radius: 6, y: 3)
            VStack(alignment: .leading, spacing: 8) {
                Text("Aperçu").font(.caption.bold()).foregroundStyle(.secondary)
                HStack(spacing: 8) {
                    Text("15,5").font(.title2.bold()).foregroundStyle(c)
                    Text("Moyenne").font(.caption).foregroundStyle(.secondary)
                }
                HStack(spacing: 6) {
                    Capsule().fill(c).frame(width: 70, height: 26).overlay(Text("Bouton").font(.caption.bold()).foregroundStyle(.white))
                    Capsule().fill(c.opacity(0.18)).frame(width: 60, height: 26).overlay(Text("Tag").font(.caption.bold()).foregroundStyle(c))
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(c)
                }
            }
            Spacer()
        }
        .card()
    }
}

// MARK: - Accounts

struct AccountsView: View {
    @Environment(AppModel.self) private var model
    @State private var renaming: Profiles.Profile?
    @State private var newName = ""
    @State private var photoFor: String?
    @State private var pick: PhotosPickerItem?
    @State private var confirmRemove: Profiles.Profile?

    var body: some View {
        let _ = model.profilesVersion
        let all = Profiles.list()
        List {
            Section {
                ForEach(all) { p in
                    HStack(spacing: 12) {
                        ProfileBadge(profile: p, size: 44)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(p.title).font(.headline)
                            if !p.detail.isEmpty { Text(p.detail).font(.caption).foregroundStyle(.secondary) }
                            if p.id != model.repo.profile && !Profiles.hasLogin(p.id) { Text("Reconnexion nécessaire").font(.caption2).foregroundStyle(.orange) }
                        }
                        Spacer()
                        if p.id == model.repo.profile { Image(systemName: "checkmark.circle.fill").foregroundStyle(.tint) }
                    }
                    .contentShape(Rectangle())
                    .onTapGesture { if p.id != model.repo.profile { Task { await model.switchProfile(p.id) } } }
                    .contextMenu {
                        Button("Renommer", systemImage: "pencil") { newName = p.label; renaming = p }
                        Button("Changer la photo", systemImage: "photo") { photoFor = p.id }
                        if Profiles.photo(p.id) != nil { Button("Retirer la photo", systemImage: "xmark") { model.setProfilePhoto(p.id, nil) } }
                        if p.id != model.repo.profile { Button("Supprimer", systemImage: "trash", role: .destructive) { confirmRemove = p } }
                    }
                    .swipeActions { if p.id != model.repo.profile { Button("Supprimer", role: .destructive) { confirmRemove = p } } }
                }
            } footer: { Text("Touche un compte pour l'ouvrir, maintiens le doigt pour le renommer ou changer sa photo. Chaque compte a ses propres données, réglages, potes et conversations IA.") }
            Section {
                Button { Task { await model.addProfile() } } label: { Label("Ajouter un compte", systemImage: "plus.circle.fill") }
            }
        }
        .navigationTitle("Comptes")
        .alert("Renommer", isPresented: Binding(get: { renaming != nil }, set: { if !$0 { renaming = nil } })) {
            TextField("Nom affiché", text: $newName)
            Button("OK") { if let r = renaming { model.renameProfile(r.id, newName) } }
            Button("Annuler", role: .cancel) {}
        }
        .confirmationDialog("Supprimer ce compte de l'appareil ?", isPresented: Binding(get: { confirmRemove != nil }, set: { if !$0 { confirmRemove = nil } }), titleVisibility: .visible) {
            Button("Supprimer", role: .destructive) { if let p = confirmRemove { model.removeProfile(p.id) } }
        } message: { Text("Ses identifiants, son cache, ses potes et ses conversations seront effacés de cet appareil.") }
        .photosPicker(isPresented: Binding(get: { photoFor != nil }, set: { if !$0 && pick == nil { photoFor = nil } }), selection: $pick, matching: .images)
        .onChange(of: pick) { _, item in
            Task {
                defer { pick = nil; photoFor = nil }
                guard let item, let id = photoFor, let d = try? await item.loadTransferable(type: Data.self), let img = UIImage(data: d) else { return }
                model.setProfilePhoto(id, img.resized(300).jpegData(compressionQuality: 0.85))
            }
        }
    }
}

// MARK: - Updates

struct UpdatesView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var releases: [Release] = []
    @State private var loading = false
    @State private var error: String?
    @State private var repo = Updates.repo
    @State private var auto = Updates.autoCheck

    private var latest: Release? { releases.first { Updates.isNewer($0.version, than: Updates.current) } }

    var body: some View {
        List {
            Section {
                HStack(spacing: 14) {
                    Image(AppIcons.previewName(AppIcons.current)).resizable().frame(width: 56, height: 56).clipShape(RoundedRectangle(cornerRadius: 13, style: .continuous))
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Ardoise \(Updates.current)").font(.headline)
                        if loading { Text("Recherche de mises à jour…").font(.caption).foregroundStyle(.secondary) }
                        else if let l = latest { Text("Version \(l.version) disponible").font(.caption.bold()).foregroundStyle(.tint) }
                        else if error == nil { Text("Ardoise est à jour").font(.caption).foregroundStyle(.green) }
                    }
                }
                if let l = latest {
                    if let ipa = l.ipaURL, let u = URL(string: ipa) {
                        Button { openURL(u) } label: { Label("Télécharger l'IPA \(l.version)\(l.ipaSize > 0 ? " (\(ByteCountFormatter.string(fromByteCount: Int64(l.ipaSize), countStyle: .file)))" : "")", systemImage: "arrow.down.circle.fill") }
                    }
                    if let p = l.pageURL, let u = URL(string: p) { Button { openURL(u) } label: { Label("Voir sur GitHub", systemImage: "safari") } }
                    Text("Sur iPhone, une application installée hors App Store ne peut pas se mettre à jour toute seule : télécharge l'IPA puis réinstalle-la avec Sideloadly (tes données sont conservées).")
                        .font(.caption).foregroundStyle(.secondary)
                }
                if let error { Label(error, systemImage: "exclamationmark.triangle").font(.caption).foregroundStyle(.orange) }
                Button("Rechercher maintenant") { Task { await load() } }.disabled(loading)
            }
            Section("Nouveautés") {
                ForEach(releases.isEmpty ? Changelog.entries : releases) { r in
                    DisclosureGroup {
                        MarkdownView(text: r.notes.nonEmpty ?? "—").font(.subheadline)
                    } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("\(r.version) · \(r.title)").font(.subheadline.weight(.semibold))
                            if let d = r.date { Text(d.formatted(date: .long, time: .omitted)).font(.caption).foregroundStyle(.secondary) }
                        }
                    }
                }
            }
            Section {
                Toggle("Vérifier automatiquement", isOn: $auto).onChange(of: auto) { _, v in Updates.autoCheck = v }
                TextField("Dépôt GitHub", text: $repo).textInputAutocapitalization(.never).autocorrectionDisabled()
                    .onSubmit { Updates.repo = repo; repo = Updates.repo; Task { await load() } }
            } header: { Text("Source") } footer: { Text("Les versions sont publiées sur GitHub Releases (fichier .ipa).") }
        }
        .navigationTitle("Mises à jour")
        .task { await load() }
        .refreshable { await load() }
    }

    private func load() async {
        loading = true; error = nil
        defer { loading = false }
        do { releases = try await Updates.fetchReleases() } catch { self.error = error.localizedDescription }
    }
}
