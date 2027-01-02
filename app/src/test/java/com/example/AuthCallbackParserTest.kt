package com.example

import com.example.data.remote.AuthCallbackParseResult
import com.example.data.remote.AuthCallbackParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthCallbackParserTest {
    private val expectedHost = "ijgotsdyqtmijmikniif.supabase.co"

    @Test
    fun parse_acceptsDeepLinkWithFragmentTokens() {
        val result = AuthCallbackParser.parse(
            "mymanga://auth-callback#access_token=tok_abc&refresh_token=ref_xyz&type=signup",
            expectedSupabaseHost = expectedHost
        )
        assertTrue(result is AuthCallbackParseResult.Valid)
        val cb = (result as AuthCallbackParseResult.Valid).callback
        assertEquals("tok_abc", cb.accessToken)
        assertEquals("ref_xyz", cb.refreshToken)
        assertEquals("signup", cb.type)
        assertTrue(cb.isSignupVerification)
        assertTrue(cb.isFromDeepLink)
    }

    @Test
    fun parse_acceptsDeepLinkWithTokenHash() {
        val result = AuthCallbackParser.parse(
            "mymanga://auth-callback?token_hash=hash_123&type=signup",
            expectedSupabaseHost = expectedHost
        )
        assertTrue(result is AuthCallbackParseResult.Valid)
        val cb = (result as AuthCallbackParseResult.Valid).callback
        assertEquals("hash_123", cb.tokenHash)
        assertEquals("signup", cb.type)
        assertTrue(cb.isSignupVerification)
    }

    @Test
    fun parse_acceptsExactSupabaseVerifyLink() {
        val result = AuthCallbackParser.parse(
            "https://ijgotsdyqtmijmikniif.supabase.co/auth/v1/verify?token=t_999&type=signup&redirect_to=mymanga%3A%2F%2Fauth-callback",
            expectedSupabaseHost = expectedHost
        )
        assertTrue(result is AuthCallbackParseResult.Valid)
        val cb = (result as AuthCallbackParseResult.Valid).callback
        assertEquals("t_999", cb.token)
        assertEquals("signup", cb.type)
        assertTrue(cb.isSignupVerification)
        assertFalse(cb.isFromDeepLink)
    }

    @Test
    fun parse_rejectsUntrustedHostsAndSchemes() {
        val evilHost = AuthCallbackParser.parse(
            "https://evil.example/auth/v1/verify?token_hash=abc&type=signup",
            expectedSupabaseHost = expectedHost
        )
        assertTrue(evilHost is AuthCallbackParseResult.Rejected)

        val httpScheme = AuthCallbackParser.parse(
            "http://ijgotsdyqtmijmikniif.supabase.co/auth/v1/verify?token_hash=abc&type=signup",
            expectedSupabaseHost = expectedHost
        )
        assertTrue(httpScheme is AuthCallbackParseResult.Rejected)

        val wrongPath = AuthCallbackParser.parse(
            "https://ijgotsdyqtmijmikniif.supabase.co/rest/v1/profiles?token=abc",
            expectedSupabaseHost = expectedHost
        )
        assertTrue(wrongPath is AuthCallbackParseResult.Rejected)

        val jsScheme = AuthCallbackParser.parse(
            "javascript:alert(1)",
            expectedSupabaseHost = expectedHost
        )
        assertTrue(jsScheme is AuthCallbackParseResult.Rejected)
    }

    @Test
    fun normalizeOtpToken_handlesArabicIndicDigitsAndSpaces() {
        assertEquals("123456", AuthCallbackParser.normalizeOtpToken("١٢٣-٤٥٦"))
        assertEquals("98765432", AuthCallbackParser.normalizeOtpToken("  ۹۸۷۶ ۵۴۳۲  "))
        assertEquals("654321", AuthCallbackParser.normalizeOtpToken("654 321"))
    }

    @Test
    fun isObfuscatedExistingUser_detectsEmptyIdentitiesWithoutToken() {
        assertTrue(AuthCallbackParser.isObfuscatedExistingUser(hasAccessToken = false, identitiesCount = 0))
        assertFalse(AuthCallbackParser.isObfuscatedExistingUser(hasAccessToken = false, identitiesCount = 1))
        assertFalse(AuthCallbackParser.isObfuscatedExistingUser(hasAccessToken = false, identitiesCount = null))
        assertFalse(AuthCallbackParser.isObfuscatedExistingUser(hasAccessToken = true, identitiesCount = 0))
    }

    @Test
    fun looksLikeUrl_distinguishesUrlsFromOtpCodes() {
        assertTrue(AuthCallbackParser.looksLikeUrl("mymanga://auth-callback#access_token=abc"))
        assertTrue(AuthCallbackParser.looksLikeUrl("https://ijgotsdyqtmijmikniif.supabase.co/auth/v1/verify?token=x"))
        assertFalse(AuthCallbackParser.looksLikeUrl("123456"))
        assertFalse(AuthCallbackParser.looksLikeUrl("١٢٣٤٥٦"))
    }
}
