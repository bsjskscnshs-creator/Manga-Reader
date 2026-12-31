package com.example.core

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.util.Base64
import android.util.Log
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

sealed interface GoogleCredentialResult {
    data class Success(val idToken: String, val rawNonce: String) : GoogleCredentialResult
    data class Cancelled(val detail: String) : GoogleCredentialResult
    data class TechnicalFailure(
        val exceptionType: String,
        val errorType: String,
        val rawMessage: String,
        val arabicMessage: String,
        val shouldFallbackToOAuth: Boolean = true
    ) : GoogleCredentialResult
}

/**
 * Handles native Android Credential Manager Google Sign-In (GetGoogleIdOption) with accurate
 * technical error diagnostics logged to Logcat (never disguising developer/SHA-1 errors as user cancel),
 * plus Chrome Custom Tabs OAuth (PKCE S256) fallback for Supabase.
 */
object GoogleSignInHelper {
    const val LOG_TAG = "MY_MANGA_GOOGLE_AUTH"

    suspend fun requestGoogleIdToken(activity: Activity): GoogleCredentialResult {
        val webClientId = GoogleAuthConfig.webClientId
        if (!GoogleAuthConfig.isValidWebClientId(webClientId)) {
            Log.e(LOG_TAG, "Invalid GOOGLE_WEB_CLIENT_ID format: '$webClientId'")
            return GoogleCredentialResult.TechnicalFailure(
                exceptionType = "IllegalStateException",
                errorType = "INVALID_WEB_CLIENT_ID",
                rawMessage = "GOOGLE_WEB_CLIENT_ID is empty or does not end with .apps.googleusercontent.com",
                arabicMessage = "معرّف Google Web Client ID غير صالح. سيتم التحويل إلى تسجيل الدخول عبر المتصفح.",
                shouldFallbackToOAuth = true
            )
        }

        val rawNonce = UUID.randomUUID().toString()
        val hashedNonce = sha256Hex(rawNonce)

        Log.i(
            LOG_TAG,
            "Starting Credential Manager GetGoogleIdOption | package=${activity.packageName} | webClientIdPrefix=${webClientId.take(18)}... | nonceHashLen=${hashedNonce.length}"
        )

        return try {
            val googleIdOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setAutoSelectEnabled(false)
                .setServerClientId(webClientId)
                .setNonce(hashedNonce)
                .build()

            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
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
                Log.i(LOG_TAG, "Google ID token received successfully | id=${googleCred.id} | tokenLen=${googleCred.idToken.length}")
                GoogleCredentialResult.Success(googleCred.idToken, rawNonce)
            } else {
                val typeName = credential.type
                Log.e(LOG_TAG, "Unexpected credential type returned by Credential Manager: $typeName")
                GoogleCredentialResult.TechnicalFailure(
                    exceptionType = "UnexpectedCredentialType",
                    errorType = typeName,
                    rawMessage = "Expected TYPE_GOOGLE_ID_TOKEN_CREDENTIAL, got $typeName",
                    arabicMessage = "لم يُرجع نظام Android رمز Google ID صالح ($typeName). سيتم التحويل إلى المتصفح.",
                    shouldFallbackToOAuth = true
                )
            }
        } catch (e: GoogleIdTokenParsingException) {
            Log.e(LOG_TAG, "GoogleIdTokenParsingException: ${e.message}", e)
            GoogleCredentialResult.TechnicalFailure(
                exceptionType = e::class.java.simpleName,
                errorType = "TOKEN_PARSE_ERROR",
                rawMessage = e.message.orEmpty(),
                arabicMessage = "تعذر قراءة رمز Google ID (${e::class.java.simpleName}). سيتم التحويل إلى المتصفح.",
                shouldFallbackToOAuth = true
            )
        } catch (e: GetCredentialCancellationException) {
            val detail = e.errorMessage?.toString().orEmpty().ifBlank { e.message.orEmpty() }
            Log.w(
                LOG_TAG,
                "GetCredentialCancellationException | type=${e.type} | errorMessage=$detail | class=${e::class.java.name}",
                e
            )
            classifyCancellationException(
                exceptionType = e::class.java.simpleName,
                errorType = e.type,
                rawDetail = detail
            )
        } catch (e: NoCredentialException) {
            val detail = e.errorMessage?.toString().orEmpty().ifBlank { e.message.orEmpty() }
            Log.e(LOG_TAG, "NoCredentialException | type=${e.type} | errorMessage=$detail", e)
            GoogleCredentialResult.TechnicalFailure(
                exceptionType = e::class.java.simpleName,
                errorType = e.type,
                rawMessage = detail,
                arabicMessage = "تعذر العثور على بيانات Google صالحة للتطبيق (${detail.ifBlank { e.type }}). جارٍ التحويل إلى المتصفح...",
                shouldFallbackToOAuth = true
            )
        } catch (e: GetCredentialUnsupportedException) {
            val detail = e.errorMessage?.toString().orEmpty().ifBlank { e.message.orEmpty() }
            Log.e(LOG_TAG, "GetCredentialUnsupportedException | type=${e.type} | errorMessage=$detail", e)
            GoogleCredentialResult.TechnicalFailure(
                exceptionType = e::class.java.simpleName,
                errorType = e.type,
                rawMessage = detail,
                arabicMessage = "هذا الجهاز لا يدعم Credential Manager حالياً. جارٍ التحويل إلى المتصفح...",
                shouldFallbackToOAuth = true
            )
        } catch (e: GetCredentialProviderConfigurationException) {
            val detail = e.errorMessage?.toString().orEmpty().ifBlank { e.message.orEmpty() }
            Log.e(LOG_TAG, "GetCredentialProviderConfigurationException | type=${e.type} | errorMessage=$detail", e)
            GoogleCredentialResult.TechnicalFailure(
                exceptionType = e::class.java.simpleName,
                errorType = e.type,
                rawMessage = detail,
                arabicMessage = "إعدادات موفّر Google Play Services غير مكتملة ($detail). جارٍ التحويل إلى المتصفح...",
                shouldFallbackToOAuth = true
            )
        } catch (e: GetCredentialInterruptedException) {
            val detail = e.errorMessage?.toString().orEmpty().ifBlank { e.message.orEmpty() }
            Log.e(LOG_TAG, "GetCredentialInterruptedException | type=${e.type} | errorMessage=$detail", e)
            GoogleCredentialResult.TechnicalFailure(
                exceptionType = e::class.java.simpleName,
                errorType = e.type,
                rawMessage = detail,
                arabicMessage = "تمت مقاطعة المصادقة ($detail). جارٍ التحويل إلى المتصفح...",
                shouldFallbackToOAuth = true
            )
        } catch (e: GetCredentialUnknownException) {
            val detail = e.errorMessage?.toString().orEmpty().ifBlank { e.message.orEmpty() }
            Log.e(LOG_TAG, "GetCredentialUnknownException | type=${e.type} | errorMessage=$detail", e)
            GoogleCredentialResult.TechnicalFailure(
                exceptionType = e::class.java.simpleName,
                errorType = e.type,
                rawMessage = detail,
                arabicMessage = "خطأ تقني من Google Play Services (${detail.ifBlank { e.type }}). جارٍ التحويل إلى المتصفح...",
                shouldFallbackToOAuth = true
            )
        } catch (e: GetCredentialException) {
            val detail = e.errorMessage?.toString().orEmpty().ifBlank { e.message.orEmpty() }
            Log.e(LOG_TAG, "GetCredentialException | class=${e::class.java.name} | type=${e.type} | errorMessage=$detail", e)
            GoogleCredentialResult.TechnicalFailure(
                exceptionType = e::class.java.simpleName,
                errorType = e.type,
                rawMessage = detail,
                arabicMessage = "فشل Google Credential Manager (${e::class.java.simpleName}: ${detail.ifBlank { e.type }}). جارٍ التحويل إلى المتصفح...",
                shouldFallbackToOAuth = true
            )
        } catch (t: Throwable) {
            Log.e(LOG_TAG, "Unexpected Throwable during Google Sign-In: ${t::class.java.name}: ${t.message}", t)
            GoogleCredentialResult.TechnicalFailure(
                exceptionType = t::class.java.simpleName,
                errorType = "UNEXPECTED",
                rawMessage = t.message.orEmpty(),
                arabicMessage = "خطأ غير متوقع أثناء الدخول عبر Google (${t::class.java.simpleName}: ${t.message.orEmpty()}). جارٍ التحويل إلى المتصفح...",
                shouldFallbackToOAuth = true
            )
        }
    }

    /**
     * Google Play Services sometimes wraps SHA-1 / Developer Console / OAuth config failures
     * inside GetCredentialCancellationException (e.g. "[28444] Developer console is not set up correctly.").
     * This classifier ONLY treats plain user dismissals as Cancelled, surfacing all technical failures properly.
     */
    fun classifyCancellationException(
        exceptionType: String,
        errorType: String,
        rawDetail: String
    ): GoogleCredentialResult {
        val lower = rawDetail.lowercase()
        val technicalKeywords = listOf(
            "developer",
            "28444",
            "not set up",
            "sha",
            "fingerprint",
            "package",
            "client",
            "config",
            "reauth",
            "misconfig",
            "nonce",
            "unauthorized",
            "network",
            "timeout",
            "internal error",
            "status code",
            "play services",
            "10:"
        )
        val isTechnical = technicalKeywords.any { lower.contains(it) } ||
            (rawDetail.isNotBlank() &&
                !lower.contains("cancel") &&
                !lower.contains("dismiss") &&
                !lower.contains("back"))

        return if (isTechnical) {
            GoogleCredentialResult.TechnicalFailure(
                exceptionType = exceptionType,
                errorType = errorType,
                rawMessage = rawDetail,
                arabicMessage = "فشل التحقق من إعدادات Google Sign-In ($rawDetail). تحقق من SHA-1 واسم الحزمة في Google Cloud Console. جارٍ التحويل إلى المتصفح...",
                shouldFallbackToOAuth = true
            )
        } else {
            GoogleCredentialResult.Cancelled(detail = rawDetail.ifBlank { "user_dismissed" })
        }
    }

    /**
     * Opens Supabase Google OAuth inside Chrome Custom Tabs (falls back to default browser Intent if unavailable).
     */
    fun launchCustomTabOAuth(activity: Activity, oauthUrl: String): Result<Unit> {
        val uri = Uri.parse(oauthUrl)
        Log.i(LOG_TAG, "Launching Chrome Custom Tabs OAuth | redirect=${SupabaseConfig.OAUTH_REDIRECT_URI}")
        return try {
            val colorParams = CustomTabColorSchemeParams.Builder()
                .setToolbarColor(Color.parseColor("#07070D"))
                .setSecondaryToolbarColor(Color.parseColor("#11111B"))
                .setNavigationBarColor(Color.parseColor("#07070D"))
                .build()
            val customTabsIntent = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .setDefaultColorSchemeParams(colorParams)
                .build()
            customTabsIntent.launchUrl(activity, uri)
            Result.success(Unit)
        } catch (t: Throwable) {
            Log.w(LOG_TAG, "CustomTabsIntent unavailable (${t.message}), falling back to ACTION_VIEW")
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, uri))
                Result.success(Unit)
            } catch (e: Throwable) {
                Log.e(LOG_TAG, "Failed to launch OAuth browser: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    fun generatePkceVerifier(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun generatePkceChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
