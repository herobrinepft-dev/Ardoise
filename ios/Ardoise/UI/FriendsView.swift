import SwiftUI
import CoreImage.CIFilterBuiltins
import VisionKit
import AVFoundation

struct FriendsView: View {
    @Environment(AppModel.self) private var model
    @State private var showShare = false
    @State private var showScan = false
    @State private var showPaste = false
    @State private var pasted = ""

    var body: some View {
        List {
            Section {
                HStack(spacing: 12) {
                    Button { showShare = true } label: { tile("Partager", "qrcode", model.accent) }
                    Button { showScan = true } label: { tile("Scanner", "qrcode.viewfinder", .green) }
                    Button { pasted = UIPasteboard.general.string ?? ""; showPaste = true } label: { tile("Coller", "doc.on.clipboard", .orange) }
                }
                .buttonStyle(.plain)
                .listRowBackground(Color.clear).listRowInsets(EdgeInsets())
            } footer: {
                Text("Aucun serveur : ton emploi du temps passe uniquement par le QR code ou le lien que tu partages. Tu choisis qui peut l'ajouter et combien de temps.")
            }
            let requests = model.friends.filter(\.isRequest)
            if !requests.isEmpty {
                Section("Demandes") {
                    ForEach(requests) { f in
                        HStack {
                            FriendDot(friend: f)
                            VStack(alignment: .leading) { Text(f.name).font(.headline); Text("veut voir ton emploi du temps aussi").font(.caption).foregroundStyle(.secondary) }
                            Spacer()
                            Button("Accepter") { model.acceptFriend(f.id); showShare = true }.buttonStyle(.borderedProminent).controlSize(.small)
                        }
                        .swipeActions { Button("Refuser", role: .destructive) { model.removeFriend(f.id) } }
                    }
                }
            }
            Section("Mes potes") {
                let list = model.friends.filter { !$0.isRequest }
                if list.isEmpty { Text("Ajoute tes potes pour voir vos cours en commun dans l'agenda.").foregroundStyle(.secondary) }
                ForEach(list) { f in
                    NavigationLink { FriendDetailView(friendId: f.id) } label: {
                        HStack(spacing: 12) {
                            FriendDot(friend: f)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(f.name).font(.headline)
                                Text(f.expired ? "Partage expiré" : f.hidden ? "Masqué de l'agenda" : "\(f.className.isEmpty ? "" : f.className + " · ")jusqu'au \(shortDay.string(from: f.expires))")
                                    .font(.caption).foregroundStyle(f.expired ? .orange : .secondary)
                            }
                            Spacer()
                            let common = model.lessonsAround.filter { l in Friends.commonWith(l, [f]).count > 0 }.count
                            if common > 0 && !f.expired { Text("\(common) cours en commun").font(.caption2.bold()).foregroundStyle(.tint) }
                        }
                    }
                    .swipeActions { Button("Retirer", role: .destructive) { model.removeFriend(f.id) } }
                }
            }
        }
        .navigationTitle("Mes potes")
        .sheet(isPresented: $showShare) { ShareCodeSheet() }
        .sheet(isPresented: $showScan) { ScannerSheet { code in showScan = false; model.importFriend(code) } }
        .alert("Coller un code", isPresented: $showPaste) {
            TextField("ARD1:… ou lien ardoise://", text: $pasted)
            Button("Ajouter") { model.importFriend(pasted) }
            Button("Annuler", role: .cancel) {}
        }
        .onAppear { model.reloadLocal() }
    }

    private func tile(_ t: String, _ s: String, _ c: Color) -> some View {
        VStack(spacing: 8) {
            Image(systemName: s).font(.title2).foregroundStyle(.white).frame(width: 50, height: 50).background(c.gradient, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            Text(t).font(.caption.weight(.semibold)).foregroundStyle(.primary)
        }
        .frame(maxWidth: .infinity).card(padding: 12)
    }
}

struct FriendDot: View {
    let friend: Friends.Friend
    var size: CGFloat = 40
    var body: some View {
        Text(String(friend.name.prefix(1)).uppercased()).font(.system(size: size * 0.42, weight: .bold, design: .rounded)).foregroundStyle(.white)
            .frame(width: size, height: size).background(Color(hex: Friends.colors[friend.color % Friends.colors.count]).gradient, in: Circle())
    }
}

func qrImage(_ text: String) -> UIImage? {
    let f = CIFilter.qrCodeGenerator()
    f.message = Data(text.utf8)
    f.correctionLevel = "M"
    guard let out = f.outputImage?.transformed(by: CGAffineTransform(scaleX: 10, y: 10)),
          let cg = CIContext().createCGImage(out, from: out.extent) else { return nil }
    return UIImage(cgImage: cg)
}

