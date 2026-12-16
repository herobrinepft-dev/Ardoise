import Foundation

struct EDError: LocalizedError {
    let code: Int
    let message: String
    var errorDescription: String? { message }
}

enum LoginResult { case success(JSON), doubleAuth }

struct QcmOption: Hashable { let raw: String; let label: String }
struct QcmQuestion { let question: String; let options: [QcmOption] }

/// Minimal client for the (unofficial) École Directe JSON API.
/// Every call is a POST with a `verbe` query parameter and a form body `data=<json>`.
final class EDApi: @unchecked Sendable {
    static let api = "https://api.ecoledirecte.com/v3/"
    static let version = "4.75.0"
    // The session token is bound to the User-Agent that obtained it: keep it constant.
    static let userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    static func friendly(_ code: Int, _ message: String) -> String {
        switch code {
        case 505: return "Identifiant ou mot de passe incorrect."
        case 516: return "Ton établissement a fermé l'accès à École Directe pour le moment."
        case 517: return "La version de l'API utilisée n'est plus acceptée. Une mise à jour d'Ardoise est nécessaire."
        case 520, 525: return "Ta session a expiré. Reconnecte-toi."
        case 535: return "Ton établissement n'est pas disponible actuellement (vacances ou maintenance)."
        case 40129: return "Requête refusée par le serveur."
        default: return message.isEmpty ? "Erreur inattendue (code \(code))." : message
        }
    }

    private let cookieStorage = HTTPCookieStorage()
    let session: URLSession
    private let lock = NSLock()
    private var _token: String?
    private var twoFaToken: String?
    var token: String? {
        get { lock.withLock { _token } }
        set { lock.withLock { _token = newValue } }
    }

    /// Called when the token expired: must log in again (and update `token`).
    var reloginHandler: (() async throws -> Void)?
    private let relogin = AsyncLock()

    init() {
        let c = URLSessionConfiguration.ephemeral
        c.httpCookieStorage = cookieStorage
        c.httpCookieAcceptPolicy = .always
        c.timeoutIntervalForRequest = 40
        session = URLSession(configuration: c)
    }

    private func request(_ url: String, post payload: JSON?) -> URLRequest {
        var r = URLRequest(url: URL(string: url)!)
        r.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent")
        r.setValue("application/json, text/plain, */*", forHTTPHeaderField: "Accept")
        r.setValue("fr-FR,fr;q=0.9", forHTTPHeaderField: "Accept-Language")
        r.setValue("https://www.ecoledirecte.com", forHTTPHeaderField: "Origin")
        r.setValue("https://www.ecoledirecte.com/", forHTTPHeaderField: "Referer")
        if let payload {
            r.httpMethod = "POST"
            r.setValue("application/x-www-form-urlencoded; charset=UTF-8", forHTTPHeaderField: "Content-Type")
            let json = String(data: jsonData(payload), encoding: .utf8) ?? "{}"
            var allowed = CharacterSet.alphanumerics; allowed.insert(charactersIn: "-._*")
            r.httpBody = Data(("data=" + (json.addingPercentEncoding(withAllowedCharacters: allowed) ?? "")).utf8)
        }
        return r
    }

    private func execute(_ req: URLRequest) async throws -> JSON {
        let (data, resp): (Data, URLResponse)
        do { (data, resp) = try await session.data(for: req) } catch {
            throw EDError(code: -2, message: "Impossible de joindre École Directe. Vérifie ta connexion.")
        }
        let http = resp as? HTTPURLResponse
        guard !data.isEmpty else { throw EDError(code: http?.statusCode ?? -1, message: "Le serveur n'a pas répondu (HTTP \(http?.statusCode ?? 0)).") }
        guard let json = parseJSON(data) else { throw EDError(code: -1, message: "Réponse inattendue du serveur (HTTP \(http?.statusCode ?? 0)).") }
        let newToken = json.str("token").nonEmpty ?? (http?.value(forHTTPHeaderField: "X-Token") ?? "")
        if !newToken.isEmpty { token = newToken }
        if let fa = http?.value(forHTTPHeaderField: "2fa-token"), !fa.isEmpty { lock.withLock { twoFaToken = fa } }
        return json
    }

