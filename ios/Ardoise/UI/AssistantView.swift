import SwiftUI

/// Asks once for consent before anything is sent to the AI server.
struct AIConsentGate<Content: View>: View {
    @Environment(AppModel.self) private var model
    @ViewBuilder var content: () -> Content

    var body: some View {
        if model.settings.aiConsent {
            content()
        } else {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Image(systemName: "sparkles").font(.system(size: 44)).foregroundStyle(model.accent.gradient)
                    Text("Ardoise IA").font(.largeTitle.bold())
                    Text("L'assistant utilise un modèle de langage hébergé sur un serveur externe (llama.cpp).").font(.body)
                    VStack(alignment: .leading, spacing: 10) {
                        Label("Envoyé : ta classe, tes notes, tes devoirs, ton emploi du temps et tes questions.", systemImage: "arrow.up.doc")
                        Label("Jamais envoyé : ton nom, ton identifiant, ton mot de passe ni ton établissement.", systemImage: "lock.shield")
                        Label("Tu peux désactiver le partage des données dans les réglages.", systemImage: "slider.horizontal.3")
                        Label("Les réponses de l'IA peuvent contenir des erreurs : vérifie avec tes cours.", systemImage: "exclamationmark.bubble")
                    }
                    .font(.subheadline).card()
                    Button { model.settings.aiConsent = true } label: { Text("J'ai compris, continuer").bold().frame(maxWidth: .infinity).padding(.vertical, 6) }
                        .buttonStyle(.borderedProminent).controlSize(.large)
                }
                .padding().frame(maxWidth: 640).frame(maxWidth: .infinity)
            }
            .pageBackground()
        }
    }
}

struct AssistantView: View {
    @Environment(AppModel.self) private var model
    var prefill: String = ""
    @State private var input = ""
    @State private var action: AIAction?
    @State private var showHistory = false
    @FocusState private var focused: Bool

