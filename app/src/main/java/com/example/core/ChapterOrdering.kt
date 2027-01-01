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
     * Summary of chapter sequence coverage and missing Arabic gaps for a work.
     */
    data class ChapterGapSummary(
        val minChapter: Double = 0.0,
        val maxChapter: Double = 0.0,
        val uniqueChaptersCount: Int = 0,
        val arabicCount: Int = 0,
        val nonArabicCount: Int = 0,
        val firstArabicChapter: Double? = null,
        val missingArabicCount: Int = 0,
        val missingIntegerCount: Int = 0,
        val missingRanges: List<String> = emptyList(),
        val missingArabicRanges: List<String> = emptyList()
    )

    /**
     * Computes numeric range, Arabic vs non-Arabic coverage, and exact missing chapter gap ranges
     * (e.g. Kimetsu no Yaiba having Arabic from 118+ while missing 1-117, or mid-series gaps 126-129).
     * Never treats [min_existing .. max_existing] as complete.
     */
    fun analyzeGaps(chapters: List<ChapterEntity>): ChapterGapSummary {
        val approved = chapters.filter {
            it.chapterNumber.isFinite() && it.approvalStatus.equals("approved", ignoreCase = true)
        }
        if (approved.isEmpty()) return ChapterGapSummary()

        val allKeys = approved.map { chapterKey(it.chapterNumber) }.toSet()
        val arabicKeys = approved
            .filter { it.language.trim().lowercase() == "ar" }
            .map { chapterKey(it.chapterNumber) }
            .toSet()
        val nonArabicKeys = approved
            .filter { it.language.trim().lowercase() != "ar" }
            .map { chapterKey(it.chapterNumber) }
            .toSet()

        val arabicNums = approved
            .filter { it.language.trim().lowercase() == "ar" }
            .map { it.chapterNumber }
            .sorted()

        val allNums = approved.map { it.chapterNumber }.sorted()
        val minCh = allNums.first()
        val maxCh = allNums.last()
        val maxInt = maxCh.toInt().coerceAtMost(5000)

        val integerPresent = approved.map { it.chapterNumber.toInt() }.filter { it >= 1 }.toSet()
        val missingInts = if (maxInt >= 1) (1..maxInt).filter { it !in integerPresent } else emptyList()
        val missingRanges = compressToRanges(missingInts)

        val arabicIntPresent = approved
            .filter { it.language.trim().lowercase() == "ar" }
            .map { it.chapterNumber.toInt() }
            .filter { it >= 1 }
            .toSet()
        val missingArInts = if (maxInt >= 1) (1..maxInt).filter { it !in arabicIntPresent } else emptyList()
        val missingArabicRanges = compressToRanges(missingArInts)

        return ChapterGapSummary(
            minChapter = minCh,
            maxChapter = maxCh,
            uniqueChaptersCount = allKeys.size,
            arabicCount = arabicKeys.size,
            nonArabicCount = nonArabicKeys.size,
            firstArabicChapter = arabicNums.firstOrNull(),
            missingArabicCount = (nonArabicKeys - arabicKeys).size,
            missingIntegerCount = missingInts.size,
            missingRanges = missingRanges,
            missingArabicRanges = missingArabicRanges
        )
    }

    private fun compressToRanges(sortedMissing: List<Int>): List<String> {
        if (sortedMissing.isEmpty()) return emptyList()
        val ranges = mutableListOf<String>()
        var start = sortedMissing.first()
        var prev = start
        for (i in 1 until sortedMissing.size) {
            val cur = sortedMissing[i]
            if (cur == prev + 1) {
                prev = cur
            } else {
                ranges.add(if (start == prev) "$start" else "$start-$prev")
                start = cur
                prev = cur
            }
        }
        ranges.add(if (start == prev) "$start" else "$start-$prev")
        return ranges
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
