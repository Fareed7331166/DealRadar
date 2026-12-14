import Foundation
import AuthenticationServices
import CryptoKit
import FirebaseAuth
import UIKit

// UNVERIFIED: written on Linux (no Xcode). "Continue with Apple": Apple's own sheet, then Firebase turns Apple's ID token into a Firebase
// session, exactly as for a phone sign-in. Setup (docs/BACKEND.md, "Google and Apple sign-in"): turn on the Apple provider in Firebase
// Authentication, and enable the "Sign in with Apple" capability for the app id in your Apple Developer account (project.yml adds the entitlement).
final class AppleSignInRunner: NSObject, ASAuthorizationControllerDelegate, ASAuthorizationControllerPresentationContextProviding {
    private var rawNonce: String?
    private var finishOnce: ((String?, String?) -> Void)?
    private var controller: ASAuthorizationController?

    /// Calls `done(errorKind, email)` exactly once: `errorKind` is nil on success, otherwise a PhoneAuthException.Kind name.
    func start(done: @escaping (String?, String?) -> Void) {
        finishOnce = done
        let nonce = Self.randomNonce()
        rawNonce = nonce
        let request = ASAuthorizationAppleIDProvider().createRequest()
        request.requestedScopes = [.fullName, .email]
        request.nonce = Self.sha256(nonce)   // Firebase checks that the token carries the hash of the nonce we keep
        let controller = ASAuthorizationController(authorizationRequests: [request])
        controller.delegate = self
        controller.presentationContextProvider = self
        self.controller = controller
        controller.performRequests()
    }

    func presentationAnchor(for controller: ASAuthorizationController) -> ASPresentationAnchor {
        let windows = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }
        return windows.first ?? ASPresentationAnchor()
    }

    func authorizationController(controller: ASAuthorizationController, didCompleteWithAuthorization authorization: ASAuthorization) {
        guard let apple = authorization.credential as? ASAuthorizationAppleIDCredential,
              let tokenData = apple.identityToken,
              let idToken = String(data: tokenData, encoding: .utf8),
              let nonce = rawNonce else { finish("Failed", nil); return }
        let credential = OAuthProvider.appleCredential(withIDToken: idToken, rawNonce: nonce, fullName: apple.fullName)
        Auth.auth().signIn(with: credential) { [weak self] result, error in
            if let error = error { self?.finish(FirebasePhoneAuthBridge.kind(of: error), nil); return }
            // Apple only sends the email the first time; Firebase keeps it on the user afterwards.
            self?.finish(nil, result?.user.email ?? apple.email)
        }
    }

    func authorizationController(controller: ASAuthorizationController, didCompleteWithError error: Error) {
        let cancelled = (error as? ASAuthorizationError)?.code == .canceled
        finish(cancelled ? "Cancelled" : "Failed", nil)
    }

    private func finish(_ kind: String?, _ email: String?) {
        let done = finishOnce
        finishOnce = nil; rawNonce = nil; controller = nil
        done?(kind, email)
    }

    private static func randomNonce(length: Int = 32) -> String {
        let charset = Array("0123456789ABCDEFGHIJKLMNOPQRSTUVXYZabcdefghijklmnopqrstuvwxyz-._")
        var result = ""
        while result.count < length {
            var bytes = [UInt8](repeating: 0, count: 16)
            guard SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes) == errSecSuccess else { continue }
            for byte in bytes where result.count < length && Int(byte) < charset.count * (256 / charset.count) {
                result.append(charset[Int(byte) % charset.count])
            }
        }
        return result
    }

    private static func sha256(_ input: String) -> String {
        SHA256.hash(data: Data(input.utf8)).map { String(format: "%02x", $0) }.joined()
    }
}
