package com.example.data.remote

import android.content.Context
import android.net.Uri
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
import java.util.concurrent.TimeUnit

data class AuthResultData(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val email: String,
    val displayName: String
)

data class PingResult(
    val ok: Boolean,
    val httpCode: Int,
    val latencyMs: Long,
    val message: String
)

class SupabaseClient {
    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun baseHeaders(requestBuilder: Request.Builder, bearerToken: String? = null): Request.Builder {
        val key = SupabaseConfig.anonKey
        if (key.isNotBlank() && !key.startsWith("MY_") && key != "null") {
            requestBuilder.header("apikey", key)
        }
        requestBuilder.header("Content-Type", "application/json")
        if (!bearerToken.isNullOrBlank()) {
            requestBuilder.header("Authorization", "Bearer $bearerToken")
        } else if (key.startsWith("eyJ")) {
            // Only send anon key as Bearer token when it is a legacy JWT; sb_publishable_ keys use apikey only.
            requestBuilder.header("Authorization", "Bearer $key")
        }
        return requestBuilder
    }

    private fun parseError(body: String, fallbackCode: Int): String {
        return try {
            val json = JSONObject(body)
            json.optString("msg")
                .ifBlank { json.optString("error_description") }
                .ifBlank { json.optString("message") }
                .ifBlank { json.optString("error") }
                .ifBlank { "HTTP $fallbackCode" }
        } catch (_: Throwable) {
            body.take(180).ifBlank { "HTTP $fallbackCode" }
        }
    }

