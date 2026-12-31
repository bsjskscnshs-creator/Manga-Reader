package com.example.core

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import java.security.MessageDigest
import java.util.UUID

data class GoogleSignInOutcome(
    val idToken: String,
    val rawNonce: String
)

/**
 * Launches Android's native Credential Manager Google Sign-In picker
 * so users can pick an existing Gmail account or add a new one.
 */
object GoogleSignInHelper {
    suspend fun requestGoogleIdToken(activity: Activity): Result<GoogleSignInOutcome> {
        if (!GoogleAuthConfig.isConfigured) {
            return Result.failure(
                IllegalStateException(
                    "GOOGLE_WEB_CLIENT_ID غير مهيأ. أضفه في لوحة Secrets في AI Studio وفعّل مزوّد Google في Supabase Auth."
                )
            )
        }
        return try {
            val rawNonce = UUID.randomUUID().toString()
            val hashedNonce = sha256Hex(rawNonce)

            val signInOption = GetSignInWithGoogleOption.Builder(GoogleAuthConfig.webClientId)
                .setNonce(hashedNonce)
                .build()

            val request = GetCredentialRequest.Builder()
                .addCredentialOption(signInOption)
                .build()

            val credentialManager = CredentialManager.create(activity)
            val result = credentialManager.getCredential(
                request = request,
                context = activity
            )

            val credential = result.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
                Result.success(GoogleSignInOutcome(googleCred.idToken, rawNonce))
            } else {
                Result.failure(IllegalStateException("لم يُرجع نظام Android رمز Google صالحاً."))
            }
        } catch (_: GetCredentialCancellationException) {
            Result.failure(IllegalStateException("تم إلغاء اختيار حساب Google."))
        } catch (_: NoCredentialException) {
            Result.failure(IllegalStateException("لا توجد حسابات Google متاحة على الجهاز حالياً. أضف حساب Gmail من إعدادات الهاتف."))
        } catch (e: GetCredentialException) {
            Result.failure(IllegalStateException(e.errorMessage?.toString() ?: e.message ?: "تعذر تسجيل الدخول عبر Google."))
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