    var body: some View {
        AIConsentGate {
            VStack(spacing: 0) {
                ScrollViewReader { proxy in
                    ScrollView {
                        LazyVStack(alignment: .leading, spacing: 14) {
                            if let c = model.conversation, !c.messages.isEmpty {
                                ForEach(c.messages) { m in MessageBubble(message: m).id(m.id) }
                            } else {
                                welcome
                            }
                        }
                        .padding().frame(maxWidth: 760).frame(maxWidth: .infinity)
                        Color.clear.frame(height: 1).id("bottom")
                    }
                    .scrollDismissesKeyboard(.interactively)
                    .onChange(of: model.conversation?.messages.last?.text) { _, _ in proxy.scrollTo("bottom", anchor: .bottom) }
                }
                inputBar
            }
            .pageBackground()
        }
        .navigationTitle("Assistant IA")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                Button { showHistory = true } label: { Image(systemName: "clock.arrow.circlepath") }
                Button { model.newConversation() } label: { Image(systemName: "square.and.pencil") }
            }
        }
        .sheet(isPresented: $showHistory) { HistorySheet() }
        .sheet(item: $action) { a in ActionSheet(action: a) }
        .onAppear { if !prefill.isEmpty && input.isEmpty && model.conversation == nil { input = prefill } }
    }

    private var welcome: some View {
        VStack(alignment: .leading, spacing: 16) {
            VStack(alignment: .leading, spacing: 6) {
                Text("Salut \(model.student?.firstName.cap ?? "") 👋").font(.title.bold())
                Text("Je peux analyser tes notes, te faire des fiches de révision ou des exercices sur mesure.").foregroundStyle(.secondary)
            }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 160), spacing: 12)], spacing: 12) {
                ForEach(AIAction.allCases.filter { $0 != .ask }) { a in
                    Button {
                        if a.needsSubject { action = a } else { model.send(a.prompt(), display: a.title) }
                    } label: {
                        VStack(alignment: .leading, spacing: 8) {
                            Image(systemName: a.symbol).font(.title3).foregroundStyle(.tint)
                            Text(a.title).font(.subheadline.weight(.semibold)).foregroundStyle(.primary)
                            Text(a.subtitle).font(.caption).foregroundStyle(.secondary).multilineTextAlignment(.leading)
                        }
                        .frame(maxWidth: .infinity, minHeight: 96, alignment: .topLeading)
                        .card(padding: 14)
                    }
                    .buttonStyle(.plain)
                }
            }
            if !model.settings.aiIncludeData {
                Label("Le partage des données scolaires est désactivé : l'IA ne connaît pas tes notes.", systemImage: "info.circle").font(.caption).foregroundStyle(.secondary)
            }
        }
    }

    private var inputBar: some View {
        HStack(alignment: .bottom, spacing: 10) {
            TextField("Pose ta question…", text: $input, axis: .vertical)
                .lineLimit(1...6).focused($focused)
                .padding(.horizontal, 14).padding(.vertical, 10)
                .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            if model.aiBusy {
                Button { model.stopAI() } label: { Image(systemName: "stop.circle.fill").font(.system(size: 34)) }
            } else {
                Button {
                    model.send(input); input = ""
                } label: { Image(systemName: "arrow.up.circle.fill").font(.system(size: 34)) }
                .disabled(input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
        }
        .padding(.horizontal).padding(.vertical, 8)
        .background(.bar)
    }
}

struct MessageBubble: View {
    @Environment(AppModel.self) private var model
    let message: AIMessage
    @State private var showThinking = false

    var body: some View {
        if message.role == "user" {
            HStack {
                Spacer(minLength: 50)
                Text(message.display.nonEmpty ?? message.text).foregroundStyle(.white)
                    .padding(.horizontal, 14).padding(.vertical, 10)
                    .background(model.accent.gradient, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
                    .textSelection(.enabled)
            }
        } else {
            VStack(alignment: .leading, spacing: 8) {
                if !message.thinking.isEmpty {
                    DisclosureGroup(isExpanded: $showThinking) {
                        Text(message.thinking).font(.caption).foregroundStyle(.secondary)
                    } label: { Label(message.streaming && message.text.isEmpty ? "Réflexion…" : "Réflexion", systemImage: "brain").font(.caption) }
                }
                if message.text.isEmpty && message.streaming {
                    HStack(spacing: 8) { ProgressView(); Text("Ardoise IA écrit…").font(.subheadline).foregroundStyle(.secondary) }
                } else {
                    MarkdownView(text: message.text)
                }
                if let e = message.error { Label(e, systemImage: "exclamationmark.triangle").font(.caption).foregroundStyle(.orange) }
                if !message.streaming && !message.text.isEmpty {
                    HStack(spacing: 16) {
                        Button { UIPasteboard.general.string = message.text } label: { Label("Copier", systemImage: "doc.on.doc") }
                        ShareLink(item: message.text) { Label("Partager", systemImage: "square.and.arrow.up") }
                    }
                    .font(.caption).labelStyle(.iconOnly).foregroundStyle(.secondary)
                }
            }
            .card(padding: 14)
        }
    }
}

struct ActionSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let action: AIAction
    @State private var subject = ""
    @State private var topic = ""
    @State private var count = 5

    private var subjects: [String] {
        guard let g = model.grades.value, let p = Averages.currentPeriod(g) else { return [] }
        return p.subjects.map { $0.name.cap }
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Matière") {
                    Picker("Matière", selection: $subject) {
                        Text("Choisir…").tag("")
                        ForEach(subjects, id: \.self) { Text($0).tag($0) }
                    }
                    TextField("ou écris-la", text: $subject)
                }
                Section {
                    TextField("Chapitre ou thème (facultatif)", text: $topic, axis: .vertical)
                } footer: { Text("Sans thème, l'IA déduit le chapitre actuel de tes devoirs et contenus de cours.") }
                if action == .exercises { Section { Stepper("\(count) exercices", value: $count, in: 1...15) } }
            }
            .navigationTitle(action.title).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Annuler") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Générer") {
                        model.newConversation()
                        model.send(action.prompt(subject: subject, topic: topic, count: count), display: "\(action.title) · \(subject)\(topic.isEmpty ? "" : " — \(topic)")")
                        dismiss()
                    }.disabled(subject.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

struct HistorySheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            List {
                if model.conversations.isEmpty { Text("Aucune conversation enregistrée.").foregroundStyle(.secondary) }
                ForEach(model.conversations) { c in
                    Button { model.openConversation(c); dismiss() } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(c.title).foregroundStyle(.primary).lineLimit(2)
                            Text(Date(timeIntervalSince1970: c.updated / 1000).formatted(.relative(presentation: .named))).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
                .onDelete { idx in idx.map { model.conversations[$0] }.forEach(model.deleteConversation) }
            }
            .navigationTitle("Historique").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("OK") { dismiss() } } }
        }
    }
}
