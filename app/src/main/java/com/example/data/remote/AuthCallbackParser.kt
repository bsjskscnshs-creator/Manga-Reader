package com.example.data.remote

import com.example.core.SupabaseConfig
import java.net.URI
import java.net.URLDecoder

data class ParsedAuthCallback(
    val accessToken: String = "",
    val refreshToken: String = "",
    val code: String = "",
    val tokenHash: String = "",
    val token: String = "",
    val type: String = "",
    val error: String = "",
    val errorDescription: String = "",
    val isFromDeepLink: Boolean = false
) {
    val isSignupVerification: Boolean
        get() = type.equals("signup", ignoreCase = true) ||
            type.equals("email", ignoreCase = true) ||
            tokenHash.isNotBlank() ||
            token.isNotBlank()
}

sealed interface AuthCallbackParseResult {
    data class Valid(val callback: ParsedAuthCallback) : AuthCallbackParseResult
    data class Rejected(val reasonAr: String) : AuthCallbackParseResult
}

/**
 * Pure JVM parser & validator for Supabase Auth deep-link callbacks (mymanga://auth-callback)
 * and pasted email confirmation links (strictly confined to the configured Supabase HTTPS host).
 */
object AuthCallbackParser {
    val ALLOWED_VERIFY_TYPES: Set<String> = setOf(
        "signup",
        "email",
        "magiclink",
        "recovery",
        "invite",
        "email_change"
    )

    fun extractHostFromUrl(rawUrl: String): String {
        return try {
            URI(rawUrl.trim()).host.orEmpty().lowercase()
        } catch (_: Throwable) {
            ""
        }
    }

    fun looksLikeUrl(input: String): Boolean {
        val trimmed = input.trim().lowercase()
        return trimmed.startsWith("http://") ||
            trimmed.startsWith("https://") ||
            trimmed.startsWith("${SupabaseConfig.OAUTH_SCHEME}://") ||
            trimmed.contains("://")
    }

    /**
     * Converts Arabic-Indic / Persian numerals to ASCII digits and removes whitespace/hyphens
     * for numeric OTP codes while leaving non-numeric tokens intact.
     */
    fun normalizeOtpToken(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val ascii = buildString(trimmed.length) {
            for (ch in trimmed) {
                when (ch) {
                    in '\u0660'..'\u0669' -> append('0' + (ch - '\u0660'))
                    in '\u06F0'..'\u06F9' -> append('0' + (ch - '\u06F0'))
                    ' ', '-', '\u200E', '\u200F', '\u061C' -> Unit
                    else -> append(ch)
                }
            }
        }
        return ascii.trim()
    }

    fun parse(
        rawUrl: String,
        expectedSupabaseHost: String = extractHostFromUrl(SupabaseConfig.url)
    ): AuthCallbackParseResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return AuthCallbackParseResult.Rejected("الرابط فارغ. يرجى لصق رابط التأكيد من رسالة البريد الإلكتروني.")
        }

        val uri = try {
            URI(trimmed)
        } catch (_: Throwable) {
            return AuthCallbackParseResult.Rejected("صيغة رابط التأكيد غير صالحة.")
        }

        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        val path = uri.path.orEmpty()
        val normalizedExpectedHost = expectedSupabaseHost.trim().lowercase()

        val isAppCallback = scheme == SupabaseConfig.OAUTH_SCHEME && host == SupabaseConfig.OAUTH_HOST
        val isSupabaseVerifyLink = scheme == "https" &&
            normalizedExpectedHost.isNotEmpty() &&
            host == normalizedExpectedHost &&
            path.trimEnd('/') == "/auth/v1/verify"

        if (!isAppCallback && !isSupabaseVerifyLink) {
            return AuthCallbackParseResult.Rejected(
                "هذا الرابط لا ينتمي إلى MY MANGA أو خادم Supabase المعتمد. يُرجى استخدام الرابط من رسالة التفعيل الرسمية فقط."
            )
        }

        val params = linkedMapOf<String, String>()
        listOfNotNull(uri.rawQuery, uri.rawFragment).forEach { part ->
            if (part.isNotBlank()) {
                part.split("&").forEach { pair ->
                    val idx = pair.indexOf('=')
                    if (idx > 0) {
                        val key = safeDecode(pair.substring(0, idx))
                        val value = safeDecode(pair.substring(idx + 1))
                        if (key.isNotBlank()) {
                            params[key] = value
                        }
                    }
                }
            }
        }

        val rawType = params["type"].orEmpty().trim().lowercase()
        val safeType = if (rawType.isEmpty() || rawType in ALLOWED_VERIFY_TYPES) rawType else ""

        return AuthCallbackParseResult.Valid(
            ParsedAuthCallback(
                accessToken = params["access_token"].orEmpty().trim(),
                refreshToken = params["refresh_token"].orEmpty().trim(),
                code = params["code"].orEmpty().trim(),
                tokenHash = params["token_hash"].orEmpty().trim(),
                token = params["token"].orEmpty().trim(),
                type = safeType,
                error = params["error"].orEmpty().trim(),
                errorDescription = params["error_description"].orEmpty().trim(),
                isFromDeepLink = isAppCallback
            )
        )
    }

    /**
     * Supabase returns HTTP 200 with no access_token and an empty `identities` array when
     * attempting to sign up an already-registered email while email confirmations are enabled.
     */
    fun isObfuscatedExistingUser(hasAccessToken: Boolean, identitiesCount: Int?): Boolean {
        return !hasAccessToken && identitiesCount != null && identitiesCount == 0
    }

    private fun safeDecode(value: String): String {
        return try {
            URLDecoder.decode(value, Charsets.UTF_8.name())
        } catch (_: Throwable) {
            value
        }
    }
}
