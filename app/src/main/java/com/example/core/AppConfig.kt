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

    val url: String = try {
        BuildConfig.SUPABASE_URL.trim().trimEnd('/').ifBlank { DEFAULT_URL }
    } catch (_: Throwable) {
        DEFAULT_URL
    }

    val anonKey: String
        get() = try {
            BuildConfig.SUPABASE_ANON_KEY.trim()
        } catch (_: Throwable) {
            ""
        }

    val isPublishableKey: Boolean
        get() = anonKey.startsWith("sb_publishable_")

    val isConfigured: Boolean
        get() = url.startsWith("https://") &&
            anonKey.isNotBlank() &&
            !anonKey.startsWith("MY_") &&
            anonKey != "null" &&
            (isPublishableKey || anonKey.length >= 20)

    /**
     * Builds the Supabase Google OAuth authorize URL compatible with both Implicit and PKCE (S256) flows.
     * Always passes redirect_to=mymanga://auth-callback and prompt=select_account so users can pick any account.
     */
    fun buildGoogleOAuthUrl(codeChallenge: String? = null): String {
        val builder = "$url/auth/v1/authorize".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("provider", "google")
            ?.addQueryParameter("redirect_to", OAUTH_REDIRECT_URI)
            ?.addQueryParameter("prompt", "select_account")
        if (builder != null) {
            if (!codeChallenge.isNullOrBlank()) {
                builder.addQueryParameter("code_challenge", codeChallenge)
                builder.addQueryParameter("code_challenge_method", "s256")
            }
            return builder.build().toString()
        }
        val base = "$url/auth/v1/authorize?provider=google&redirect_to=mymanga%3A%2F%2Fauth-callback&prompt=select_account"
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
