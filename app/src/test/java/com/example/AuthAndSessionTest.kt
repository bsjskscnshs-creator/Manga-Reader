package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.core.GoogleAuthConfig
import com.example.core.GoogleCredentialResult
import com.example.core.GoogleSignInHelper
import com.example.core.PreferencesManager
import com.example.core.StoredSession
import com.example.core.SupabaseConfig
import com.example.data.remote.SupabaseClient
import com.example.data.remote.SupabaseErrorTranslator
import com.example.data.remote.SupabaseHttpException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuthAndSessionTest {

    private fun fakeClient(
        apiKey: String = "sb_publishable_test_key_12345",
        handler: (Request) -> Pair<Int, String>
    ): Pair<SupabaseClient, MutableList<Request>> {
        val captured = mutableListOf<Request>()
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            captured.add(req)
            val (code, json) = handler(req)
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code in 200..299) "OK" else "Error")
                .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
                .build()
        }
        val okHttp = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val client = SupabaseClient(
            httpClient = okHttp,
            baseUrlProvider = { "https://example.supabase.co" },
            apiKeyProvider = { apiKey }
        )
        return client to captured
    }

    @Test
    fun `valid email sign in uses apikey header without Bearer publishable key and extracts avatar`() = runBlocking {
        val (client, requests) = fakeClient {
            200 to """
                {
                  "access_token": "jwt_access_123",
                  "refresh_token": "jwt_refresh_456",
                  "user": {
                    "id": "11111111-1111-1111-1111-111111111111",
                    "email": "reader@example.com",
                    "user_metadata": {
                      "full_name": "Manga Reader",
                      "avatar_url": "https://cdn.example.com/avatar.png"
                    }
                  }
                }
            """.trimIndent()
        }

        val result = client.signIn("reader@example.com", "secret123")
        assertTrue(result.isSuccess)
        val auth = result.getOrThrow()
        assertEquals("jwt_access_123", auth.accessToken)
        assertEquals("jwt_refresh_456", auth.refreshToken)
        assertEquals("11111111-1111-1111-1111-111111111111", auth.userId)
        assertEquals("Manga Reader", auth.displayName)
        assertEquals("https://cdn.example.com/avatar.png", auth.avatarUrl)

        val sent = requests.single()
        assertEquals("POST", sent.method)
        assertTrue(sent.url.toString().endsWith("/auth/v1/token?grant_type=password"))
        assertEquals("sb_publishable_test_key_12345", sent.header("apikey"))
        assertNull("sb_publishable_ key must NOT be sent as Bearer token", sent.header("Authorization"))
    }

    @Test
    fun `wrong password returns Arabic Supabase error message`() = runBlocking {
        val (client, _) = fakeClient {
            400 to """{"error":"invalid_grant","error_description":"Invalid login credentials"}"""
        }

        val result = client.signIn("reader@example.com", "wrongpass")
        assertTrue(result.isFailure)
        val err = result.exceptionOrNull()
        assertTrue(err is SupabaseHttpException)
        assertTrue(err!!.message!!.contains("غير صحيحة"))
    }

    @Test
    fun `unconfirmed email returns Arabic verification message`() = runBlocking {
        val (client, _) = fakeClient {
            400 to """{"error":"email_not_confirmed","msg":"Email not confirmed"}"""
        }

        val result = client.signIn("new@example.com", "secret123")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("غير مؤكد"))
    }

    @Test
    fun `google id token sign in calls id_token grant endpoint`() = runBlocking {
        val (client, requests) = fakeClient {
            200 to """
                {
                  "access_token": "google_jwt",
                  "refresh_token": "google_refresh",
                  "user": {
                    "id": "22222222-2222-2222-2222-222222222222",
                    "email": "user@gmail.com",
                    "user_metadata": { "name": "Google User", "picture": "https://lh3.googleusercontent.com/pic" }
                  }
                }
            """.trimIndent()
        }

        val result = client.signInWithGoogleIdToken("id_tok_xyz", "raw_nonce")
        assertTrue(result.isSuccess)
        assertEquals("https://lh3.googleusercontent.com/pic", result.getOrThrow().avatarUrl)
        assertTrue(requests.single().url.toString().endsWith("/auth/v1/token?grant_type=id_token"))
    }

    @Test
    fun `ensureProfileRow uses ignore-duplicates and falls back if email column missing`() = runBlocking {
        var attempt = 0
        val (client, requests) = fakeClient { _ ->
            attempt++
            if (attempt == 1) {
                400 to """{"message":"Could not find the 'email' column of 'profiles' in the schema cache"}"""
            } else {
                201 to "[]"
            }
        }

        val result = client.ensureProfileRow(
            accessToken = "user_jwt",
            userId = "33333333-3333-3333-3333-333333333333",
            email = "user@example.com",
            displayName = "Reader",
            avatarUrl = "https://cdn.example.com/a.jpg"
        )
        assertTrue(result.isSuccess)
        assertEquals(2, requests.size)
        assertEquals("id", requests[0].url.queryParameter("on_conflict"))
        assertEquals("resolution=ignore-duplicates", requests[0].header("Prefer"))
        assertEquals("Bearer user_jwt", requests[0].header("Authorization"))
    }

    @Test
    fun `refresh session hits refresh_token endpoint and updates tokens`() = runBlocking {
        val (client, requests) = fakeClient {
            200 to """
                {
                  "access_token": "new_access_jwt",
                  "refresh_token": "new_refresh_jwt",
                  "user": {
                    "id": "44444444-4444-4444-4444-444444444444",
                    "email": "reader@example.com"
                  }
                }
            """.trimIndent()
        }

        val refreshed = client.refreshSession("old_refresh_jwt")
        assertTrue(refreshed.isSuccess)
        assertEquals("new_access_jwt", refreshed.getOrThrow().accessToken)
        assertEquals("new_refresh_jwt", refreshed.getOrThrow().refreshToken)
        assertTrue(requests.single().url.toString().endsWith("/auth/v1/token?grant_type=refresh_token"))
    }

    @Test
    fun `signOut calls logout endpoint with bearer token`() = runBlocking {
        val (client, requests) = fakeClient { 204 to "" }
        val res = client.signOut("user_access_jwt")
        assertTrue(res.isSuccess)
        assertTrue(requests.single().url.toString().endsWith("/auth/v1/logout"))
        assertEquals("Bearer user_access_jwt", requests.single().header("Authorization"))
    }

    @Test
    fun `network exceptions translate to clear Arabic messages`() {
        val offlineMsg = SupabaseErrorTranslator.translateNetworkError(UnknownHostException("no dns"))
        val timeoutMsg = SupabaseErrorTranslator.translateNetworkError(SocketTimeoutException("timeout"))
        assertTrue(offlineMsg.contains("اتصال"))
        assertTrue(timeoutMsg.contains("مهلة"))
    }

    @Test
    fun `preferences manager persists restores and clears session including avatar`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = PreferencesManager(context)
        val saved = StoredSession(
            accessToken = "tok_abc",
            refreshToken = "ref_def",
            userId = "uid_999",
            email = "test@example.com",
            displayName = "Test User",
            bio = "قارئ مانغا محترف",
            avatarUrl = "https://cdn.example.com/me.png",
            isAdminVerified = false
        )
        prefs.saveSession(saved)

        val restored = prefs.getSessionSnapshot()
        assertTrue(restored.isSignedIn)
        assertEquals("tok_abc", restored.accessToken)
        assertEquals("ref_def", restored.refreshToken)
        assertEquals("uid_999", restored.userId)
        assertEquals("قارئ مانغا محترف", restored.bio)
        assertEquals("https://cdn.example.com/me.png", restored.avatarUrl)

        prefs.clearSession()
        val afterSignOut = prefs.getSessionSnapshot()
        assertFalse(afterSignOut.isSignedIn)
        assertEquals("", afterSignOut.accessToken)
        assertEquals("", afterSignOut.bio)
        assertEquals("", afterSignOut.avatarUrl)
    }

    @Test
    fun `oauth callback uri parses access token and fragment correctly`() {
        val uri = Uri.parse("mymanga://auth-callback#access_token=tok_1&refresh_token=ref_2&type=bearer")
        assertEquals("mymanga", uri.scheme)
        assertEquals("auth-callback", uri.host)
        assertNotNull(uri.encodedFragment)
        assertTrue(uri.encodedFragment!!.contains("access_token=tok_1"))
    }

    @Test
    fun `developer console cancellation error is classified as TechnicalFailure not Cancelled`() {
        val classified = GoogleSignInHelper.classifyCancellationException(
            exceptionType = "GetCredentialCancellationException",
            errorType = "android.credentials.GetCredentialException.TYPE_USER_CANCELED",
            rawDetail = "[28444] Developer console is not set up correctly."
        )
        assertTrue(classified is GoogleCredentialResult.TechnicalFailure)
        val failure = classified as GoogleCredentialResult.TechnicalFailure
        assertTrue(failure.shouldFallbackToOAuth)
        assertTrue(failure.arabicMessage.contains("SHA-1"))
    }

    @Test
    fun `plain user dismissal cancellation error is classified as Cancelled`() {
        val classified = GoogleSignInHelper.classifyCancellationException(
            exceptionType = "GetCredentialCancellationException",
            errorType = "android.credentials.GetCredentialException.TYPE_USER_CANCELED",
            rawDetail = "activity is cancelled by the user."
        )
        assertTrue(classified is GoogleCredentialResult.Cancelled)
    }

    @Test
    fun `google web client id fallback and oauth pkce url are properly formatted`() {
        assertEquals(
            "512846586884-k8lkrm25314ul4dcit6nsapq67ul44r6.apps.googleusercontent.com",
            GoogleAuthConfig.webClientId
        )
        assertTrue(GoogleAuthConfig.isConfigured)

        val verifier = GoogleSignInHelper.generatePkceVerifier()
        val challenge = GoogleSignInHelper.generatePkceChallenge(verifier)
        val oauthUrl = SupabaseConfig.buildGoogleOAuthUrl(codeChallenge = challenge)
        assertTrue(oauthUrl.contains("provider=google"))
        assertTrue(oauthUrl.contains("mymanga%3A%2F%2Fauth-callback"))
        assertFalse("OAuth URL must not pass extra prompt param", oauthUrl.contains("prompt="))
        assertTrue(oauthUrl.contains("code_challenge_method=s256"))
        assertTrue(oauthUrl.contains("code_challenge="))
    }

    @Test
    fun `exchangePkceCode sends auth_code and code_verifier to pkce grant endpoint`() = runBlocking {
        val (client, requests) = fakeClient {
            200 to """
                {
                  "access_token": "pkce_access_jwt",
                  "refresh_token": "pkce_refresh_jwt",
                  "user": {
                    "id": "55555555-5555-5555-5555-555555555555",
                    "email": "jzhsbbsbskz@gmail.com",
                    "user_metadata": { "full_name": "Developer" }
                  }
                }
            """.trimIndent()
        }

        val result = client.exchangePkceCode("auth_code_123", "verifier_xyz")
        assertTrue(result.isSuccess)
        assertEquals("pkce_access_jwt", result.getOrThrow().accessToken)
        assertTrue(requests.single().url.toString().endsWith("/auth/v1/token?grant_type=pkce"))
    }

    @Test
    fun `preferences manager persists and consumes pkce verifier once`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = PreferencesManager(context)
        prefs.savePendingPkceVerifier("pkce_verifier_secret")
        assertEquals("pkce_verifier_secret", prefs.consumePendingPkceVerifier())
        assertEquals("", prefs.consumePendingPkceVerifier())
    }

    @Test
    fun `nonce mismatch error translates cleanly to Arabic`() {
        val msg = SupabaseErrorTranslator.translateHttpError(
            httpCode = 400,
            rawMessage = "Passed nonce and nonce in id_token should either both exist or not."
        )
        assertTrue(msg.contains("nonce"))
        assertTrue(msg.contains("المتصفح"))
    }

    @Test
    fun `checkAuthSettings reports disabled google provider with email enabled`() = runBlocking {
        val (client, requests) = fakeClient {
            200 to """{"external":{"email":true,"google":false},"disable_signup":false}"""
        }

        val status = client.checkAuthSettings()
        assertTrue(status.checked)
        assertTrue(status.reachable)
        assertFalse(status.isMissingKey)
        assertTrue(status.emailEnabled)
        assertFalse(status.googleEnabled)
        assertTrue(status.message.contains("غير مفعّل"))
        assertTrue(requests.single().url.toString().endsWith("/auth/v1/settings"))
    }

    @Test
    fun `checkAuthSettings reports enabled google provider when server enables it`() = runBlocking {
        val (client, _) = fakeClient {
            200 to """{"external":{"email":true,"google":true},"disable_signup":false}"""
        }

        val status = client.checkAuthSettings()
        assertTrue(status.checked)
        assertTrue(status.reachable)
        assertTrue(status.emailEnabled)
        assertTrue(status.googleEnabled)
        assertTrue(status.message.contains("جاهزة"))
    }

    @Test
    fun `checkAuthSettings reports missing key when api key is empty`() = runBlocking {
        val (client, requests) = fakeClient(apiKey = "") {
            200 to "{}"
        }

        val status = client.checkAuthSettings()
        assertTrue(status.checked)
        assertFalse(status.reachable)
        assertTrue(status.isMissingKey)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `unsupported provider validation error translates with dashboard guidance`() {
        val msg = SupabaseErrorTranslator.translateHttpError(
            httpCode = 400,
            rawMessage = "Unsupported provider: provider is not enabled",
            errorCode = "validation_failed"
        )
        assertTrue(msg.contains("Google"))
        assertTrue(msg.contains("Authentication → Providers → Google"))
        assertTrue(msg.contains("mymanga://auth-callback"))
    }

    @Test
    fun `buildGoogleOAuthUrl without challenge keeps only provider and redirect_to`() {
        val oauthUrl = SupabaseConfig.buildGoogleOAuthUrl(codeChallenge = null)
        val parsed = Uri.parse(oauthUrl)
        assertEquals(setOf("provider", "redirect_to"), parsed.queryParameterNames)
        assertEquals("google", parsed.getQueryParameter("provider"))
        assertEquals("mymanga://auth-callback", parsed.getQueryParameter("redirect_to"))
    }

    @Test
    fun `cleanConfigValue strips wrapping quotes and whitespace`() {
        assertEquals("sb_publishable_abc123", SupabaseConfig.cleanConfigValue("  \"sb_publishable_abc123\"  "))
        assertEquals("sb_publishable_abc123", SupabaseConfig.cleanConfigValue("'sb_publishable_abc123'"))
        assertEquals("https://ijgotsdyqtmijmikniif.supabase.co", SupabaseConfig.cleanConfigValue(" \"https://ijgotsdyqtmijmikniif.supabase.co\" "))
    }

    @Test
    fun `isServiceRoleKey rejects sb_secret and service_role JWT while accepting publishable and anon JWT`() {
        assertTrue(SupabaseConfig.isServiceRoleKey("sb_secret_xyz123"))
        // {"alg":"HS256","typ":"JWT"}.{"role":"service_role"}.sig
        val serviceRoleJwt = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoic2VydmljZV9yb2xlIn0.sig"
        assertTrue(SupabaseConfig.isServiceRoleKey(serviceRoleJwt))
        assertFalse(SupabaseConfig.isValidAnonKey(serviceRoleJwt))

        // {"alg":"HS256","typ":"JWT"}.{"role":"anon"}.sig
        val anonJwt = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoiYW5vbiJ9.sig"
        assertFalse(SupabaseConfig.isServiceRoleKey(anonJwt))
        assertTrue(SupabaseConfig.isValidAnonKey(anonJwt))
        assertFalse(SupabaseConfig.isServiceRoleKey("sb_publishable_test_123"))
        assertTrue(SupabaseConfig.isValidAnonKey("sb_publishable_test_123"))
    }

    @Test
    fun `checkHealth verifies auth settings and rest categories and reports ok when both return 200`() = runBlocking {
        val (client, requests) = fakeClient { req ->
            when {
                req.url.encodedPath.endsWith("/auth/v1/settings") ->
                    200 to """{"external":{"email":true,"google":true}}"""
                req.url.encodedPath.endsWith("/rest/v1/categories") ->
                    200 to """[{"id":"cat-1"}]"""
                else -> 404 to "{}"
            }
        }

        val ping = client.checkHealth()
        assertTrue(ping.ok)
        assertEquals(200, ping.httpCode)
        assertFalse(ping.isMissingKey)
        assertFalse(ping.isPermissionDenied)
        assertEquals(2, requests.size)
    }

    @Test
    fun `checkHealth distinguishes HTTP 401 42501 permission denied from missing API key`() = runBlocking {
        val (client, _) = fakeClient { req ->
            when {
                req.url.encodedPath.endsWith("/auth/v1/settings") ->
                    200 to """{"external":{"email":true,"google":false}}"""
                req.url.encodedPath.endsWith("/rest/v1/categories") ->
                    401 to """{"code":"42501","message":"permission denied for table categories"}"""
                else -> 404 to "{}"
            }
        }

        val ping = client.checkHealth()
        assertFalse(ping.ok)
        assertFalse("Must NOT report missing key when Auth returned 200", ping.isMissingKey)
        assertTrue(ping.isPermissionDenied)
        assertTrue(ping.message.contains("42501"))
    }

    @Test
    fun `checkHealth and checkAuthSettings refuse service_role secret key`() = runBlocking {
        val (client, requests) = fakeClient(apiKey = "sb_secret_forbidden_key") {
            200 to "{}"
        }

        val ping = client.checkHealth()
        assertFalse(ping.ok)
        assertTrue(ping.isInvalidKey)
        assertFalse(ping.isMissingKey)
        assertTrue(ping.message.contains("Service Role"))

        val settings = client.checkAuthSettings()
        assertTrue(settings.checked)
        assertFalse(settings.reachable)
        assertTrue(settings.isServiceRoleKeyRejected)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `signUp handles email confirmation pending and immediate session responses`() = runBlocking {
        val (confirmClient, _) = fakeClient {
            200 to """{"id":"u1","email":"new@example.com","confirmation_sent_at":"2026-12-31T00:00:00Z"}"""
        }
        val confirmResult = confirmClient.signUp("new@example.com", "secret123", "New Reader")
        assertTrue(confirmResult.isSuccess)
        assertNull(confirmResult.getOrThrow())

        val (immediateClient, requests) = fakeClient {
            200 to """
                {
                  "access_token": "signup_jwt",
                  "refresh_token": "signup_refresh",
                  "user": { "id": "u2", "email": "auto@example.com" }
                }
            """.trimIndent()
        }
        val immediateResult = immediateClient.signUp("auto@example.com", "secret123", "Auto Reader")
        assertTrue(immediateResult.isSuccess)
        val auth = immediateResult.getOrThrow()
        assertNotNull(auth)
        assertEquals("signup_jwt", auth!!.accessToken)
        assertEquals("Auto Reader", auth.displayName)
        val signupUrl = requests.single().url
        assertEquals("/auth/v1/signup", signupUrl.encodedPath)
        assertEquals("mymanga://auth-callback", signupUrl.queryParameter("redirect_to"))

        val (dupClient, _) = fakeClient {
            200 to """{"id":"u_dup","email":"taken@example.com","identities":[]}"""
        }
        val dupResult = dupClient.signUp("taken@example.com", "secret123", "Dup Reader")
        assertTrue(dupResult.isFailure)
        assertTrue(dupResult.exceptionOrNull()?.message.orEmpty().contains("مسجل مسبقاً"))

        val (hashClient, hashRequests) = fakeClient {
            200 to """
                {
                  "access_token": "hash_jwt",
                  "refresh_token": "hash_refresh",
                  "user": { "id": "u3", "email": "verified@example.com" }
                }
            """.trimIndent()
        }
        val hashResult = hashClient.verifyTokenHash("tok_hash_123", "signup", "Verified Reader")
        assertTrue(hashResult.isSuccess)
        assertEquals("hash_jwt", hashResult.getOrThrow().accessToken)
        assertEquals("/auth/v1/verify", hashRequests.single().url.encodedPath)
    }

    @Test
    fun `getUserFromAccessToken restores user profile from valid jwt`() = runBlocking {
        val (client, requests) = fakeClient {
            200 to """
                {
                  "id": "u_restore",
                  "email": "reader@example.com",
                  "user_metadata": { "display_name": "Restored Reader" }
                }
            """.trimIndent()
        }

        val result = client.getUserFromAccessToken("valid_jwt", "valid_refresh")
        assertTrue(result.isSuccess)
        assertEquals("u_restore", result.getOrThrow().userId)
        assertEquals("Restored Reader", result.getOrThrow().displayName)
        assertEquals("Bearer valid_jwt", requests.single().header("Authorization"))
    }

    @Test
    fun `missing avatars storage bucket translates clearly to Arabic`() {
        val msg = SupabaseErrorTranslator.translateHttpError(
            httpCode = 400,
            rawMessage = "Bucket not found",
            errorCode = "NoSuchBucket"
        )
        assertTrue(msg.contains("avatars"))
        assertTrue(msg.contains("غير موجودة"))
    }
}