    func login(username: String, password: String, fa: (cn: String, cv: String)?) async throws -> LoginResult {
        cookieStorage.cookies?.forEach { cookieStorage.deleteCookie($0) }
        token = nil
        lock.withLock { twoFaToken = nil }
        // 1. GTK cookie (required since 2025).
        _ = try? await session.data(for: request("\(Self.api)login.awp?gtk=1&v=\(Self.version)", post: nil))
        let gtk = cookieStorage.cookies?.first { $0.name == "GTK" }?.value

        // 2. Login.
        var payload: JSON = ["identifiant": username, "motdepasse": password, "isRelogin": false, "uuid": ""]
        if let fa {
            payload["fa"] = [["cn": fa.cn, "cv": fa.cv]]
            payload["cn"] = fa.cn
            payload["cv"] = fa.cv
        }
        var r = request("\(Self.api)login.awp?v=\(Self.version)", post: payload)
        if let gtk { r.setValue(gtk, forHTTPHeaderField: "X-Gtk") }
        let json = try await execute(r)
        let code = json.int("code")
        switch code {
        case 200: return .success(json.obj("data") ?? [:])
        case 250:
            lock.withLock { if twoFaToken == nil { twoFaToken = _token } }
            return .doubleAuth
        default: throw EDError(code: code, message: Self.friendly(code, json.str("message")))
        }
    }

    private func doubleAuth(_ verbe: String, _ payload: JSON) async throws -> JSON {
        let t = lock.withLock { twoFaToken ?? _token }
        var r = request("\(Self.api)connexion/doubleauth.awp?verbe=\(verbe)&v=\(Self.version)", post: payload)
        if let t { r.setValue(t, forHTTPHeaderField: "2fa-token") }
        let json = try await execute(r)
        let code = json.int("code")
        switch code {
        case 200: return json
        case 505: throw EDError(code: code, message: "Mauvaise réponse à la question de sécurité. Réessaie.")
        case 520, 525: throw EDError(code: code, message: "La vérification de sécurité a expiré. Reconnecte-toi.")
        default: throw EDError(code: code, message: Self.friendly(code, json.str("message")))
        }
    }

    func qcmQuestion() async throws -> QcmQuestion {
        let data = try await doubleAuth("get", [:]).obj("data") ?? [:]
        return QcmQuestion(question: decodeB64(data.str("question")),
                           options: data.strs("propositions").map { QcmOption(raw: $0, label: decodeB64($0)) })
    }

    /// Returns (cn, cv) to reuse at every following login.
    func qcmAnswer(_ option: QcmOption) async throws -> (cn: String, cv: String) {
        let data = try await doubleAuth("post", ["choix": option.raw]).obj("data") ?? [:]
        let cn = data.str("cn"), cv = data.str("cv")
        if cn.isEmpty || cv.isEmpty { throw EDError(code: -1, message: "Réponse incorrecte à la question de sécurité.") }
        return (cn, cv)
    }

    func call(_ path: String, verbe: String = "get", payload: JSON = [:], query: String = "", retry: Bool = true) async throws -> JSON {
        let tokenUsed = token
        let sep = path.contains("?") ? "&" : "?"
        var r = request("\(Self.api)\(path)\(sep)verbe=\(verbe)&v=\(Self.version)\(query)", post: payload)
        if let tokenUsed { r.setValue(tokenUsed, forHTTPHeaderField: "X-Token") }
        let json = try await execute(r)
        let code = json.int("code")
        if code == 200 { return json }
        if (code == 520 || code == 525), retry, let handler = reloginHandler {
            try await relogin.run { [self] in
                if token == tokenUsed || token == nil { try await handler() }
            }
            return try await call(path, verbe: verbe, payload: payload, query: query, retry: false)
        }
        throw EDError(code: code, message: Self.friendly(code, json.str("message")))
    }

    func download(_ url: String) async -> Data? {
        let full = url.hasPrefix("//") ? "https:" + url : url
        guard URL(string: full) != nil else { return nil }
        guard let (data, resp) = try? await session.data(for: request(full, post: nil)),
              (resp as? HTTPURLResponse)?.statusCode == 200 else { return nil }
        return data
    }
}

/// Serialises async critical sections (used for relogin).
actor AsyncLock {
    private var busy = false
    private var waiters: [CheckedContinuation<Void, Never>] = []

    func run<T>(_ body: @Sendable () async throws -> T) async rethrows -> T {
        while busy { await withCheckedContinuation { waiters.append($0) } }
        busy = true
        defer {
            busy = false
            if !waiters.isEmpty { waiters.removeFirst().resume() }
        }
        return try await body()
    }
}
