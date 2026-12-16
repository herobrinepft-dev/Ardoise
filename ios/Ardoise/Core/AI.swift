import Foundation

// MARK: - Client (llama.cpp, OpenAI-compatible, SSE streaming)

struct ChatTurn { let role: String; let content: String }
struct AIDelta { var content = ""; var reasoning = "" }

enum AIClient {
    private static let session: URLSession = {
        let c = URLSessionConfiguration.default
        c.timeoutIntervalForRequest = 180
        c.timeoutIntervalForResource = 900
        return URLSession(configuration: c)
    }()

    static func base(_ url: String) -> String {
        var s = url.trimmingCharacters(in: .whitespaces)
        while s.hasSuffix("/") { s.removeLast() }
        return s
    }

    /// Returns the model name when the server answers.
    static func ping(_ url: String) async throws -> String {
        guard let u = URL(string: base(url) + "/v1/models") else { throw URLError(.badURL) }
        var r = URLRequest(url: u); r.timeoutInterval = 15
        let (d, resp) = try await session.data(for: r)
        guard (resp as? HTTPURLResponse)?.statusCode == 200 else { throw EDError(code: -1, message: "HTTP \((resp as? HTTPURLResponse)?.statusCode ?? 0)") }
        return parseJSON(d)?.objs("data").first?.str("id").nonEmpty ?? "llama.cpp"
    }

    static func stream(_ url: String, _ turns: [ChatTurn], thinking: Bool) -> AsyncThrowingStream<AIDelta, Error> {
        AsyncThrowingStream { cont in
            let task = Task {
                do {
                    guard let u = URL(string: base(url) + "/v1/chat/completions") else { throw URLError(.badURL) }
                    var r = URLRequest(url: u)
                    r.httpMethod = "POST"
                    r.setValue("application/json", forHTTPHeaderField: "Content-Type")
                    r.setValue("text/event-stream", forHTTPHeaderField: "Accept")
                    r.httpBody = jsonData([
                        "messages": turns.map { ["role": $0.role, "content": $0.content] },
                        "stream": true, "temperature": thinking ? 0.6 : 0.7, "top_p": 0.9, "max_tokens": 4096,
                        "cache_prompt": true, "chat_template_kwargs": ["enable_thinking": thinking],
                    ] as JSON)
                    let (bytes, resp) = try await session.bytes(for: r)
                    if let h = resp as? HTTPURLResponse, h.statusCode != 200 {
                        throw EDError(code: h.statusCode, message: "Le serveur IA a répondu HTTP \(h.statusCode).")
                    }
                    for try await line in bytes.lines {
                        guard line.hasPrefix("data:") else { continue }
                        let payload = line.dropFirst(5).trimmingCharacters(in: .whitespaces)
                        if payload == "[DONE]" { break }
                        guard let j = parseJSON(Data(payload.utf8)) else { continue }
                        if let e = j.obj("error") { throw EDError(code: -1, message: e.str("message").nonEmpty ?? "Erreur du serveur IA") }
                        guard let delta = j.objs("choices").first?.obj("delta") else { continue }
                        let c = delta["content"] as? String ?? "", rs = delta["reasoning_content"] as? String ?? ""
                        if !c.isEmpty || !rs.isEmpty { cont.yield(AIDelta(content: c, reasoning: rs)) }
                    }
                    cont.finish()
                } catch is CancellationError {
                    cont.finish()
                } catch {
                    cont.finish(throwing: (error as? URLError)?.code == .cancelled ? nil : error)
                }
            }
            cont.onTermination = { _ in task.cancel() }
        }
    }

    /// Non-streamed helper: collects the whole answer.
    static func complete(_ url: String, _ turns: [ChatTurn], thinking: Bool = false) async throws -> String {
        var out = ""
        for try await d in stream(url, turns, thinking: thinking) { out += d.content }
        return splitThinking(out).answer
    }
}

/// Splits "<think>…</think>" blocks (Qwen) from the visible answer.
func splitThinking(_ raw: String) -> (thinking: String, answer: String) {
    guard let s = raw.range(of: "<think>") else { return ("", raw) }
    guard let e = raw.range(of: "</think>", range: s.upperBound..<raw.endIndex) else {
        return (String(raw[s.upperBound...]), String(raw[..<s.lowerBound]))
    }
    return (String(raw[s.upperBound..<e.lowerBound]).trimmingCharacters(in: .whitespacesAndNewlines),
            (String(raw[..<s.lowerBound]) + String(raw[e.upperBound...])).trimmingCharacters(in: .whitespacesAndNewlines))
}

// MARK: - School context (anonymised: no name, login or school)

func fmt(_ v: Double?, _ digits: Int = 2) -> String {
    guard let v else { return "?" }
    var s = String(format: "%.\(digits)f", v).replacingOccurrences(of: ".", with: ",")
    if s.contains(",") { while s.hasSuffix("0") { s.removeLast() }; if s.hasSuffix(",") { s.removeLast() } }
    return s
}

