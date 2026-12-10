import SwiftUI
import Shared

/// Hosts the shared Compose Multiplatform UI (`MainViewController` in shared/src/iosMain).
///
/// Demo vs real backend: put your backend address in the `DealRadarBackendURL` key of Info.plist (see project.yml) and add
/// GoogleService-Info.plist to the app target. Leave the URL empty to run on the built-in demo server.
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        let url = (Bundle.main.object(forInfoDictionaryKey: "DealRadarBackendURL") as? String) ?? ""
        let live = !url.isEmpty && Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist") != nil
        // Google AdMob banners for ad positions no merchant bought: only when the build has a banner unit (see project.yml).
        let adUnit = AdMobBootstrap.bannerUnitID
        return MainViewControllerKt.MainViewController(
            backendUrl: live ? url : nil,
            phoneAuth: live ? FirebasePhoneAuthBridge() : nil,
            networkAds: adUnit.isEmpty ? nil : AdMobBannerBridge(unitID: adUnit)
        )
    }
    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct ContentView: View {
    var body: some View {
        ComposeView().ignoresSafeArea(.keyboard)
    }
}