struct ShareCodeSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var share = Friends.MyShare(name: "")
    @State private var code: String?
    @State private var request = true
    @State private var building = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    if let code, let img = qrImage(Friends.linkFor(code)) {
                        VStack(spacing: 12) {
                            Image(uiImage: img).interpolation(.none).resizable().scaledToFit().frame(maxWidth: 260)
                                .padding(12).background(.white, in: RoundedRectangle(cornerRadius: 16))
                            Text("Fais scanner ce code avec Ardoise (iPhone ou Android)").font(.caption).foregroundStyle(.secondary).multilineTextAlignment(.center)
                            ShareLink(item: "Ajoute mon emploi du temps dans Ardoise : \(Friends.linkFor(code))") { Label("Envoyer le lien", systemImage: "square.and.arrow.up") }
                                .buttonStyle(.borderedProminent)
                        }
                        .frame(maxWidth: .infinity).padding(.vertical, 8)
                    } else if building { ProgressView().frame(maxWidth: .infinity) }
                }
                Section("Ce que tu partages") {
                    TextField("Prénom affiché", text: $share.name)
                    Toggle("Salles", isOn: $share.includeRooms)
                    Toggle("Professeurs", isOn: $share.includeTeachers)
                    Stepper("\(share.weeks) semaine\(share.weeks > 1 ? "s" : "")", value: $share.weeks, in: 1...4)
                    Toggle("Demander son emploi du temps en retour", isOn: $request)
                }
                Section {
                    Picker("Qui peut l'ajouter", selection: $share.audience) { ForEach(Friends.Audience.allCases) { Text($0.label).tag($0) } }
                } footer: { Text(share.audience.detail + ". Le partage expire automatiquement.") }
            }
            .navigationTitle("Partager mon planning").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("OK") { dismiss() } } }
            .onAppear { share = model.myShare() }
            .task(id: "\(share.name)\(share.includeRooms)\(share.includeTeachers)\(share.weeks)\(share.audience)\(request)") {
                guard !share.name.isEmpty else { return }
                building = true
                model.saveShare(share)
                code = await model.buildFriendCode(share, request: request)
                building = false
            }
        }
    }
}

struct ScannerSheet: View {
    let onCode: (String) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Group {
                if DataScannerViewController.isSupported && DataScannerViewController.isAvailable {
                    QRScanner(onCode: onCode).ignoresSafeArea()
                } else {
                    EmptyState(symbol: "camera.fill", title: "Scanner indisponible",
                               message: "Autorise l'accès à l'appareil photo dans Réglages > Ardoise, ou colle le lien reçu.")
                }
            }
            .navigationTitle("Scanner un code").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Fermer") { dismiss() } } }
        }
    }
}

struct QRScanner: UIViewControllerRepresentable {
    let onCode: (String) -> Void

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let vc = DataScannerViewController(recognizedDataTypes: [.barcode(symbologies: [.qr])], qualityLevel: .balanced,
                                           isHighFrameRateTrackingEnabled: false, isHighlightingEnabled: true)
        vc.delegate = context.coordinator
        try? vc.startScanning()
        return vc
    }
    func updateUIViewController(_ vc: DataScannerViewController, context: Context) {}
    func makeCoordinator() -> Coordinator { Coordinator(onCode: onCode) }

    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        let onCode: (String) -> Void
        var done = false
        init(onCode: @escaping (String) -> Void) { self.onCode = onCode }
        func dataScanner(_ s: DataScannerViewController, didAdd items: [RecognizedItem], allItems: [RecognizedItem]) {
            for case .barcode(let b) in items {
                if let v = b.payloadStringValue, Friends.extractCode(v) != nil, !done {
                    done = true; s.stopScanning()
                    UINotificationFeedbackGenerator().notificationOccurred(.success)
                    onCode(v)
                }
            }
        }
    }
}

struct FriendDetailView: View {
    @Environment(AppModel.self) private var model
    let friendId: String
    @State private var day = Date().startOfDay

    var body: some View {
        if let f = model.friends.first(where: { $0.id == friendId }) {
            let mine = model.weeks[day.monday]?.value ?? []
            let cmp = Friends.compare(mine, f, day: day)
            List {
                Section {
                    HStack(spacing: 14) {
                        FriendDot(friend: f, size: 56)
                        VStack(alignment: .leading) {
                            Text(f.name).font(.title2.bold())
                            Text([f.className, "partage jusqu'au \(shortDay.string(from: f.expires))"].filter { !$0.isEmpty }.joined(separator: " · ")).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                    DatePicker("Jour", selection: $day, displayedComponents: .date)
                }
                Section("En commun") {
                    if cmp.common.isEmpty { Text("Aucun cours en commun ce jour-là.").foregroundStyle(.secondary) }
                    ForEach(cmp.common, id: \.0.id) { l, _ in
                        HStack { SubjectIcon(name: l.subject, code: l.subjectCode, size: 32); Text(l.subject.cap); Spacer(); Text("\(l.start.hm)–\(l.end.hm)").font(.caption.monospacedDigit()) }
                    }
                }
                if !cmp.slots.isEmpty {
                    Section("Créneaux ensemble") {
                        ForEach(cmp.slots, id: \.self) { s in
                            Label { HStack { Text(s.kind.label); Spacer(); Text("\(s.start.hm)–\(s.end.hm)").font(.caption.monospacedDigit()) } } icon: { Image(systemName: s.kind.symbol) }
                        }
                    }
                }
                Section("Son emploi du temps") {
                    if cmp.theirs.isEmpty { Text("Pas de cours partagé ce jour-là.").foregroundStyle(.secondary) }
                    ForEach(cmp.theirs, id: \.self) { l in
                        VStack(alignment: .leading) {
                            Text(l.subject.cap).font(.subheadline.weight(.semibold))
                            Text(["\(l.start.hm)–\(l.end.hm)", l.room.nonEmpty, l.teacher.nonEmpty].compactMap { $0 }.joined(separator: " · ")).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
                Section {
                    Toggle("Afficher dans mon agenda", isOn: Binding(get: { !f.hidden }, set: { model.hideFriend(f.id, !$0) }))
                    if !f.sharedBack { Button("J'ai partagé mon planning en retour") { model.markSharedBack(f.id) } }
                    Button("Retirer \(f.name)", role: .destructive) { model.removeFriend(f.id) }
                }
            }
            .navigationTitle(f.name).navigationBarTitleDisplayMode(.inline)
            .task(id: day.monday) { if model.weeks[day.monday]?.value == nil { await model.loadWeek(day.monday, quiet: true) } }
        } else {
            EmptyState(symbol: "person.fill.questionmark", title: "Introuvable")
        }
    }
}
