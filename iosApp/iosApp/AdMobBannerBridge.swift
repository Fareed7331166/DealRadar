import UIKit
import GoogleMobileAds
import Shared

// UNVERIFIED: written on Linux (no Xcode, and no access to Google's SDK docs). Implements the Kotlin `IosBannerBridge` with the Google
// Mobile Ads SDK. Written for SDK v12, where the old `GAD` prefix was dropped from the Swift names (BannerView, Request, MobileAds ...).
// If Xcode reports a name it can't find, check Google's iOS quick start and migration pages for the version you installed.
//
// Requests ask for NON-personalised ads ("npa" = "1"), in line with the app's promise not to profile shoppers. That earns less than
// personalised ads. The App Tracking Transparency prompt is deliberately not shown, so the advertising ID is not used on iOS.
// In the EEA, UK and Switzerland Google also requires a consent message (its UMP SDK): see docs/MONETIZATION.md section 8.

/// Starts the SDK, but only when the build has a banner unit (Info.plist key AdMobBannerUnitID). Called from AppDelegate at launch.
enum AdMobBootstrap {
    static var bannerUnitID: String {
        ((Bundle.main.object(forInfoDictionaryKey: "AdMobBannerUnitID") as? String) ?? "").trimmingCharacters(in: .whitespaces)
    }

    static func startIfConfigured() {
        guard !bannerUnitID.isEmpty else { return }
        let devices = ((Bundle.main.object(forInfoDictionaryKey: "AdMobTestDevices") as? String) ?? "")
            .split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        if !devices.isEmpty { MobileAds.shared.requestConfiguration.testDeviceIdentifiers = devices }
        MobileAds.shared.start(completionHandler: nil)
    }
}

final class AdMobBannerBridge: NSObject, IosBannerBridge, BannerViewDelegate {
    private let unitID: String
    private var views: [String: BannerView] = [:]
    private var slotOf: [ObjectIdentifier: String] = [:]
    private var events: IosBannerEvents?

    init(unitID: String) {
        self.unitID = unitID
        super.init()
    }

    func attach(events: IosBannerEvents) { self.events = events }

    func banner(slot: String, compact: Bool) -> UIView {
        // A view has one parent at a time: take it from wherever a scrolled-away copy of this slot left it.
        if let existing = views[slot] { existing.removeFromSuperview(); return existing }

        let view = BannerView(adSize: compact ? AdSizeBanner : AdSizeLargeBanner) // 320x50, 320x100
        view.adUnitID = unitID
        view.rootViewController = Self.topViewController()
        view.delegate = self
        views[slot] = view
        slotOf[ObjectIdentifier(view)] = slot

        let request = GoogleMobileAds.Request()
        let extras = GoogleMobileAds.Extras()
        extras.additionalParameters = ["npa": "1"]
        request.register(extras)
        view.load(request)
        return view
    }

    func release() {
        views.values.forEach { $0.removeFromSuperview() }
        views.removeAll()
        slotOf.removeAll()
    }

    // MARK: BannerViewDelegate

    func bannerViewDidReceiveAd(_ bannerView: BannerView) {
        if let slot = slotOf[ObjectIdentifier(bannerView)] { events?.loaded(slot: slot) }
    }

    func bannerView(_ bannerView: BannerView, didFailToReceiveAdWithError error: Error) {
        if let slot = slotOf[ObjectIdentifier(bannerView)] { events?.failed(slot: slot) }
    }

    private static func topViewController() -> UIViewController? {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        var top = scene?.windows.first(where: { $0.isKeyWindow })?.rootViewController
        while let presented = top?.presentedViewController { top = presented }
        return top
    }
}
