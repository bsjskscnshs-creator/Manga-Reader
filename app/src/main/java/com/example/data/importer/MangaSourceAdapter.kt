package com.example.data.importer

import com.example.data.local.PendingContentEntity
import com.example.data.local.SourceEntity

/**
 * Explicitly distinguishes sources that can fetch real readable chapter pages
 * from metadata/indexing-only catalog sources.
 */
enum class SourceCapability(val labelAr: String, val labelEn: String, val labelFr: String) {
    CHAPTERS_AND_PAGES(
        labelAr = "فصول وصفحات",
        labelEn = "Chapters + Pages",
        labelFr = "Chapitres + Pages"
    ),
    METADATA_ONLY(
        labelAr = "بيانات وفهرسة فقط",
        labelEn = "Metadata Only",
        labelFr = "Métadonnées uniquement"
    )
}

enum class SourceOriginFilter(
    val code: String?,
    val jikanType: String?,
    val anilistCountry: String?,
    val mdxLanguages: List<String>
) {
    ALL(code = null, jikanType = null, anilistCountry = null, mdxLanguages = emptyList()),
    MANGA_JP(code = "ja", jikanType = "manga", anilistCountry = "JP", mdxLanguages = listOf("ja")),
    MANHWA_KR(code = "ko", jikanType = "manhwa", anilistCountry = "KR", mdxLanguages = listOf("ko")),
    MANHUA_CN(code = "zh", jikanType = "manhua", anilistCountry = "CN", mdxLanguages = listOf("zh", "zh-hk"));

    companion object {
        fun fromOriginalLanguages(languages: List<String>): SourceOriginFilter {
            val lower = languages.map { it.trim().lowercase() }
            return when {
                lower.any { it.startsWith("zh") } -> MANHUA_CN
                lower.contains("ko") -> MANHWA_KR
                lower.contains("ja") -> MANGA_JP
                else -> ALL
            }
        }
    }
}

data class UnifiedImportQuery(
    val query: String = "",
    val origin: SourceOriginFilter = SourceOriginFilter.ALL,
    val tagIds: List<String> = emptyList(),
    val statuses: List<String> = emptyList(),
    val sort: String = "followedCount",
    val limit: Int = 20,
    val offset: Int = 0,
    val arabicOnly: Boolean = false
)

data class UnifiedImportResult(
    val items: List<PendingContentEntity>,
    val totalAvailable: Int = 0,
    val errorMessage: String? = null,
    val usedFallbackSource: String? = null,
    val fallbackNotice: String? = null
)

/**
 * Unified contract implemented by every external manga/metadata source adapter.
 */
interface MangaSourceAdapter {
    val sourceId: String
    val adapterType: String
    val displayName: String
    val capability: SourceCapability
    val attributionNote: String

    suspend fun search(
        source: SourceEntity,
        jobId: String,
        query: UnifiedImportQuery
    ): UnifiedImportResult
}
