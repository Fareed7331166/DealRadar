import Foundation
import FirebaseAuth
import Shared

// UNVERIFIED: written on Linux (no Xcode). Implements the Kotlin `IosPhoneAuthBridge` with Firebase Authentication.
// Error kinds are the names of PhoneAuthException.Kind in the shared code.
final class FirebasePhoneAuthBridge: IosPhoneAuthBridge {
    private var verificationID: String?
    private var apple: AppleSignInRunner?

    // Apple only: the other social sign-in (Google) is offered on Android, and Apple requires its own button next to any other social sign-in.
    var socialProviders: [String] { ["Apple"] }

    func signInWith(provider: String, done: @escaping (String?, String?) -> Void) {
        guard provider == "Apple" else { done("NotConfigured", nil); return }
        let runner = AppleSignInRunner()
        apple = runner
        runner.start { [weak self] kind, email in
            self?.apple = nil
            done(kind, email)
        }
    }

    func sendCode(phoneE164: String, done: @escaping (String?) -> Void) {
        PhoneAuthProvider.provider().verifyPhoneNumber(phoneE164, uiDelegate: nil) { [weak self] id, error in
            if let error = error { done(Self.kind(of: error)); return }
            self?.verificationID = id
            done(nil)
        }
    }

    func confirmCode(code: String, done: @escaping (String?) -> Void) {
        guard let id = verificationID else { done("ExpiredCode"); return }
        let credential = PhoneAuthProvider.provider().credential(withVerificationID: id, verificationCode: code)
        Auth.auth().signIn(with: credential) { _, error in
            done(error.map { Self.kind(of: $0) })
        }
    }

    func idToken(done: @escaping (String?) -> Void) {
        guard let user = Auth.auth().currentUser else { done(nil); return }
        // Cached until about to expire, then refreshed by the SDK.
        user.getIDToken { token, _ in done(token) }
    }

    func signOut() {
        try? Auth.auth().signOut()
        verificationID = nil
    }

    static func kind(of error: Error) -> String {
        let ns = error as NSError
        guard ns.domain == AuthErrorDomain, let code = AuthErrorCode(rawValue: ns.code) else { return "Failed" }
        switch code {
        case .invalidPhoneNumber, .missingPhoneNumber: return "InvalidPhone"
        case .tooManyRequests, .quotaExceeded: return "TooManyRequests"
        case .invalidVerificationCode, .missingVerificationCode: return "InvalidCode"
        case .sessionExpired, .invalidVerificationID, .missingVerificationID: return "ExpiredCode"
        case .networkError: return "Network"
        case .webContextCancelled: return "Cancelled"
        case .appNotAuthorized, .missingAppToken, .missingAppCredential, .invalidAppCredential, .captchaCheckFailed: return "NotConfigured"
        default: return "Failed"
        }
    }
}
