import SwiftUI
import Shared
import FirebaseCore

/// Hosts the shared Compose Multiplatform UI (`MainViewController` in shared/src/iosMain).
///
/// Three ways to run: with GoogleService-Info.plist in the app target the app reads and writes your Firestore directly, with no server
/// (docs/NO_SERVER.md). Put your server's address in the `DealRadarBackendURL` key of Info.plist (see project.yml) to use your own server
/// instead (docs/BACKEND.md). Without the plist it runs on the built-in demo server.
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        let url = (Bundle.main.object(forInfoDictionaryKey: "DealRadarBackendURL") as? String) ?? ""
        let hasFirebase = Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist") != nil
        let live = !url.isEmpty && hasFirebase
        // No server: the Firebase project the plist belongs to. nil when there is no plist, or a server URL was given.
        let direct = url.isEmpty && hasFirebase
        // Google AdMob banners for ad positions no merchant bought: only when the build has a banner unit (see project.yml).
        let adUnit = AdMobBootstrap.bannerUnitID
        return MainViewControllerKt.MainViewController(
            backendUrl: live ? url : nil,
            phoneAuth: (live || direct) ? FirebasePhoneAuthBridge() : nil,
            networkAds: adUnit.isEmpty ? nil : AdMobBannerBridge(unitID: adUnit),
            firebaseProjectId: direct ? FirebaseApp.app()?.options.projectID : nil,
            firebaseApiKey: direct ? FirebaseApp.app()?.options.apiKey : nil,
            bundleId: direct ? Bundle.main.bundleIdentifier : nil
        )
    }
    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct ContentView: View {
    var body: some View {
        ComposeView().ignoresSafeArea(.keyboard)
    }
}
