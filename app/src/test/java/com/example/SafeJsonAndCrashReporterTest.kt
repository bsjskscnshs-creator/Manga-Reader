package com.example

import com.example.core.ChapterOrdering
import com.example.core.CrashReporter
import com.example.core.SafeJson
import com.example.data.local.ChapterEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SafeJsonAndCrashReporterTest {

    @Test
    fun safeJson_handlesLiteralNullAndMissingFields() {
        val obj = JSONObject(
            """
            {
              "id": "m-1",
              "title": "Chainsaw Man",
              "cover_url": null,
              "banner_url": "null",
              "source_id": "   ",
              "external_id": null,
              "chapter_number": null,
              "rating_avg": null,
              "views_count": "42",
              "is_featured": "true"
            }
            """.trimIndent()
        )

        assertEquals("m-1", SafeJson.string(obj, "id"))
        assertEquals("", SafeJson.string(obj, "cover_url"))
        assertEquals("", SafeJson.string(obj, "banner_url"))
        assertNull(SafeJson.nullableString(obj, "source_id"))
        assertNull(SafeJson.nullableString(obj, "external_id"))
        assertEquals(1.0, SafeJson.double(obj, "chapter_number", 1.0), 0.0001)
        assertEquals(0f, SafeJson.float(obj, "rating_avg", 0f), 0.0001f)
        assertEquals(42L, SafeJson.long(obj, "views_count", 0L))
        assertTrue(SafeJson.bool(obj, "is_featured", false))
    }

    @Test
    fun safeJson_safeImageUrlRejectsInvalidAndNullSchemes() {
        assertEquals("", SafeJson.safeImageUrl(null))
        assertEquals("", SafeJson.safeImageUrl("null"))
        assertEquals("", SafeJson.safeImageUrl("javascript:alert(1)"))
        assertEquals("https://uploads.mangadex.org/covers/x/y.jpg", SafeJson.safeImageUrl("https://uploads.mangadex.org/covers/x/y.jpg"))
    }

    @Test
    fun chapterOrdering_ignoresNaNAndInfinitySafely() {
        val chapters = listOf(
            ChapterEntity(id = "bad-nan", mangaId = "m1", chapterNumber = Double.NaN, approvalStatus = "approved"),
            ChapterEntity(id = "bad-inf", mangaId = "m1", chapterNumber = Double.POSITIVE_INFINITY, approvalStatus = "approved"),
            ChapterEntity(id = "good-1", mangaId = "m1", chapterNumber = 1.0, approvalStatus = "approved"),
            ChapterEntity(id = "good-2", mangaId = "m1", chapterNumber = 2.0, approvalStatus = "approved")
        )
        val sorted = ChapterOrdering.normalizeAndSort(chapters, ascending = true)
        assertEquals(listOf("good-1", "good-2"), sorted.map { it.id })
        assertEquals("0", ChapterOrdering.formatNumber(Double.NaN))
    }

    @Test
    fun crashReporter_sanitizesSecretsAndTokens() {
        val raw = "Failed calling Bearer eyJhbGciOiJIUzI1NiJ9.abcdef123456.xyz987 with sb_publishable_secretKey123 and apikey=abc123"
        val clean = CrashReporter.sanitize(raw)
        assertFalse(clean.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(clean.contains("sb_publishable_secretKey123"))
        assertFalse(clean.contains("apikey=abc123"))
        assertTrue(clean.contains("[REDACTED]"))
    }
}
