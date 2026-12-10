import SwiftUI
import FirebaseCore
import FirebaseAuth

// UNVERIFIED: written on Linux (no Xcode).
// Firebase phone sign-in on iOS verifies the app with silent push notifications (APNs) or, failing that, a reCAPTCHA page.
// With SwiftUI that needs these AppDelegate hooks. Setup steps: docs/BACKEND.md.
final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        // Only when GoogleService-Info.plist is present (real backend builds); the demo build runs without Firebase.
        if Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist") != nil { FirebaseApp.configure() }
        AdMobBootstrap.startIfConfigured() // Google ads for positions no merchant bought; does nothing without a banner unit
        return true
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        if FirebaseApp.app() != nil { Auth.auth().setAPNSToken(deviceToken, type: .unknown) }
    }

    func application(_ application: UIApplication, didReceiveRemoteNotification userInfo: [AnyHashable: Any],
                     fetchCompletionHandler completionHandler: @escaping (UIBackgroundFetchResult) -> Void) {
        if FirebaseApp.app() != nil, Auth.auth().canHandleNotification(userInfo) { completionHandler(.noData); return }
        completionHandler(.noData)
    }

    func application(_ app: UIApplication, open url: URL, options: [UIApplication.OpenURLOptionsKey: Any] = [:]) -> Bool {
        if FirebaseApp.app() != nil, Auth.auth().canHandle(url) { return true }
        return false
    }
}

@main
struct iOSApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var appDelegate

    var body: some Scene {
        WindowGroup {
            ContentView().ignoresSafeArea(.all)
        }
    }
}
