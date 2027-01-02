package com.example.data.remote

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.core.GoogleSignInHelper
import com.example.core.SupabaseConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

data class AuthResultData(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val email: String,
    val displayName: String,
    val avatarUrl: String = ""
)

data class PingResult(
    val ok: Boolean,
    val httpCode: Int,
    val latencyMs: Long,
    val message: String,
    val isMissingKey: Boolean = false,
    val isPermissionDenied: Boolean = false,
    val isInvalidKey: Boolean = false
)

data class AuthSettingsStatus(
    val checked: Boolean = false,
    val reachable: Boolean = false,
    val isMissingKey: Boolean = false,
    val isServiceRoleKeyRejected: Boolean = false,
    val emailEnabled: Boolean = false,
    val googleEnabled: Boolean = false,
    val latencyMs: Long = 0L,
    val httpCode: Int = 0,
    val message: String = ""
)

class SupabaseHttpException(
    val httpCode: Int,
    val rawMessage: String,
    val localizedMessageAr: String
) : Exception(localizedMessageAr)

object SupabaseErrorTranslator {
    fun translateHttpError(httpCode: Int, rawMessage: String, errorCode: String = ""): String {
        val combined = "$errorCode $rawMessage".lowercase()
        return when {
            combined.contains("invalid login credentials") ||
                combined.contains("invalid_credentials") ||
                combined.contains("invalid_grant") ->
                "البريد الإلكتروني أو كلمة المرور غير صحيحة. تأكد من البيانات ثم حاول مجدداً."

            combined.contains("email not confirmed") ||
                combined.contains("email_not_confirmed") ->
                "البريد الإلكتروني غير مؤكد بعد. يرجى فتح رسالة التفعيل في بريدك الإلكتروني ثم إعادة تسجيل الدخول."

            combined.contains("otp_expired") ||
                combined.contains("token has expired") ||
                combined.contains("otp expired") ->
                "انتهت صلاحية رمز التحقق. اضغط على إعادة إرسال الرمز."

            combined.contains("invalid otp") ||
                combined.contains("invalid token") ||
                combined.contains("token is invalid") ->
                "رمز التحقق غير صحيح. تأكد من الرمز المرسل إلى بريدك الإلكتروني."

            combined.contains("42501") ||
                combined.contains("permission denied for table") ||
                combined.contains("permission denied for schema") ->
                "الاتصال بخادم Supabase ناجح والمفتاح صالح، لكن تنقص صلاحيات SQL (42501) لقراءة الجداول العامة. شغّل أوامر GRANT في supabase/schema.sql داخل SQL Editor."

            combined.contains("no api key") ||
                combined.contains("invalid api key") ||
                combined.contains("invalid apikey") ->
                "مفتاح SUPABASE_ANON_KEY غير صالح أو غير مقبول من Supabase. تحقق من قيمة Publishable/Anon Key في إعدادات البناء."

            combined.contains("user already registered") ||
                combined.contains("already been registered") ||
                combined.contains("email_exists") ||
                combined.contains("already exists") ->
                "هذا البريد الإلكتروني مسجل مسبقاً. يمكنك تسجيل الدخول أو استعادة كلمة المرور."

            combined.contains("signup_disabled") ||
                combined.contains("signups not allowed") ->
                "إنشاء الحسابات الجديدة معطّل حالياً في إعدادات Supabase Auth."

            combined.contains("email_provider_disabled") ->
                "التسجيل عبر البريد الإلكتروني معطّل حالياً في إعدادات Supabase Auth."

            combined.contains("email_address_not_authorized") ->
                "خادم البريد الافتراضي في Supabase لا يسمح بالإرسال إلى هذا البريد بعد. اربط مزوّد SMTP مخصص أو أضف البريد لقائمة الفريق في Supabase."

            combined.contains("error sending confirmation email") ||
                combined.contains("error sending magic link") ||
                combined.contains("smtp") ->
                "تعذر إرسال رسالة التفعيل من خادم البريد (SMTP) في Supabase. تحقق من إعدادات البريد في لوحة التحكم ثم حاول مجدداً."

            combined.contains("over_email_send_rate_limit") ||
                combined.contains("email_send_rate_limit") ->
                "تم تجاوز الحد المسموح لإرسال رسائل التحقق حالياً. يرجى الانتظار بضع دقائق ثم إعادة المحاولة."

            combined.contains("weak password") ||
                combined.contains("password should be") ->
                "كلمة المرور ضعيفة. يرجى استخدام كلمة مرور مكوّنة من 6 أحرف على الأقل."

            combined.contains("provider is not enabled") ||
                combined.contains("unsupported provider") ->
                "مزوّد Google غير مفعّل بعد في إعدادات Supabase Auth. فعّله من لوحة التحكم (Authentication → Providers → Google) وأضف mymanga://auth-callback في Redirect URLs."

            combined.contains("nonce") ->
                "فشل التحقق من nonce بين Google وSupabase ($rawMessage). سيتم استخدام تسجيل الدخول عبر المتصفح."

            combined.contains("rate limit") ||
                combined.contains("too many requests") ||
                httpCode == 429 ->
                "تم إرسال محاولات كثيرة متتالية. يرجى الانتظار قليلاً ثم المحاولة مرة أخرى."

            combined.contains("jwt expired") ||
                combined.contains("session not found") ||
                combined.contains("invalid refresh token") ->
                "انتهت صلاحية الجلسة. يرجى تسجيل الدخول مرة أخرى."

            combined.contains("invalid email") ||
                combined.contains("email_address_invalid") ||
                combined.contains("unable to validate email") ->
                "صيغة البريد الإلكتروني غير صحيحة."

            combined.contains("row-level security") ->
                "ليس لديك صلاحية تنفيذ هذا الإجراء (RLS)."

            combined.contains("nosuchbucket") ||
                combined.contains("bucket not found") ->
                "حاوية الصور (Storage bucket: avatars) غير موجودة في Supabase. أنشئها عبر كود SQL المرفق."

            rawMessage.isNotBlank() ->
                "خطأ من Supabase (HTTP $httpCode): $rawMessage"

            else ->
                "حدث خطأ من الخادم (HTTP $httpCode)."
        }
    }

