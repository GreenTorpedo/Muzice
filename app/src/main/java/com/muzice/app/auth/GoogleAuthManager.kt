package com.muzice.app.auth

import android.app.Activity
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.muzice.app.BuildConfig
import com.muzice.app.data.model.Account
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class GoogleAuthManager(private val activity: Activity) {

    private val credentialManager = CredentialManager.create(activity)

    val configured: Boolean get() = BuildConfig.GOOGLE_CLIENT_ID.isNotBlank()

    suspend fun signIn(): Result<Account> = withContext(Dispatchers.IO) {
        runCatching {
            if (!configured) error("Missing Google Client ID. Add muziceGoogleClientId to local.properties.")
            val option = GetGoogleIdOption.Builder()
                .setServerClientId(BuildConfig.GOOGLE_CLIENT_ID)
                .setFilterByAuthorizedAccounts(false)
                .setAutoSelectEnabled(false)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(option)
                .build()
            val response = credentialManager.getCredential(activity, request)
            val credential = GoogleIdTokenCredential.createFrom(response.credential.data)
            Account(
                id = credential.id,
                name = credential.displayName ?: "",
                email = credential.id,
                pictureUrl = credential.profilePictureUri?.toString() ?: ""
            )
        }
    }

    suspend fun signOut() {
        runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
    }
}