private let longDay: DateFormatter = { let f = DateFormatter(); f.locale = Locale(identifier: "fr_FR"); f.dateFormat = "EEEE d MMMM yyyy"; return f }()
let shortDay: DateFormatter = { let f = DateFormatter(); f.locale = Locale(identifier: "fr_FR"); f.dateFormat = "dd/MM"; return f }()

enum AIContext {
    static func build(className: String, grades: GradesData?, homework: [Homework], lessons: [Lesson], life: SchoolLife?, maxChars: Int = 12_000) -> String {
        var s = "Date du jour : \(longDay.string(from: Date())).\n"
        if !className.isEmpty { s += "Classe de l'élève : \(className).\n" }
        if let grades, !grades.periods.isEmpty, let period = Averages.currentPeriod(grades) {
            let subjects = Averages.buildSubjects(period, grades.grades)
            let general = period.officialGeneral ?? Averages.generalOf(subjects)
            s += "\n## Résultats — \(period.name)\n"
            s += "Moyenne générale : \(fmt(general))/20\(period.classGeneral.map { " (moyenne de classe \(fmt($0)))" } ?? "").\n"
            s += "Par matière (moyenne élève | moyenne classe | coef) puis dernières notes :\n"
            for sub in subjects.sorted(by: { ($0.shownAvg ?? 99) < ($1.shownAvg ?? 99) }) {
                s += "- \(sub.name) : \(fmt(sub.shownAvg)) | \(fmt(sub.classAvg)) | coef \(fmt(sub.coef))"
                let last = sub.grades.prefix(6)
                if !last.isEmpty {
                    s += " — " + last.map { g in
                        "\(g.display)/\(fmt(g.outOf))\(g.classAvg.map { " (cl. \(fmt($0)))" } ?? "") « \(g.title.prefix(60)) »\(g.date.map { " " + shortDay.string(from: $0) } ?? "")"
                    }.joined(separator: "; ")
                }
                s += "\n"
            }
            let previous = grades.periods.filter { !$0.annual && $0.end != nil && period.start != nil && $0.end! < period.start! }
            if !previous.isEmpty {
                s += "Moyennes des périodes précédentes : " + previous.map { p in
                    "\(p.name) \(fmt(p.officialGeneral ?? Averages.generalOf(Averages.buildSubjects(p, grades.grades))))"
                }.joined(separator: ", ") + "\n"
            }
        }
        let today = Date().startOfDay
        let upcoming = homework.filter { $0.due >= today }.prefix(15)
        if !upcoming.isEmpty {
            s += "\n## Devoirs à venir\n"
            for h in upcoming {
                s += "- \(shortDay.string(from: h.due)) \(h.subject)\(h.isTest ? " [CONTRÔLE]" : "")\(h.done ? " [fait]" : "") : \(stripHTML(h.html).replacingOccurrences(of: "\n", with: " ").prefix(220))\n"
            }
        }
        let sessions = homework.filter { !$0.sessionHtml.isEmpty }.prefix(10)
        if !sessions.isEmpty {
            s += "\n## Contenus de cours récents\n"
            for h in sessions { s += "- \(h.subject) : \(stripHTML(h.sessionHtml).replacingOccurrences(of: "\n", with: " ").prefix(300))\n" }
        }
        if !lessons.isEmpty {
            s += "\n## Emploi du temps (matières de la semaine)\n"
            let byDay = Dictionary(grouping: lessons.filter { !$0.cancelled }) { $0.start.startOfDay }
            for d in byDay.keys.sorted() { s += "- \(shortDay.string(from: d)) : " + byDay[d]!.map { $0.subject.lowercased() }.joined(separator: ", ") + "\n" }
        }
        if let life {
            s += "\n## Vie scolaire : \(life.absences.count) absence(s) dont \(life.absences.filter { !$0.justified }.count) non justifiée(s), \(life.delays.count) retard(s), \(life.sanctions.filter { !$0.positive }.count) sanction(s), \(life.sanctions.filter(\.positive).count) encouragement(s).\n"
        }
        return String(s.prefix(maxChars))
    }

    static func systemPrompt(_ context: String?) -> String {
        var s = """
        Tu es « Ardoise IA », un tuteur scolaire bienveillant, patient et exigeant pour un élève français.
        Règles :
        - Réponds toujours en français, en tutoyant l'élève, avec un ton encourageant mais honnête.
        - Adapte le niveau d'explication à sa classe. Explique étape par étape et donne des exemples concrets.
        - Formate tes réponses en Markdown simple : titres (##), listes, **gras**, tableaux simples si utile. N'utilise pas LaTeX : écris les formules en texte (ex. x² + 3x = 0, a/b, √2).
        - Pour un exercice, ne donne pas la solution immédiatement si l'élève veut s'entraîner : guide-le, puis corrige ses réponses.
        - Si une information manque, dis-le plutôt que d'inventer. Ne prétends jamais connaître le contenu exact d'un cours qui ne t'a pas été fourni.
        - Reste centré sur la scolarité, l'organisation du travail et la motivation.

        """
        if let context, !context.isEmpty {
            s += "\nVoici les données scolaires actuelles de l'élève (issues de son espace École Directe) :\n" + context
        } else {
            s += "\nL'élève n'a pas partagé ses données scolaires : base-toi uniquement sur ce qu'il te dit."
        }
        return s
    }
}

