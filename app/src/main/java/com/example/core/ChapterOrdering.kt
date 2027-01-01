package com.example.core

import com.example.data.local.ChapterEntity
import kotlin.math.abs

/**
 * Single source of truth for chapter numbering, deduplication, and ordering across
 * MangaDetailScreen, ReaderScreen, Home/Library cards, and MangaRepository.
 */
object ChapterOrdering {

    private const val EPSILON = 1e-4

    /**
     * Parses a raw chapter string (e.g. "1", "7.5", "Ch. 12") into a stable Double.
     * Falls back to 0.0 for oneshots/unnumbered chapters.
     */
    fun parseChapterNumber(raw: String?): Double {
        if (raw.isNullOrBlank()) return 0.0
        val trimmed = raw.trim()
        trimmed.toDoubleOrNull()?.let { if (it.isFinite() && it >= 0.0) return it }
        val match = Regex("[0-9]+(?:\\.[0-9]+)?").find(trimmed)
        return match?.value?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    }

    /**
     * Formats chapter numbers cleanly without trailing `.0` (e.g. 1.0 -> "1", 7.5 -> "7.5").
     */
    fun formatNumber(value: Double): String {
        if (!value.isFinite()) return "0"
        return if (abs(value - value.toLong().toDouble()) < EPSILON) {
            value.toLong().toString()
        } else {
            value.toString().trimEnd('0').trimEnd('.')
        }
    }

    /**
     * Deduplicates identical chapter numbers (keeping the best single release per number)
     * and returns a strictly numerically ordered list.
     *
     * Preference order for duplicate chapter numbers:
     * 1. Exact match with [preferredLanguage] (e.g. "ar" or anchor chapter's language)
     * 2. Higher [ChapterEntity.pagesCount]
     * 3. More recent [ChapterEntity.publishedAt]
     * 4. Lexicographically stable [ChapterEntity.id]
     */
    fun normalizeAndSort(
        chapters: List<ChapterEntity>,
        preferredLanguage: String = "ar",
        ascending: Boolean = true,
        strictLanguage: String? = null
    ): List<ChapterEntity> {
        val pref = preferredLanguage.trim().lowercase()
        val strict = strictLanguage?.trim()?.lowercase()?.takeIf { it.isNotBlank() }

        val filtered = chapters.filter { ch ->
            ch.chapterNumber.isFinite() &&
                ch.approvalStatus.equals("approved", ignoreCase = true) &&
                (strict == null || ch.language.trim().lowercase() == strict)
        }

        val grouped = filtered.groupBy { chapterKey(it.chapterNumber) }
        val bestPerNumber = grouped.values.map { group ->
            group.sortedWith(
                compareByDescending<ChapterEntity> { it.language.trim().lowercase() == pref }
                    .thenByDescending { it.pagesCount }
                    .thenByDescending { it.publishedAt }
                    .thenBy { it.id }
            ).first()
        }

        val comparator = compareBy<ChapterEntity> { if (it.chapterNumber.isFinite()) it.chapterNumber else 0.0 }
            .thenByDescending { it.language.trim().lowercase() == pref }
            .thenBy { it.id }

        return if (ascending) {
            bestPerNumber.sortedWith(comparator)
        } else {
            bestPerNumber.sortedWith(comparator.reversed())
        }
    }

    /**
     * Builds the strictly ascending reading sequence anchored to [anchorChapterId].
     * Ensures the reader never jumps unexpectedly between duplicate releases of different
     * languages (e.g. Arabic Ch.1 -> English Ch.7 -> Arabic Ch.70).
     */
    fun resolveReadingSequence(
        allChapters: List<ChapterEntity>,
        anchorChapterId: String,
        preferredLanguage: String = "ar"
    ): List<ChapterEntity> {
        if (allChapters.isEmpty()) return emptyList()
        val anchor = allChapters.firstOrNull { it.id == anchorChapterId }
        val anchorLang = anchor?.language?.trim()?.lowercase()?.takeIf { it.isNotBlank() }

        // If the manga has multiple releases in the anchor chapter's language, stay consistent in it;
        // otherwise keep the best normalized release per chapter number across languages.
        val sameLangCount = if (anchorLang != null) {
            allChapters.count { it.language.trim().lowercase() == anchorLang }
        } else 0

        val effectiveList = if (anchorLang != null && sameLangCount >= 2) {
            val langSeq = normalizeAndSort(
                chapters = allChapters,
                preferredLanguage = anchorLang,
                ascending = true,
                strictLanguage = anchorLang
            )
            // Always guarantee the anchor chapter itself is present even if another dup had more pages
            if (anchor != null && langSeq.none { it.id == anchor.id }) {
                (langSeq.filterNot { chapterKey(it.chapterNumber) == chapterKey(anchor.chapterNumber) } + anchor)
                    .sortedWith(compareBy<ChapterEntity> { it.chapterNumber }.thenBy { it.id })
            } else {
                langSeq
            }
        } else {
            val mixed = normalizeAndSort(
                chapters = allChapters,
                preferredLanguage = anchorLang ?: preferredLanguage,
                ascending = true
            )
            if (anchor != null && mixed.none { it.id == anchor.id }) {
                (mixed.filterNot { chapterKey(it.chapterNumber) == chapterKey(anchor.chapterNumber) } + anchor)
                    .sortedWith(compareBy<ChapterEntity> { it.chapterNumber }.thenBy { it.id })
            } else {
                mixed
            }
        }

        return effectiveList
    }

    /**
     * Resolves the accurate display chapter count for a manga card or detail pill.
     */
    fun effectiveCount(mangaCountField: Int, liveCounts: Map<String, Int>, mangaId: String): Int {
        val live = liveCounts[mangaId] ?: 0
        return if (live > 0) live else mangaCountField.coerceAtLeast(0)
    }

    private fun chapterKey(number: Double): Long =
        if (number.isFinite()) Math.round(number * 100.0) else 0L
}
