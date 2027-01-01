package com.example

import com.example.core.ChapterOrdering
import com.example.data.local.ChapterEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterOrderingTest {

    private fun chapter(
        id: String,
        number: Double,
        language: String = "ar",
        pagesCount: Int = 18,
        publishedAt: Long = 1_000L,
        approvalStatus: String = "approved"
    ) = ChapterEntity(
        id = id,
        mangaId = "m1",
        chapterNumber = number,
        title = "Title $number",
        language = language,
        pagesCount = pagesCount,
        approvalStatus = approvalStatus,
        publishedAt = publishedAt
    )

    @Test
    fun parseChapterNumber_handlesDecimalsPrefixesAndBlank() {
        assertEquals(1.0, ChapterOrdering.parseChapterNumber("1"), 0.0001)
        assertEquals(7.5, ChapterOrdering.parseChapterNumber("7.5"), 0.0001)
        assertEquals(12.0, ChapterOrdering.parseChapterNumber("Ch. 12"), 0.0001)
        assertEquals(70.0, ChapterOrdering.parseChapterNumber("  70  "), 0.0001)
        assertEquals(0.0, ChapterOrdering.parseChapterNumber(null), 0.0001)
        assertEquals(0.0, ChapterOrdering.parseChapterNumber(""), 0.0001)
    }

    @Test
    fun formatNumber_stripsTrailingZeroOnlyWhenInteger() {
        assertEquals("1", ChapterOrdering.formatNumber(1.0))
        assertEquals("70", ChapterOrdering.formatNumber(70.0))
        assertEquals("7.5", ChapterOrdering.formatNumber(7.5))
    }

    @Test
    fun normalizeAndSort_ordersNumericallyWithoutLexicographicalJumps() {
        val mixed = listOf(
            chapter("c73", 73.0),
            chapter("c7", 7.0),
            chapter("c70", 70.0),
            chapter("c1", 1.0),
            chapter("c10", 10.0),
            chapter("c2", 2.0),
            chapter("c71", 71.0)
        )

        val asc = ChapterOrdering.normalizeAndSort(mixed, ascending = true)
        assertEquals(listOf(1.0, 2.0, 7.0, 10.0, 70.0, 71.0, 73.0), asc.map { it.chapterNumber })

        val desc = ChapterOrdering.normalizeAndSort(mixed, ascending = false)
        assertEquals(listOf(73.0, 71.0, 70.0, 10.0, 7.0, 2.0, 1.0), desc.map { it.chapterNumber })
    }

    @Test
    fun normalizeAndSort_deduplicatesByPreferredLanguageThenPagesCount() {
        val duplicates = listOf(
            chapter("c1_en", 1.0, language = "en", pagesCount = 24),
            chapter("c1_ar_short", 1.0, language = "ar", pagesCount = 16),
            chapter("c1_ar_full", 1.0, language = "ar", pagesCount = 20),
            chapter("c2_pending", 2.0, language = "ar", approvalStatus = "pending")
        )

        val resultAr = ChapterOrdering.normalizeAndSort(duplicates, preferredLanguage = "ar", ascending = true)
        assertEquals(1, resultAr.size)
        assertEquals("c1_ar_full", resultAr.first().id)

        val resultEn = ChapterOrdering.normalizeAndSort(duplicates, preferredLanguage = "en", ascending = true)
        assertEquals("c1_en", resultEn.first().id)
    }

    @Test
    fun resolveReadingSequence_locksToAnchorLanguageAndGuaranteesAnchorPresent() {
        val mixed = listOf(
            chapter("ar1", 1.0, language = "ar", pagesCount = 10),
            chapter("ar1_dup", 1.0, language = "ar", pagesCount = 20),
            chapter("en7", 7.0, language = "en", pagesCount = 20),
            chapter("ar2", 2.0, language = "ar", pagesCount = 18),
            chapter("en2", 2.0, language = "en", pagesCount = 18)
        )

        val seq = ChapterOrdering.resolveReadingSequence(mixed, anchorChapterId = "ar1")
        assertEquals(listOf("ar1", "ar2"), seq.map { it.id })
        assertTrue(seq.all { it.language == "ar" })
    }

    @Test
    fun effectiveCount_prefersPositiveLiveCountOverStaleZero() {
        assertEquals(42, ChapterOrdering.effectiveCount(0, mapOf("m1" to 42), "m1"))
        assertEquals(42, ChapterOrdering.effectiveCount(5, mapOf("m1" to 42), "m1"))
        assertEquals(8, ChapterOrdering.effectiveCount(8, emptyMap(), "m1"))
        assertEquals(0, ChapterOrdering.effectiveCount(-2, emptyMap(), "m1"))
    }
}
