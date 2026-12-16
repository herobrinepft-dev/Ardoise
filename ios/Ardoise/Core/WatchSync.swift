import Foundation
import WatchConnectivity

/// iPhone side of the Apple Watch link: pushes a compact summary, receives "refresh" and
/// "homework done" requests from the watch.
final class WatchSync: NSObject, WCSessionDelegate, @unchecked Sendable {
    static let shared = WatchSync()

    /// Set by the app model: performs a refresh / toggles a homework, then pushes again.
    var onRefresh: (() -> Void)?
    var onHomeworkDone: ((Int, Bool) -> Void)?
    var payloadBuilder: (() -> WatchPayload?)?

    func activate() {
        guard WCSession.isSupported() else { return }
        WCSession.default.delegate = self
        WCSession.default.activate()
    }

    @MainActor
    func push(_ snap: WidgetSnapshot, homework: [Homework], account: Account) {
        guard WCSession.isSupported(), WCSession.default.activationState == .activated, WCSession.default.isPaired, WCSession.default.isWatchAppInstalled else { return }
        guard var p = payloadBuilder?() else { return }
        p.snapshot = snap
        guard let data = p.encoded() else { return }
        try? WCSession.default.updateApplicationContext(["payload": data])
    }

    // MARK: WCSessionDelegate

    func session(_ session: WCSession, activationDidCompleteWith activationState: WCSessionActivationState, error: Error?) {}
    func sessionDidBecomeInactive(_ session: WCSession) {}
    func sessionDidDeactivate(_ session: WCSession) { WCSession.default.activate() }

    func session(_ session: WCSession, didReceiveMessage message: [String: Any]) { handle(message) }
    func session(_ session: WCSession, didReceiveUserInfo userInfo: [String: Any] = [:]) { handle(userInfo) }
    func session(_ session: WCSession, didReceiveMessage message: [String: Any], replyHandler: @escaping ([String: Any]) -> Void) {
        handle(message); replyHandler(["ok": true])
    }

    private func handle(_ m: [String: Any]) {
        DispatchQueue.main.async { [self] in
            switch m["action"] as? String {
            case "refresh": onRefresh?()
            case "hwdone": if let id = m["id"] as? Int { onHomeworkDone?(id, m["done"] as? Bool ?? true) }
            default: break
            }
        }
    }
}
