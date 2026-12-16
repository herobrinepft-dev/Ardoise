import SwiftUI
import UserNotifications

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    static var tappedRoute: ((String) -> Void)?

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        BackgroundRefresh.register()
        UNUserNotificationCenter.current().delegate = self
        WatchSync.shared.activate()
        return true
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner, .list, .sound]
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        if let r = response.notification.request.content.userInfo["route"] as? String {
            await MainActor.run { AppDelegate.tappedRoute?(r) }
        }
    }
}

@main
struct ArdoiseApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @State private var model = AppModel()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .tint(model.accent)
                .preferredColorScheme(model.settings.themeMode == .light ? .light : model.settings.themeMode == .dark ? .dark : nil)
                .onOpenURL { model.handleLink($0) }
                .task {
                    AppDelegate.tappedRoute = { model.route = $0 }
                    await model.start()
                }
        }
        .onChange(of: scenePhase) { _, p in
            if p == .background { BackgroundRefresh.schedule() }
            if p == .active, model.phase == .ready { Task { await model.pushWidgets() } }
        }
    }
}