    suspend fun checkHealth(): PingResult = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured) {
            return@withContext PingResult(
                ok = false,
                httpCode = 0,
                latencyMs = 0,
                message = "SUPABASE_ANON_KEY is not configured in Secrets"
            )
        }
        val start = System.currentTimeMillis()
        try {
            val url = "${SupabaseConfig.url}/rest/v1/categories?select=id&limit=1"
            val req = baseHeaders(Request.Builder().url(url).get()).build()
            httpClient.newCall(req).execute().use { resp ->
                val latency = System.currentTimeMillis() - start
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    PingResult(true, resp.code, latency, "Connected (${latency}ms)")
                } else {
                    PingResult(false, resp.code, latency, parseError(body, resp.code))
                }
            }
        } catch (t: Throwable) {
            PingResult(false, 0, System.currentTimeMillis() - start, t.message ?: "Network error")
        }
    }

    suspend fun signIn(email: String, password: String): Result<AuthResultData> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject()
                .put("email", email.trim())
                .put("password", password)
            val url = "${SupabaseConfig.url}/auth/v1/token?grant_type=password"
            val req = baseHeaders(
                Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMedia))
            ).build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(Exception("HTTP ${resp.code}: ${parseError(body, resp.code)}"))
                }
                val json = JSONObject(body)
                val user = json.getJSONObject("user")
                val meta = user.optJSONObject("user_metadata")
                Result.success(
                    AuthResultData(
                        accessToken = json.getString("access_token"),
                        refreshToken = json.optString("refresh_token"),
                        userId = user.getString("id"),
                        email = user.optString("email", email.trim()),
                        displayName = meta?.optString("display_name").orEmpty().ifBlank {
                            user.optString("email", "").substringBefore("@")
                        }
                    )
                )
            }
        } catch (t: Throwable) {
            Result.failure(t)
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
                val url = "${SupabaseConfig.url}/auth/v1/token?grant_type=id_token"
                val req = baseHeaders(
                    Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMedia))
                ).build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(Exception("HTTP ${resp.code}: ${parseError(body, resp.code)}"))
                    }
                    val json = JSONObject(body)
                    val user = json.getJSONObject("user")
                    val meta = user.optJSONObject("user_metadata")
                    val email = user.optString("email")
                    val displayName = meta?.optString("full_name")
                        ?.ifBlank { meta.optString("name") }
                        ?.ifBlank { meta.optString("display_name") }
                        .orEmpty()
                        .ifBlank { email.substringBefore("@") }
                    Result.success(
                        AuthResultData(
                            accessToken = json.getString("access_token"),
                            refreshToken = json.optString("refresh_token"),
                            userId = user.getString("id"),
                            email = email,
                            displayName = displayName
                        )
                    )
                }
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    suspend fun getUserFromAccessToken(accessToken: String, refreshToken: String = ""): Result<AuthResultData> =
        withContext(Dispatchers.IO) {
            try {
                val req = baseHeaders(
                    Request.Builder().url("${SupabaseConfig.url}/auth/v1/user").get(),
                    bearerToken = accessToken
                ).build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(Exception("HTTP ${resp.code}: ${parseError(body, resp.code)}"))
                    }
                    val user = JSONObject(body)
                    val meta = user.optJSONObject("user_metadata")
                    val email = user.optString("email")
                    val displayName = meta?.optString("full_name")
                        ?.ifBlank { meta.optString("name") }
                        ?.ifBlank { meta.optString("display_name") }
                        .orEmpty()
                        .ifBlank { email.substringBefore("@") }
                    Result.success(
                        AuthResultData(
                            accessToken = accessToken,
                            refreshToken = refreshToken,
                            userId = user.getString("id"),
                            email = email,
                            displayName = displayName
                        )
                    )
                }
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    /**
     * Ensures a row exists in public.profiles for the authenticated user (defense-in-depth alongside DB trigger).
     */
    suspend fun ensureProfileRow(
        accessToken: String,
        userId: String,
        displayName: String,
        avatarUrl: String = ""
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject()
                .put("id", userId)
                .put("display_name", displayName.trim())
            if (avatarUrl.isNotBlank()) {
                payload.put("avatar_url", avatarUrl.trim())
            }
            val url = "${SupabaseConfig.url}/rest/v1/profiles".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("on_conflict", "id")
                ?.build() ?: return@withContext Result.failure(IllegalArgumentException("Invalid profiles URL"))
            val req = baseHeaders(
                Request.Builder()
                    .url(url)
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .header("Prefer", "resolution=ignore-duplicates"),
                bearerToken = accessToken
            ).build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(Exception("HTTP ${resp.code}: ${parseError(body, resp.code)}"))
                }
                Result.success(Unit)
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun signUp(email: String, password: String, displayName: String): Result<AuthResultData?> =
        withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject()
                    .put("email", email.trim())
                    .put("password", password)
                    .put("data", JSONObject().put("display_name", displayName.trim()))
                val url = "${SupabaseConfig.url}/auth/v1/signup"
                val req = baseHeaders(
                    Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMedia))
                ).build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(Exception("HTTP ${resp.code}: ${parseError(body, resp.code)}"))
                    }
                    val json = JSONObject(body)
                    val accessToken = json.optString("access_token")
                    if (accessToken.isBlank()) {
                        return@withContext Result.success(null)
                    }
                    val user = json.getJSONObject("user")
                    Result.success(
                        AuthResultData(
                            accessToken = accessToken,
                            refreshToken = json.optString("refresh_token"),
                            userId = user.getString("id"),
                            email = user.optString("email", email.trim()),
                            displayName = displayName.trim().ifBlank {
                                email.trim().substringBefore("@")
                            }
                        )
                    )
                }
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    suspend fun resetPassword(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().put("email", email.trim())
            val req = baseHeaders(
                Request.Builder()
                    .url("${SupabaseConfig.url}/auth/v1/recover")
                    .post(payload.toString().toRequestBody(jsonMedia))
            ).build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(Exception("HTTP ${resp.code}: ${parseError(body, resp.code)}"))
                }
                Result.success(Unit)
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun signOut(accessToken: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured || accessToken.isBlank()) return@withContext Result.success(Unit)
        try {
            val req = baseHeaders(
                Request.Builder()
                    .url("${SupabaseConfig.url}/auth/v1/logout")
                    .post("{}".toRequestBody(jsonMedia)),
                bearerToken = accessToken
            ).build()
            httpClient.newCall(req).execute().use { Result.success(Unit) }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    /**
     * Checks server-side admin_roles table using the user's JWT so RLS enforces authorization.
     */
    suspend fun verifyServerAdminRole(accessToken: String, userId: String): Boolean =
        withContext(Dispatchers.IO) {
            if (!SupabaseConfig.isConfigured || accessToken.isBlank() || userId.isBlank()) return@withContext false
            try {
                val url = "${SupabaseConfig.url}/rest/v1/admin_roles".toHttpUrlOrNull()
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
        if (!SupabaseConfig.isConfigured) {
            return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        }
        try {
            val builder = "${SupabaseConfig.url}/rest/v1/$table".toHttpUrlOrNull()?.newBuilder()
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid table URL"))
            queryParams.forEach { (k, v) -> builder.addQueryParameter(k, v) }
            val req = baseHeaders(Request.Builder().url(builder.build()).get(), bearerToken).build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext Result.failure(Exception(parseError(body, resp.code)))
                Result.success(JSONArray(body.ifBlank { "[]" }))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun upsertRow(
        table: String,
        payload: JSONObject,
        bearerToken: String?,
        onConflict: String? = null
    ): Result<JSONArray> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured) {
            return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        }
        try {
            val builder = "${SupabaseConfig.url}/rest/v1/$table".toHttpUrlOrNull()?.newBuilder()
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
                if (!resp.isSuccessful) return@withContext Result.failure(Exception(parseError(body, resp.code)))
                Result.success(JSONArray(body.ifBlank { "[]" }))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun deleteRow(
        table: String,
        filters: Map<String, String>,
        bearerToken: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured) {
            return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        }
        try {
            val builder = "${SupabaseConfig.url}/rest/v1/$table".toHttpUrlOrNull()?.newBuilder()
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid table URL"))
            filters.forEach { (k, v) -> builder.addQueryParameter(k, v) }
            val req = baseHeaders(Request.Builder().url(builder.build()).delete(), bearerToken).build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext Result.failure(Exception(parseError(body, resp.code)))
                Result.success(Unit)
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    /**
     * Uploads an image selected via Android Photo Picker to Supabase Storage.
     * Validates MIME type (image/jpeg, image/png, image/webp) and max size (10MB).
     */
    suspend fun uploadImage(
        context: Context,
        bucket: String,
        objectPath: String,
        uri: Uri,
        bearerToken: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured) {
            return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        }
        val allowedMimes = setOf("image/jpeg", "image/png", "image/webp")
        val mimeType = context.contentResolver.getType(uri)?.lowercase().orEmpty()
        if (mimeType !in allowedMimes) {
            return@withContext Result.failure(IllegalArgumentException("Only JPEG, PNG, and WebP images are allowed"))
        }
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return@withContext Result.failure(IllegalStateException("Could not read selected image"))
        if (bytes.size > 10 * 1024 * 1024) {
            return@withContext Result.failure(IllegalArgumentException("Image exceeds 10MB limit"))
        }
        try {
            val safePath = objectPath.replace("..", "").trimStart('/')
            val url = "${SupabaseConfig.url}/storage/v1/object/$bucket/$safePath"
            val req = Request.Builder()
                .url(url)
                .header("apikey", SupabaseConfig.anonKey)
                .header("Authorization", "Bearer $bearerToken")
                .header("x-upsert", "true")
                .post(bytes.toRequestBody(mimeType.toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext Result.failure(Exception(parseError(body, resp.code)))
                Result.success("${SupabaseConfig.url}/storage/v1/object/public/$bucket/$safePath")
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }
}