// MARK: - Quick actions

enum AIAction: String, CaseIterable, Identifiable {
    case analyze, strengths, sheet, exercises, review, ask
    var id: String { rawValue }
    var title: String {
        switch self {
        case .analyze: "Analyser mes notes"; case .strengths: "Forces et difficultés"; case .sheet: "Fiche de révision"
        case .exercises: "Exercices sur mesure"; case .review: "Réviser un cours"; case .ask: "Poser une question"
        }
    }
    var subtitle: String {
        switch self {
        case .analyze: "Moyennes, tendances, comparaison"; case .strengths: "Ce qui va bien, ce qui coince"
        case .sheet: "Synthèse claire d'un chapitre"; case .exercises: "Entraînement corrigé par l'IA"
        case .review: "Quiz interactif, question par question"; case .ask: "Explications détaillées"
        }
    }
    var symbol: String {
        switch self {
        case .analyze: "chart.line.uptrend.xyaxis"; case .strengths: "scalemass"; case .sheet: "doc.text"
        case .exercises: "pencil.and.list.clipboard"; case .review: "questionmark.bubble"; case .ask: "sparkles"
        }
    }
    var needsSubject: Bool { [.sheet, .exercises, .review].contains(self) }

    func prompt(subject: String = "", topic: String = "", count: Int = 5) -> String {
        switch self {
        case .analyze:
            return "Analyse en détail mes notes et ma moyenne : vue d'ensemble, matières en progression ou en baisse, écart avec la moyenne de classe, matières où un petit effort rapporterait le plus de points (en tenant compte des coefficients), puis 3 priorités concrètes pour les prochaines semaines."
        case .strengths:
            return "Identifie mes points forts et mes difficultés à partir de mes résultats. Pour chaque difficulté, explique les causes probables et propose un plan d'action précis (méthode, fréquence, type d'exercices). Termine par un message de motivation."
        case .sheet:
            return "Génère une fiche de révision complète en \(subject)\(topic.isEmpty ? " sur le chapitre actuel (déduis-le de mes devoirs et contenus de cours)" : " sur : \(topic)"). Structure : ## Notions clés, ## Définitions, ## Méthodes / formules, ## Exemple résolu, ## Pièges fréquents, ## Mini-quiz (5 questions, réponses à la fin)."
        case .exercises:
            return "Crée \(count) exercices personnalisés de difficulté progressive en \(subject)\(topic.isEmpty ? " sur le chapitre actuel" : " sur : \(topic)"), adaptés à mon niveau et à mes résultats dans cette matière. Numérote-les et ne donne PAS les corrections : j'enverrai mes réponses et tu me corrigeras en expliquant mes erreurs."
        case .review:
            return "Fais-moi réviser \(subject)\(topic.isEmpty ? "" : " (thème : \(topic))") de façon interactive : pose-moi UNE seule question à la fois, attends ma réponse, corrige-la en expliquant, puis passe à la question suivante en augmentant la difficulté. Commence maintenant par la première question."
        case .ask: return ""
        }
    }
}

// MARK: - Conversations

struct AIMessage: Codable, Identifiable, Equatable {
    var id: Double
    var role: String
    var text: String
    var thinking = ""
    var streaming = false
    var error: String?
    var display = ""
}

struct Conversation: Codable, Identifiable, Equatable {
    var id: Double
    var title: String
    var updated: Double
    var messages: [AIMessage]
    var withData: Bool
}

struct ConversationStore {
    let dir: URL
    init(suffix: String) { dir = Files.dir("ai" + suffix) }

    func list() -> [Conversation] {
        let files = (try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil)) ?? []
        return files.filter { $0.pathExtension == "json" }
            .compactMap { (try? Data(contentsOf: $0)).flatMap { try? JSONDecoder().decode(Conversation.self, from: $0) } }
            .sorted { $0.updated > $1.updated }
    }

    func save(_ c: Conversation) {
        guard c.messages.contains(where: { $0.role == "user" }) else { return }
        var c = c; c.messages = c.messages.filter { !$0.streaming }
        try? JSONEncoder().encode(c).write(to: dir.appendingPathComponent("\(Int64(c.id)).json"))
    }

    func delete(_ id: Double) { try? FileManager.default.removeItem(at: dir.appendingPathComponent("\(Int64(id)).json")) }
    func clear() { list().forEach { delete($0.id) } }
}
