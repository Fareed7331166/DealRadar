package com.dealradar.app

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.dealradar.data.remote.PhoneAuthException
import com.dealradar.data.remote.PhoneAuthException.Kind
import com.dealradar.data.remote.SocialAccount
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * "Continue with Google": Android's Credential Manager shows the account chooser, Google hands back an ID token, and Firebase turns it into a
 * Firebase session (so the app's token provider and the server's token check work exactly as for a phone sign-in).
 *
 * UNVERIFIED: written without an Android SDK to compile or a device to run on. Setup (docs/BACKEND.md, "Google and Apple sign-in"):
 * turn on the Google provider in Firebase Authentication, add this app's SHA-1 and SHA-256 fingerprints in Project settings, and download
 * google-services.json AGAIN, so it lists the web OAuth client that becomes the `default_web_client_id` string used below.
 */
internal object GoogleSignIn {
    suspend fun signIn(activity: Activity, auth: FirebaseAuth): SocialAccount {
        val webClientId = webClientId(activity) ?: throw PhoneAuthException(
            Kind.NotConfigured,
            "default_web_client_id is missing. Turn on Google in Firebase Authentication, add your SHA fingerprints, and download google-services.json again.",
        )
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(webClientId).build())
            .build()

        val credential = try {
            CredentialManager.create(activity).getCredential(activity, request).credential
        } catch (e: GetCredentialCancellationException) {
            throw PhoneAuthException(Kind.Cancelled, "The sign-in sheet was closed.", e)
        } catch (e: NoCredentialException) {
            throw PhoneAuthException(Kind.NoAccount, "No Google account on this device.", e)
        } catch (e: GetCredentialException) {
            throw PhoneAuthException(Kind.Failed, e.message.orEmpty(), e)
        }
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw PhoneAuthException(Kind.Failed, "Google returned a kind of credential we don't use.")
        }
        val google = try {
            GoogleIdTokenCredential.createFrom(credential.data)
        } catch (e: GoogleIdTokenParsingException) {
            throw PhoneAuthException(Kind.Failed, "Google's answer could not be read.", e)
        }

        try {
            auth.signInWithCredential(GoogleAuthProvider.getCredential(google.idToken, null)).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseNetworkException) {
            throw PhoneAuthException(Kind.Network, e.message.orEmpty(), e)
        } catch (e: Exception) {
            throw PhoneAuthException(Kind.Failed, e.message.orEmpty(), e)
        }
        val user = auth.currentUser
        return SocialAccount(email = user?.email ?: google.id, displayName = user?.displayName ?: google.displayName)
    }

    /** The web OAuth client id the google-services plugin writes into the app's resources, looked up by name so a build without it still compiles. */
    private fun webClientId(activity: Activity): String? {
        val id = activity.resources.getIdentifier("default_web_client_id", "string", activity.packageName)
        return if (id == 0) null else activity.getString(id).takeIf { it.isNotBlank() }
    }
}