    fun translateNetworkError(throwable: Throwable): String = when (throwable) {
        is UnknownHostException -> "تعذر الوصول إلى خادم Supabase. تحقق من اتصال الإنترنت وحاول مجدداً."
        is SocketTimeoutException -> "انتهت مهلة الاتصال بالخادم. يرجى المحاولة مرة أخرى."
        is ConnectException -> "انقطع الاتصال بخادم Supabase. تحقق من الشبكة."
        is SSLException -> "تعذر إنشاء اتصال آمن (HTTPS) مع الخادم."
        is IOException -> "خطأ في الشبكة: ${throwable.message ?: "تعذر الاتصال بالإنترنت"}"
        is SupabaseHttpException -> throwable.localizedMessageAr
        else -> throwable.message?.takeIf { it.isNotBlank() } ?: "حدث خطأ غير متوقع."
    }
}

class SupabaseClient(
    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
    private val baseUrlProvider: () -> String = { SupabaseConfig.url },
    private val apiKeyProvider: () -> String = DEFAULT_API_KEY_PROVIDER
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun baseUrl(): String = baseUrlProvider().trim().trimEnd('/')

    private fun currentApiKey(): String = SupabaseConfig.cleanConfigValue(apiKeyProvider()).let { key ->
        if (key.isBlank() || key.startsWith("MY_") || key.equals("null", ignoreCase = true) || SupabaseConfig.isServiceRoleKey(key)) "" else key
    }

    private val defaultApiKeyProvider: () -> String = DEFAULT_API_KEY_PROVIDER

    companion object {
        private val DEFAULT_API_KEY_PROVIDER: () -> String = { SupabaseConfig.anonKey }
    }

    private fun isServiceRoleProvided(): Boolean =
        SupabaseConfig.isServiceRoleKey(apiKeyProvider()) ||
            (apiKeyProvider === defaultApiKeyProvider && SupabaseConfig.hasServiceRoleKeyConfigured)

    private fun hasValidKey(): Boolean = SupabaseConfig.isValidAnonKey(currentApiKey())

    private fun baseHeaders(requestBuilder: Request.Builder, bearerToken: String? = null): Request.Builder {
        val key = currentApiKey()
        if (key.isNotEmpty()) {
            requestBuilder.header("apikey", key)
        }
        requestBuilder.header("Content-Type", "application/json")
        if (!bearerToken.isNullOrBlank()) {
            requestBuilder.header("Authorization", "Bearer $bearerToken")
        } else if (key.startsWith("eyJ")) {
            requestBuilder.header("Authorization", "Bearer $key")
        }
        return requestBuilder
    }

    private fun extractErrorPair(body: String, fallbackCode: Int): Pair<String, String> {
        return try {
            val json = JSONObject(body)
            val msg = json.optString("msg")
                .ifBlank { json.optString("error_description") }
                .ifBlank { json.optString("message") }
                .ifBlank { json.optString("error") }
                .ifBlank { "HTTP $fallbackCode" }
            val code = json.optString("error_code").ifBlank { json.optString("error") }
            msg to code
        } catch (_: Throwable) {
            body.take(200).ifBlank { "HTTP $fallbackCode" } to ""
        }
    }

    private fun buildHttpFailure(httpCode: Int, body: String): SupabaseHttpException {
        val (raw, errorCode) = extractErrorPair(body, httpCode)
        val arMsg = SupabaseErrorTranslator.translateHttpError(httpCode, raw, errorCode)
        return SupabaseHttpException(httpCode, raw, arMsg)
    }

    private fun extractAuthUser(json: JSONObject, accessToken: String, refreshToken: String, fallbackEmail: String = ""): AuthResultData {
        val user = json.optJSONObject("user") ?: json
        val meta = user.optJSONObject("user_metadata")
        val email = user.optString("email", fallbackEmail)
        val displayName = meta?.optString("full_name")
            ?.ifBlank { meta.optString("name") }
            ?.ifBlank { meta.optString("display_name") }
            .orEmpty()
            .ifBlank { email.substringBefore("@") }
        val avatarUrl = meta?.optString("avatar_url")
            ?.ifBlank { meta.optString("picture") }
            .orEmpty()
        return AuthResultData(
            accessToken = accessToken,
            refreshToken = refreshToken,
            userId = user.getString("id"),
            email = email,
            displayName = displayName,
            avatarUrl = avatarUrl
        )
    }

    suspend fun checkHealth(): PingResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        if (isServiceRoleProvided()) {
            return@withContext PingResult(
                ok = false,
                httpCode = 0,
                latencyMs = 0,
                message = "خطأ أمني: تم رفض مفتاح Service Role / Secret. استخدم مفتاح Publishable/Anon فقط.",
                isMissingKey = false,
                isInvalidKey = true
            )
        }
        if (!hasValidKey()) {
            return@withContext PingResult(
                ok = false,
                httpCode = 0,
                latencyMs = 0,
                message = "مفتاح SUPABASE_ANON_KEY غير مضاف بعد في إعدادات البناء (Secrets).",
                isMissingKey = true
            )
        }
        try {
            val authReq = baseHeaders(Request.Builder().url("${baseUrl()}/auth/v1/settings").get()).build()
            val authCheckError: PingResult? = httpClient.newCall(authReq).execute().use { authResp ->
                val latency = System.currentTimeMillis() - start
                val authBody = authResp.body?.string().orEmpty()
                if (!authResp.isSuccessful) {
                    val failure = buildHttpFailure(authResp.code, authBody)
                    val invalidApiKey = failure.rawMessage.lowercase().contains("api key") ||
                        failure.rawMessage.lowercase().contains("apikey")
                    PingResult(
                        ok = false,
                        httpCode = authResp.code,
                        latencyMs = latency,
                        message = failure.localizedMessageAr,
                        isMissingKey = invalidApiKey,
                        isInvalidKey = invalidApiKey
                    )
                } else null
            }
            if (authCheckError != null) return@withContext authCheckError

            val restUrl = "${baseUrl()}/rest/v1/categories?select=id&limit=1"
            val restReq = baseHeaders(Request.Builder().url(restUrl).get()).build()
            httpClient.newCall(restReq).execute().use { resp ->
                val latency = System.currentTimeMillis() - start
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    PingResult(true, resp.code, latency, "متصل بـ Supabase (${latency}ms)")
                } else {
                    val failure = buildHttpFailure(resp.code, body)
                    val combined = "${failure.rawMessage} $body".lowercase()
                    val isPermDenied = resp.code in listOf(401, 403) &&
                        (combined.contains("42501") || combined.contains("permission denied"))
                    val isInvalidApiKey = !isPermDenied &&
                        (combined.contains("invalid api key") || combined.contains("no api key"))
                    PingResult(
                        ok = false,
                        httpCode = resp.code,
                        latencyMs = latency,
                        message = if (isPermDenied) {
                            "الاتصال بـ Supabase Auth ناجح والمفتاح صالح، لكن تنقص صلاحيات SQL (42501) لقراءة الجداول العامة. شغّل أوامر GRANT في supabase/schema.sql."
                        } else {
                            failure.localizedMessageAr
                        },
                        isMissingKey = isInvalidApiKey,
                        isPermissionDenied = isPermDenied,
                        isInvalidKey = isInvalidApiKey
                    )
                }
            }
        } catch (t: Throwable) {
            PingResult(
                ok = false,
                httpCode = 0,
                latencyMs = System.currentTimeMillis() - start,
                message = SupabaseErrorTranslator.translateNetworkError(t)
            )
        }
    }

    suspend fun checkAuthSettings(): AuthSettingsStatus = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        if (isServiceRoleProvided()) {
            return@withContext AuthSettingsStatus(
                checked = true,
                reachable = false,
                isMissingKey = false,
                isServiceRoleKeyRejected = true,
                message = "خطأ أمني: تم رفض مفتاح Service Role / Secret. أضف Publishable/Anon Key فقط."
            )
        }
        if (!hasValidKey()) {
            return@withContext AuthSettingsStatus(
                checked = true,
                reachable = false,
                isMissingKey = true,
                message = "مفتاح SUPABASE_ANON_KEY غير مضاف بعد في إعدادات البناء (Secrets)."
            )
        }
        try {
            val url = "${baseUrl()}/auth/v1/settings"
            val req = baseHeaders(Request.Builder().url(url).get()).build()
            httpClient.newCall(req).execute().use { resp ->
                val latency = System.currentTimeMillis() - start
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val failure = buildHttpFailure(resp.code, body)
                    return@withContext AuthSettingsStatus(
                        checked = true,
                        reachable = false,
                        isMissingKey = failure.rawMessage.lowercase().contains("api key"),
                        latencyMs = latency,
                        httpCode = resp.code,
                        message = failure.localizedMessageAr
                    )
                }
                val json = JSONObject(body.ifBlank { "{}" })
                val external = json.optJSONObject("external")
                val emailEnabled = external?.optBoolean("email", true) ?: true
                val googleEnabled = external?.optBoolean("google", false) ?: false
                val statusMsg = if (googleEnabled) {
                    "إعدادات Supabase Auth جاهزة (البريد وGoogle مفعّلان)."
                } else {
                    "مزوّد Google غير مفعّل في Supabase Auth — فعّله من لوحة التحكم (Authentication → Providers → Google)."
                }
                AuthSettingsStatus(
                    checked = true,
                    reachable = true,
                    isMissingKey = false,
                    emailEnabled = emailEnabled,
                    googleEnabled = googleEnabled,
                    latencyMs = latency,
                    httpCode = resp.code,
                    message = statusMsg
                )
            }
        } catch (t: Throwable) {
            AuthSettingsStatus(
                checked = true,
                reachable = false,
                latencyMs = System.currentTimeMillis() - start,
                message = SupabaseErrorTranslator.translateNetworkError(t)
            )
        }
    }

    suspend fun signIn(email: String, password: String): Result<AuthResultData> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject()
                .put("email", email.trim())
                .put("password", password)
            val url = "${baseUrl()}/auth/v1/token?grant_type=password"
            val req = baseHeaders(
                Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMedia))
            ).build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(buildHttpFailure(resp.code, body))
                }
                val json = JSONObject(body)
                Result.success(
                    extractAuthUser(
                        json = json,
                        accessToken = json.getString("access_token"),
                        refreshToken = json.optString("refresh_token"),
                        fallbackEmail = email.trim()
                    )
                )
            }
        } catch (t: Throwable) {
            Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
        }
    }

    suspend fun signInWithGoogleIdToken(idToken: String, rawNonce: String? = null): Result<AuthResultData> =
        withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject()
                    .put("provider", "google")
                    .put("id_token", idToken)
                if (!rawNonce.isNullOrBlank()) {
                    payload.put("nonce", rawNonce)
                }
                val url = "${baseUrl()}/auth/v1/token?grant_type=id_token"
                Log.i(GoogleSignInHelper.LOG_TAG, "Sending Google ID token to Supabase signInWithIdToken (hasNonce=${!rawNonce.isNullOrBlank()})")
                val req = baseHeaders(
                    Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMedia))
                ).build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val failure = buildHttpFailure(resp.code, body)
                        Log.e(GoogleSignInHelper.LOG_TAG, "Supabase signInWithIdToken FAILED | HTTP ${resp.code} | ${failure.rawMessage}")
                        return@withContext Result.failure(failure)
                    }
                    Log.i(GoogleSignInHelper.LOG_TAG, "Supabase signInWithIdToken SUCCESS | HTTP ${resp.code}")
                    val json = JSONObject(body)
                    Result.success(
                        extractAuthUser(
                            json = json,
                            accessToken = json.getString("access_token"),
                            refreshToken = json.optString("refresh_token")
                        )
                    )
                }
            } catch (t: Throwable) {
                Log.e(GoogleSignInHelper.LOG_TAG, "Supabase signInWithIdToken EXCEPTION | ${t::class.java.name}: ${t.message}", t)
                Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
            }
        }

    suspend fun exchangePkceCode(authCode: String, codeVerifier: String): Result<AuthResultData> =
        withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject()
                    .put("auth_code", authCode)
                    .put("code_verifier", codeVerifier)
                val url = "${baseUrl()}/auth/v1/token?grant_type=pkce"
                Log.i(GoogleSignInHelper.LOG_TAG, "Exchanging PKCE auth code with Supabase (verifierLen=${codeVerifier.length})")
                val req = baseHeaders(
                    Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMedia))
                ).build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val failure = buildHttpFailure(resp.code, body)
                        Log.e(GoogleSignInHelper.LOG_TAG, "Supabase PKCE exchange FAILED | HTTP ${resp.code} | ${failure.rawMessage}")
                        return@withContext Result.failure(failure)
                    }
                    Log.i(GoogleSignInHelper.LOG_TAG, "Supabase PKCE exchange SUCCESS | HTTP ${resp.code}")
                    val json = JSONObject(body)
                    Result.success(
                        extractAuthUser(
                            json = json,
                            accessToken = json.getString("access_token"),
                            refreshToken = json.optString("refresh_token")
                        )
                    )
                }
            } catch (t: Throwable) {
                Log.e(GoogleSignInHelper.LOG_TAG, "Supabase PKCE exchange EXCEPTION | ${t::class.java.name}: ${t.message}", t)
                Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
            }
        }

    suspend fun refreshSession(refreshToken: String): Result<AuthResultData> = withContext(Dispatchers.IO) {
        if (refreshToken.isBlank()) {
            return@withContext Result.failure(SupabaseHttpException(401, "Missing refresh token", "انتهت صلاحية الجلسة. يرجى تسجيل الدخول مرة أخرى."))
        }
        try {
            val payload = JSONObject().put("refresh_token", refreshToken)
            val url = "${baseUrl()}/auth/v1/token?grant_type=refresh_token"
            val req = baseHeaders(
                Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMedia))
            ).build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(buildHttpFailure(resp.code, body))
                }
                val json = JSONObject(body)
                Result.success(
                    extractAuthUser(
                        json = json,
                        accessToken = json.getString("access_token"),
                        refreshToken = json.optString("refresh_token").ifBlank { refreshToken }
                    )
                )
            }
        } catch (t: Throwable) {
            Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
        }
    }

    suspend fun getUserFromAccessToken(accessToken: String, refreshToken: String = ""): Result<AuthResultData> =
        withContext(Dispatchers.IO) {
            try {
                val req = baseHeaders(
                    Request.Builder().url("${baseUrl()}/auth/v1/user").get(),
                    bearerToken = accessToken
                ).build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(buildHttpFailure(resp.code, body))
                    }
                    val user = JSONObject(body)
                    Result.success(extractAuthUser(user, accessToken, refreshToken))
                }
            } catch (t: Throwable) {
                Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
            }
        }

    suspend fun ensureProfileRow(
        accessToken: String,
        userId: String,
        email: String = "",
        displayName: String = "",
        avatarUrl: String = ""
    ): Result<Unit> = withContext(Dispatchers.IO) {
        suspend fun sendInsert(includeEmail: Boolean): Result<Unit> {
            val payload = JSONObject()
                .put("id", userId)
                .put("display_name", displayName.trim().ifBlank { email.substringBefore("@") })
            if (includeEmail && email.isNotBlank()) {
                payload.put("email", email.trim())
            }
            if (avatarUrl.isNotBlank()) {
                payload.put("avatar_url", avatarUrl.trim())
            }
            val url = "${baseUrl()}/rest/v1/profiles".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("on_conflict", "id")
                ?.build() ?: return Result.failure(IllegalArgumentException("Invalid profiles URL"))
            val req = baseHeaders(
                Request.Builder()
                    .url(url)
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .header("Prefer", "resolution=ignore-duplicates"),
                bearerToken = accessToken
            ).build()
            return httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    Result.failure(buildHttpFailure(resp.code, body))
                } else {
                    Result.success(Unit)
                }
            }
        }

        try {
            val firstAttempt = sendInsert(includeEmail = email.isNotBlank())
            val err = firstAttempt.exceptionOrNull()
            if (err is SupabaseHttpException &&
                err.httpCode == 400 &&
                err.rawMessage.lowercase().contains("email")
            ) {
                sendInsert(includeEmail = false)
            } else {
                firstAttempt
            }
        } catch (t: Throwable) {
            Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
        }
    }

    private fun authKeyGuardFailure(): Result<Nothing>? {
        if (isServiceRoleProvided()) {
            return Result.failure(
                SupabaseHttpException(
                    0,
                    "service_role_rejected",
                    "خطأ أمني: تم رفض مفتاح Service Role / Secret. استخدم مفتاح Publishable/Anon فقط."
                )
            )
        }
        if (!hasValidKey()) {
            return Result.failure(
                SupabaseHttpException(
                    0,
                    "missing_anon_key",
                    "مفتاح SUPABASE_ANON_KEY غير مضاف بعد في إعدادات البناء (Secrets)."
                )
            )
        }
        return null
    }

    suspend fun signUp(
        email: String,
        password: String,
        displayName: String,
        redirectTo: String = SupabaseConfig.OAUTH_REDIRECT_URI
    ): Result<AuthResultData?> =
        withContext(Dispatchers.IO) {
            authKeyGuardFailure()?.let { return@withContext it }
            try {
                val payload = JSONObject()
                    .put("email", email.trim())
                    .put("password", password)
                    .put("data", JSONObject().put("display_name", displayName.trim()))
                val url = "${baseUrl()}/auth/v1/signup".toHttpUrlOrNull()
                    ?.newBuilder()
                    ?.apply {
                        if (redirectTo.isNotBlank()) {
                            addQueryParameter("redirect_to", redirectTo)
                        }
                    }
                    ?.build()
                    ?: return@withContext Result.failure(IllegalArgumentException("Invalid signup URL"))
                val req = baseHeaders(
                    Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMedia))
                ).build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(buildHttpFailure(resp.code, body))
                    }
                    val json = JSONObject(body.ifBlank { "{}" })
                    val accessToken = json.optString("access_token")
                    val userObj = json.optJSONObject("user") ?: json
                    val identitiesCount = userObj.optJSONArray("identities")?.length()
                    if (AuthCallbackParser.isObfuscatedExistingUser(accessToken.isNotBlank(), identitiesCount)) {
                        return@withContext Result.failure(
                            SupabaseHttpException(
                                httpCode = 409,
                                rawMessage = "user_already_exists",
                                localizedMessageAr = "هذا البريد الإلكتروني مسجل مسبقاً. يمكنك تسجيل الدخول أو استخدام استعادة كلمة المرور."
                            )
                        )
                    }
                    if (accessToken.isBlank()) {
                        return@withContext Result.success(null)
                    }
                    val parsed = extractAuthUser(
                        json = json,
                        accessToken = accessToken,
                        refreshToken = json.optString("refresh_token"),
                        fallbackEmail = email.trim()
                    )
                    Result.success(
                        parsed.copy(
                            displayName = displayName.trim().ifBlank { parsed.displayName }
                        )
                    )
                }
            } catch (t: Throwable) {
                Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
            }
        }

    /**
     * Verifies a signup OTP code sent to the user's email (POST /auth/v1/verify).
     */
    suspend fun verifySignupOtp(email: String, token: String, fallbackDisplayName: String = ""): Result<AuthResultData> =
        withContext(Dispatchers.IO) {
            authKeyGuardFailure()?.let { return@withContext it }
            val normalizedToken = AuthCallbackParser.normalizeOtpToken(token)
            if (normalizedToken.isBlank()) {
                return@withContext Result.failure(
                    SupabaseHttpException(400, "empty_otp", "يرجى إدخال رمز التحقق المرسل إلى بريدك الإلكتروني.")
                )
            }
            try {
                val payload = JSONObject()
                    .put("email", email.trim())
                    .put("token", normalizedToken)
                    .put("type", "signup")
                val url = "${baseUrl()}/auth/v1/verify"
                val req = baseHeaders(
                    Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMedia))
                ).build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(buildHttpFailure(resp.code, body))
                    }
                    val json = JSONObject(body.ifBlank { "{}" })
                    val accessToken = json.optString("access_token")
                    if (accessToken.isBlank()) {
                        return@withContext Result.failure(
                            SupabaseHttpException(
                                httpCode = resp.code,
                                rawMessage = "missing_access_token",
                                localizedMessageAr = "تم قبول الطلب لكن لم يُرجع Supabase جلسة دخول صالحة. جرّب تسجيل الدخول مباشرة بالبريد وكلمة المرور."
                            )
                        )
                    }
                    val parsed = extractAuthUser(
                        json = json,
                        accessToken = accessToken,
                        refreshToken = json.optString("refresh_token"),
                        fallbackEmail = email.trim()
                    )
                    Result.success(
                        parsed.copy(
                            displayName = fallbackDisplayName.trim().ifBlank { parsed.displayName }
                        )
                    )
                }
            } catch (t: Throwable) {
                Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
            }
        }

    /**
     * Verifies a Supabase confirmation token_hash from a deep-link or email confirmation URL
     * (POST /auth/v1/verify with token_hash + allowlisted type).
     */
    suspend fun verifyTokenHash(
        tokenHash: String,
        type: String = "signup",
        fallbackDisplayName: String = ""
    ): Result<AuthResultData> = withContext(Dispatchers.IO) {
        authKeyGuardFailure()?.let { return@withContext it }
        val cleanHash = tokenHash.trim()
        val safeType = type.trim().lowercase().ifBlank { "signup" }
        if (cleanHash.isBlank()) {
            return@withContext Result.failure(
                SupabaseHttpException(400, "empty_token_hash", "لم يُعثر على رمز تأكيد صالح داخل الرابط.")
            )
        }
        if (safeType !in AuthCallbackParser.ALLOWED_VERIFY_TYPES) {
            return@withContext Result.failure(
                SupabaseHttpException(400, "invalid_verify_type", "نوع رابط التأكيد غير مدعوم.")
            )
        }
        try {
            val payload = JSONObject()
                .put("token_hash", cleanHash)
                .put("type", safeType)
            val url = "${baseUrl()}/auth/v1/verify"
            val req = baseHeaders(
                Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMedia))
            ).build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(buildHttpFailure(resp.code, body))
                }
                val json = JSONObject(body.ifBlank { "{}" })
                val accessToken = json.optString("access_token")
                if (accessToken.isBlank()) {
                    return@withContext Result.failure(
                        SupabaseHttpException(
                            httpCode = resp.code,
                            rawMessage = "missing_access_token",
                            localizedMessageAr = "تم تأكيد البريد الإلكتروني لكن لم تُرجع جلسة دخول. يمكنك تسجيل الدخول الآن بالبريد وكلمة المرور."
                        )
                    )
                }
                val parsed = extractAuthUser(
                    json = json,
                    accessToken = accessToken,
                    refreshToken = json.optString("refresh_token")
                )
                Result.success(
                    parsed.copy(
                        displayName = fallbackDisplayName.trim().ifBlank { parsed.displayName }
                    )
                )
            }
        } catch (t: Throwable) {
            Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
        }
    }

    /**
     * Resends the signup confirmation OTP / confirmation link (POST /auth/v1/resend).
     */
    suspend fun resendSignupOtp(
        email: String,
        redirectTo: String = SupabaseConfig.OAUTH_REDIRECT_URI
    ): Result<Unit> = withContext(Dispatchers.IO) {
        authKeyGuardFailure()?.let { return@withContext it }
        try {
            val payload = JSONObject()
                .put("email", email.trim())
                .put("type", "signup")
            val url = "${baseUrl()}/auth/v1/resend".toHttpUrlOrNull()
                ?.newBuilder()
                ?.apply {
                    if (redirectTo.isNotBlank()) {
                        addQueryParameter("redirect_to", redirectTo)
                    }
                }
                ?.build()
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid resend URL"))
            val req = baseHeaders(
                Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMedia))
            ).build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(buildHttpFailure(resp.code, body))
                }
                Result.success(Unit)
            }
        } catch (t: Throwable) {
            Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
        }
    }

    suspend fun resetPassword(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().put("email", email.trim())
            val req = baseHeaders(
                Request.Builder()
                    .url("${baseUrl()}/auth/v1/recover")
                    .post(payload.toString().toRequestBody(jsonMedia))
            ).build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(buildHttpFailure(resp.code, body))
                }
                Result.success(Unit)
            }
        } catch (t: Throwable) {
            Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
        }
    }

    suspend fun signOut(accessToken: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (accessToken.isBlank()) return@withContext Result.success(Unit)
        try {
            val req = baseHeaders(
                Request.Builder()
                    .url("${baseUrl()}/auth/v1/logout")
                    .post("{}".toRequestBody(jsonMedia)),
                bearerToken = accessToken
            ).build()
            httpClient.newCall(req).execute().use { Result.success(Unit) }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun verifyServerAdminRole(accessToken: String, userId: String): Boolean =
        withContext(Dispatchers.IO) {
            if (accessToken.isBlank() || userId.isBlank()) return@withContext false
            try {
                val url = "${baseUrl()}/rest/v1/admin_roles".toHttpUrlOrNull()
                    ?.newBuilder()
                    ?.addQueryParameter("user_id", "eq.$userId")
                    ?.addQueryParameter("select", "role")
                    ?.addQueryParameter("limit", "1")
                    ?.build() ?: return@withContext false
                val req = baseHeaders(Request.Builder().url(url).get(), bearerToken = accessToken).build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext false
                    val arr = JSONArray(resp.body?.string().orEmpty().ifBlank { "[]" })
                    arr.length() > 0
                }
            } catch (_: Throwable) {
                false
            }
        }

    suspend fun getTable(
        table: String,
        queryParams: Map<String, String> = emptyMap(),
        bearerToken: String? = null
    ): Result<JSONArray> = withContext(Dispatchers.IO) {
        if (!hasValidKey()) {
            return@withContext Result.failure(IllegalStateException("SUPABASE_ANON_KEY غير مضاف بعد"))
        }
        try {
            val builder = "${baseUrl()}/rest/v1/$table".toHttpUrlOrNull()?.newBuilder()
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid table URL"))
            queryParams.forEach { (k, v) -> builder.addQueryParameter(k, v) }
            val req = baseHeaders(Request.Builder().url(builder.build()).get(), bearerToken).build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext Result.failure(buildHttpFailure(resp.code, body))
                Result.success(JSONArray(body.ifBlank { "[]" }))
            }
        } catch (t: Throwable) {
            Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
        }
    }

    suspend fun upsertRow(
        table: String,
        payload: JSONObject,
        bearerToken: String?,
        onConflict: String? = null
    ): Result<JSONArray> = withContext(Dispatchers.IO) {
        if (!hasValidKey()) {
            return@withContext Result.failure(IllegalStateException("SUPABASE_ANON_KEY غير مضاف بعد"))
        }
        try {
            val builder = "${baseUrl()}/rest/v1/$table".toHttpUrlOrNull()?.newBuilder()
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid table URL"))
            if (!onConflict.isNullOrBlank()) {
                builder.addQueryParameter("on_conflict", onConflict)
            }
            val req = baseHeaders(
                Request.Builder()
                    .url(builder.build())
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .header("Prefer", "resolution=merge-duplicates,return=representation"),
                bearerToken
            ).build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext Result.failure(buildHttpFailure(resp.code, body))
                Result.success(JSONArray(body.ifBlank { "[]" }))
            }
        } catch (t: Throwable) {
            Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
        }
    }

    suspend fun upsertRows(
        table: String,
        payloads: JSONArray,
        bearerToken: String?,
        onConflict: String? = null
    ): Result<JSONArray> = withContext(Dispatchers.IO) {
        if (!hasValidKey()) {
            return@withContext Result.failure(IllegalStateException("SUPABASE_ANON_KEY غير مضاف بعد"))
        }
        if (payloads.length() == 0) {
            return@withContext Result.success(JSONArray())
        }
        try {
            val builder = "${baseUrl()}/rest/v1/$table".toHttpUrlOrNull()?.newBuilder()
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid table URL"))
            if (!onConflict.isNullOrBlank()) {
                builder.addQueryParameter("on_conflict", onConflict)
            }
            val req = baseHeaders(
                Request.Builder()
                    .url(builder.build())
                    .post(payloads.toString().toRequestBody(jsonMedia))
                    .header("Prefer", "resolution=merge-duplicates,return=minimal"),
                bearerToken
            ).build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext Result.failure(buildHttpFailure(resp.code, body))
                Result.success(
                    runCatching { JSONArray(body.ifBlank { "[]" }) }.getOrDefault(JSONArray())
                )
            }
        } catch (t: Throwable) {
            Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
        }
    }

    suspend fun deleteRow(
        table: String,
        filters: Map<String, String>,
        bearerToken: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!hasValidKey()) {
            return@withContext Result.failure(IllegalStateException("SUPABASE_ANON_KEY غير مضاف بعد"))
        }
        try {
            val builder = "${baseUrl()}/rest/v1/$table".toHttpUrlOrNull()?.newBuilder()
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid table URL"))
            filters.forEach { (k, v) -> builder.addQueryParameter(k, v) }
            val req = baseHeaders(Request.Builder().url(builder.build()).delete(), bearerToken).build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext Result.failure(buildHttpFailure(resp.code, body))
                Result.success(Unit)
            }
        } catch (t: Throwable) {
            Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
        }
    }

    suspend fun uploadImage(
        context: Context,
        bucket: String,
        objectPath: String,
        uri: Uri,
        bearerToken: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!hasValidKey()) {
            return@withContext Result.failure(IllegalStateException("SUPABASE_ANON_KEY غير مضاف بعد"))
        }
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return@withContext Result.failure(IllegalStateException("تعذر قراءة الصورة المختارة."))
        if (bytes.size > 10 * 1024 * 1024) {
            return@withContext Result.failure(IllegalArgumentException("حجم الصورة يتجاوز الحد الأقصى (10MB)."))
        }
        val rawMime = context.contentResolver.getType(uri)?.lowercase()?.trim().orEmpty()
        val mimeType = when {
            rawMime == "image/jpg" || rawMime == "image/jpeg" -> "image/jpeg"
            rawMime == "image/png" -> "image/png"
            rawMime == "image/webp" -> "image/webp"
            bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "image/jpeg"
            bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "image/png"
            bytes.size >= 12 &&
                String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> "image/webp"
            else -> ""
        }
        if (mimeType.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("يُسمح فقط بصور JPEG وPNG وWebP."))
        }
        try {
            val ext = when (mimeType) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                else -> "jpg"
            }
            val normalizedPath = objectPath.replace("..", "").trimStart('/').let { p ->
                val base = p.substringBeforeLast('.', missingDelimiterValue = p)
                "$base.$ext"
            }
            val url = "${baseUrl()}/storage/v1/object/$bucket/$normalizedPath"
            val req = Request.Builder()
                .url(url)
                .header("apikey", currentApiKey())
                .header("Authorization", "Bearer $bearerToken")
                .header("x-upsert", "true")
                .post(bytes.toRequestBody(mimeType.toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext Result.failure(buildHttpFailure(resp.code, body))
                Result.success("${baseUrl()}/storage/v1/object/public/$bucket/$normalizedPath")
            }
        } catch (t: Throwable) {
            Result.failure(Exception(SupabaseErrorTranslator.translateNetworkError(t), t))
        }
    }
}
