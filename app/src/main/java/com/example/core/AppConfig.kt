package com.example.core

import com.example.BuildConfig
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress

object AppConstants {
    /** Only this account email can unlock the Developer / Admin surface after server-side verification. */
    const val DEVELOPER_EMAIL = "jzhsbbsbskz@gmail.com"
}

object SupabaseConfig {
    const val DEFAULT_URL = "https://ijgotsdyqtmijmikniif.supabase.co"
    const val OAUTH_SCHEME = "mymanga"
    const val OAUTH_HOST = "auth-callback"
    const val OAUTH_REDIRECT_URI = "mymanga://auth-callback"

    /** Strips accidental whitespace and wrapping quotes from BuildConfig/env strings. */
    fun cleanConfigValue(raw: String): String {
        var value = raw.trim()
        if ((value.startsWith("\"") && value.endsWith("\"") && value.length >= 2) ||
            (value.startsWith("'") && value.endsWith("'") && value.length >= 2)
        ) {
            value = value.substring(1, value.length - 1).trim()
        }
        return value
    }

    /** Detects accidental Supabase secret / service_role keys (must NEVER be embedded in client apps). */
    fun isServiceRoleKey(key: String): Boolean {
        val cleaned = cleanConfigValue(key)
        if (cleaned.startsWith("sb_secret_")) return true
        if (cleaned.startsWith("eyJ") && cleaned.count { it == '.' } >= 2) {
            return try {
                val payload = cleaned.split('.')[1]
                val decoded = String(
                    android.util.Base64.decode(
                        payload,
                        android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
                    ),
                    Charsets.UTF_8
                )
                decoded.contains("\"role\"") && decoded.contains("service_role")
            } catch (_: Throwable) {
                false
            }
        }
        return false
    }

    fun isValidAnonKey(rawKey: String): Boolean {
        val key = cleanConfigValue(rawKey)
        if (key.isBlank() || key.startsWith("MY_") || key.equals("null", ignoreCase = true)) return false
        if (isServiceRoleKey(key)) return false
        return key.startsWith("sb_publishable_") || key.length >= 20
    }

    val url: String
        get() = try {
            val cleaned = cleanConfigValue(BuildConfig.SUPABASE_URL).trimEnd('/')
            if (cleaned.startsWith("https://")) cleaned else DEFAULT_URL
        } catch (_: Throwable) {
            DEFAULT_URL
        }

    private val rawAnonKeyFromBuildConfig: String
        get() = try {
            cleanConfigValue(BuildConfig.SUPABASE_ANON_KEY)
        } catch (_: Throwable) {
            ""
        }

    val hasServiceRoleKeyConfigured: Boolean
        get() = isServiceRoleKey(rawAnonKeyFromBuildConfig)

    val anonKey: String
        get() {
            val raw = rawAnonKeyFromBuildConfig
            return if (isServiceRoleKey(raw)) "" else raw
        }

    val isPublishableKey: Boolean
        get() = anonKey.startsWith("sb_publishable_")

    val isConfigured: Boolean
        get() = url.startsWith("https://") && isValidAnonKey(anonKey)

    /**
     * Builds the Supabase Google OAuth authorize URL with only the required parameters
     * (provider, redirect_to, and optional PKCE S256 challenge) to avoid validation_failed errors.
     */
    fun buildGoogleOAuthUrl(codeChallenge: String? = null): String {
        val builder = "$url/auth/v1/authorize".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("provider", "google")
            ?.addQueryParameter("redirect_to", OAUTH_REDIRECT_URI)
        if (builder != null) {
            if (!codeChallenge.isNullOrBlank()) {
                builder.addQueryParameter("code_challenge", codeChallenge)
                builder.addQueryParameter("code_challenge_method", "s256")
            }
            return builder.build().toString()
        }
        val base = "$url/auth/v1/authorize?provider=google&redirect_to=mymanga%3A%2F%2Fauth-callback"
        return if (!codeChallenge.isNullOrBlank()) {
            "$base&code_challenge=$codeChallenge&code_challenge_method=s256"
        } else base
    }
}

object GoogleAuthConfig {
    /** Public OAuth 2.0 Web Client ID (NOT a client secret — safe fallback when env var is unset). */
    const val DEFAULT_WEB_CLIENT_ID =
        "512846586884-k8lkrm25314ul4dcit6nsapq67ul44r6.apps.googleusercontent.com"

    val webClientId: String
        get() {
            val fromBuildConfig = try {
                BuildConfig.GOOGLE_WEB_CLIENT_ID.trim()
            } catch (_: Throwable) {
                ""
            }
            return if (isValidWebClientId(fromBuildConfig)) fromBuildConfig else DEFAULT_WEB_CLIENT_ID
        }

    fun isValidWebClientId(value: String): Boolean =
        value.isNotBlank() &&
            !value.startsWith("MY_") &&
            value != "null" &&
            value.endsWith(".apps.googleusercontent.com")

    val isConfigured: Boolean
        get() = isValidWebClientId(webClientId)
}

/**
 * Validates external URLs for custom API sources and image links.
 * Enforces HTTPS and rejects loopback, private, and link-local hosts.
 */
object UrlSecurityValidator {
    fun isSafeHttpsUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        val parsed = trimmed.toHttpUrlOrNull() ?: return false
        if (parsed.scheme != "https") return false
        val host = parsed.host.lowercase()
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) {
            return false
        }
        if (host == "127.0.0.1" || host == "0.0.0.0" || host == "169.254.169.254" || host == "::1") {
            return false
        }
        if (host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))) {
            val parts = host.split(".").mapNotNull { it.toIntOrNull() }
            if (parts.size == 4) {
                val (a, b) = parts[0] to parts[1]
                if (a == 10 || a == 127 || a == 0) return false
                if (a == 172 && b in 16..31) return false
                if (a == 192 && b == 168) return false
                if (a == 169 && b == 254) return false
            }
        }
        return true
    }

    fun isResolvedHostSafe(rawUrl: String): Boolean {
        if (!isSafeHttpsUrl(rawUrl)) return false
        val host = rawUrl.trim().toHttpUrlOrNull()?.host ?: return false
        return try {
            val addresses = InetAddress.getAllByName(host)
            addresses.isNotEmpty() && addresses.none { addr ->
                addr.isAnyLocalAddress ||
                    addr.isLoopbackAddress ||
                    addr.isLinkLocalAddress ||
                    addr.isSiteLocalAddress ||
                    addr.isMulticastAddress
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun isSafeDisplayUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("content://") || trimmed.startsWith("file://")) return true
        return isSafeHttpsUrl(trimmed)
    }
}
