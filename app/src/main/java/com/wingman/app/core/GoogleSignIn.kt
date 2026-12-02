package com.wingman.app.core

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/**
 * "Continue with Google": Android's own account sheet (Credential Manager) lists the Google accounts on the phone, the
 * person taps one, and we get an ID token for it. The server (POST /auth/google) checks the token with Google and signs in
 * the account with that email, the same account an emailed code would give.
 *
 * WEB_CLIENT_ID is the "Wingman web + server" OAuth client in the Wingman Google Cloud project: the token is issued for it,
 * and the server accepts it. Android checks this app's package and signing key against the project's
 * Android clients, so a build signed with a key Google doesn't know gets an error instead of a token.
 */
object GoogleSignIn {
    private const val WEB_CLIENT_ID = "209725750809-v9q0ii3kfn6gou8shl6b84aqeke84hqv.apps.googleusercontent.com"

    class Cancelled : Exception("cancelled")

    /** The ID token for the account the person picks; throws [Cancelled] if they close the sheet. */
    suspend fun idToken(activity: Activity): String {
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(WEB_CLIENT_ID).build())
            .build()
        val result = try {
            CredentialManager.create(activity).getCredential(activity, request)
        } catch (e: GetCredentialCancellationException) {
            throw Cancelled()
        } catch (e: NoCredentialException) {
            throw AiException("No Google account on this phone. Add one in Settings, or use your email below.")
        } catch (e: GetCredentialException) {
            throw AiException("Google sign-in didn't work here (${e.type.substringAfterLast('.')}). Use your email below instead.")
        }
        val c = result.credential
        if (c is CustomCredential && c.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            return GoogleIdTokenCredential.createFrom(c.data).idToken
        }
        throw AiException("Google sent something unexpected. Use your email below instead.")
    }
}
