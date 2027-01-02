package com.example.data.importer

import com.example.core.ChapterOrdering
import com.example.core.UrlSecurityValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

data class MangaDexTag(
    val id: String,
    val nameEn: String,
    val group: String
)

data class MangaDexMangaDto(
    val externalId: String,
    val title: String,
    val altTitles: List<String>,
    val description: String,
    val coverUrl: String,
    val bannerUrl: String,
    val author: String,
    val artist: String,
    val tags: List<String>,
    val status: String,
    val originalLanguage: String,
    val originCountry: String,
    val year: Int?,
    val hasArabicTitle: Boolean = false,
    val hasArabicDescription: Boolean = false
)

data class MangaDexSearchResult(
    val items: List<MangaDexMangaDto>,
    val total: Int,
    val offset: Int,
    val limit: Int
)

data class MangaDexChapterDto(
    val externalId: String,
    val chapterNumber: Double,
    val title: String,
    val language: String,
    val pagesCount: Int,
    val externalUrl: String,
    val publishedAt: Long,
    val scanlationGroup: String = ""
)

data class MangaDexFeedResult(
    val chapters: List<MangaDexChapterDto>,
    val totalAvailable: Int,
    val pagesWalked: Int,
    val externalOnlySkipped: Int,
    val emptyPagesSkipped: Int,
    val usedLanguageFallback: Boolean = false,
    val partialError: String? = null,
    val arabicCount: Int = 0,
    val fallbackFilledCount: Int = 0,
    val firstChapterNumber: Double? = null,
    val lastChapterNumber: Double? = null
)

class MangaDexHttpException(
    val httpCode: Int,
    val rawMessage: String,
    val diagnosticAr: String
) : IllegalStateException(diagnosticAr)

data class MangaDexAtHomeResult(
    val baseUrl: String,
    val hash: String,
    val dataUrls: List<String>,
    val dataSaverUrls: List<String>
)

/**
 * Official public MangaDex API v5 client.
 * - No API key required.
 * - Supports Arabic + English feeds with automatic English fallback.
 * - Full sequential pagination from chapter 1 to latest, supporting decimals (e.g. 10.5).
 */
class MangaDexClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val resolveHostCheck: Boolean = true,
    private val minRequestIntervalMs: Long = 220L
) {
    @Volatile
    private var lastRequestAtMs: Long = 0L

    suspend fun fetchTags(): Result<List<MangaDexTag>> = withContext(Dispatchers.IO) {
        executeGetJson("$API_BASE_URL/manga/tag").map { raw ->
            parseTagsResponse(raw)
        }
    }

    suspend fun searchManga(
        query: String = "",
        originalLanguages: List<String> = emptyList(),
        includedTagIds: List<String> = emptyList(),
        statuses: List<String> = emptyList(),
        sort: String = "followedCount",
        limit: Int = 20,
        offset: Int = 0,
        availableTranslatedLanguages: List<String> = listOf("ar", "en")
    ): Result<MangaDexSearchResult> = withContext(Dispatchers.IO) {
        val base = "$API_BASE_URL/manga".toHttpUrlOrNull()
            ?: return@withContext Result.failure(IllegalArgumentException("Malformed MangaDex URL"))
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val builder = base.newBuilder()
            .addQueryParameter("limit", safeLimit.toString())
            .addQueryParameter("offset", safeOffset.toString())
            .addQueryParameter("includes[]", "cover_art")
            .addQueryParameter("includes[]", "author")
            .addQueryParameter("includes[]", "artist")
            .addQueryParameter("contentRating[]", "safe")
            .addQueryParameter("contentRating[]", "suggestive")
            .addQueryParameter("hasAvailableChapters", "true")

        val orderKey = when (sort) {
            "latestUploadedChapter", "latest" -> "order[latestUploadedChapter]"
            "rating" -> "order[rating]"
            "createdAt" -> "order[createdAt]"
            else -> "order[followedCount]"
        }
        builder.addQueryParameter(orderKey, "desc")

        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            builder.addQueryParameter("title", trimmed)
        }
        originalLanguages.map { it.trim().lowercase() }.filter { it.isNotBlank() }.forEach { lang ->
            builder.addQueryParameter("originalLanguage[]", lang)
        }
        availableTranslatedLanguages.map { it.trim().lowercase() }.filter { it.isNotBlank() }.forEach { lang ->
            builder.addQueryParameter("availableTranslatedLanguage[]", lang)
        }
        includedTagIds.map { it.trim() }.filter { it.isNotBlank() }.forEach { tagId ->
            builder.addQueryParameter("includedTags[]", tagId)
        }
        statuses.map { it.trim().lowercase() }.filter { it in setOf("ongoing", "completed", "hiatus", "cancelled") }.forEach { st ->
            builder.addQueryParameter("status[]", st)
        }

        executeGetJson(builder.build().toString()).map { raw ->
            parseMangaSearchResponse(raw)
        }
    }

    suspend fun fetchChapters(
        mangaExternalId: String,
        translatedLanguages: List<String> = listOf("ar", "en"),
        limit: Int = 100,
        offset: Int = 0,
        arabicOnly: Boolean = false,
        orderAsc: Boolean = true
    ): Result<List<MangaDexChapterDto>> = withContext(Dispatchers.IO) {
        val cleanId = mangaExternalId.trim()
        if (cleanId.isBlank()) return@withContext Result.failure(IllegalArgumentException("Empty MangaDex ID"))
        val base = "$API_BASE_URL/manga/$cleanId/feed".toHttpUrlOrNull()
            ?: return@withContext Result.failure(IllegalArgumentException("Malformed MangaDex feed URL"))
        val effectiveLanguages = if (arabicOnly) listOf("ar") else translatedLanguages.ifEmpty { listOf("ar", "en") }
        val builder = base.newBuilder()
            .addQueryParameter("limit", limit.coerceIn(1, 100).toString())
            .addQueryParameter("offset", offset.coerceAtLeast(0).toString())
            .addQueryParameter("order[chapter]", if (orderAsc) "asc" else "desc")
            .addQueryParameter("includes[]", "scanlation_group")
            .addQueryParameter("contentRating[]", "safe")
            .addQueryParameter("contentRating[]", "suggestive")
            .addQueryParameter("includeEmptyPages", "0")
            .addQueryParameter("includeExternalUrl", "0")

        effectiveLanguages.map { it.trim().lowercase() }.filter { it.isNotBlank() }.forEach { lang ->
            builder.addQueryParameter("translatedLanguage[]", lang)
        }

        executeGetJson(builder.build().toString()).map { raw ->
            val parsed = parseChaptersFeedResponse(raw)
            if (arabicOnly) parsed.filter { it.language.equals("ar", ignoreCase = true) } else parsed
        }
    }

    suspend fun fetchAllChaptersDetailed(
        mangaExternalId: String,
        translatedLanguages: List<String> = listOf("ar", "en"),
        arabicOnly: Boolean = false,
        allowEnglishFallback: Boolean = true,
        maxChapters: Int = 5000
    ): Result<MangaDexFeedResult> = withContext(Dispatchers.IO) {
        val cleanId = mangaExternalId.trim()
        if (cleanId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("معرّف العمل على MangaDex فارغ (external_id missing)."))
        }
        val primaryLangs = if (arabicOnly) listOf("ar") else translatedLanguages.ifEmpty { listOf("ar", "en") }
        val primaryRes = paginateFeed(cleanId, primaryLangs, maxChapters)
        if (primaryRes.isFailure) return@withContext primaryRes

        val primary = primaryRes.getOrThrow()
        val filteredPrimary = if (arabicOnly) {
            primary.copy(
                chapters = primary.chapters.filter { it.language.equals("ar", ignoreCase = true) },
                arabicCount = primary.chapters.count { it.language.equals("ar", ignoreCase = true) }
            )
        } else {
            primary
        }

        if (!arabicOnly && allowEnglishFallback && filteredPrimary.chapters.isEmpty()) {
            val enRes = paginateFeed(cleanId, listOf("en"), maxChapters)
            if (enRes.isSuccess) {
                val enFeed = enRes.getOrThrow()
                if (enFeed.chapters.isNotEmpty()) {
                    return@withContext Result.success(enFeed.copy(usedLanguageFallback = true))
                }
            }
        }
        Result.success(filteredPrimary)
    }

    /**
     * Fetches Arabic chapters first and fills missing chapters from English when [allowEnglishFallback] is true.
     */
    suspend fun backfillChaptersDetailed(
        mangaExternalId: String,
        maxChapters: Int = 5000,
        allowEnglishFallback: Boolean = true
    ): Result<MangaDexFeedResult> = withContext(Dispatchers.IO) {
        val cleanId = mangaExternalId.trim()
        if (cleanId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("معرّف العمل على MangaDex فارغ (external_id missing)."))
        }
        val arRes = paginateFeed(cleanId, listOf("ar"), maxChapters)
        if (!allowEnglishFallback) {
            return@withContext arRes.map { feed ->
                val arOnly = feed.chapters.filter { it.language.equals("ar", ignoreCase = true) }
                feed.copy(
                    chapters = arOnly,
                    usedLanguageFallback = false,
                    arabicCount = arOnly.size,
                    fallbackFilledCount = 0,
                    firstChapterNumber = arOnly.firstOrNull()?.chapterNumber,
                    lastChapterNumber = arOnly.lastOrNull()?.chapterNumber
                )
            }
        }

        val enRes = paginateFeed(cleanId, listOf("en"), maxChapters)
        if (arRes.isFailure && enRes.isFailure) {
            return@withContext Result.failure(
                enRes.exceptionOrNull() ?: arRes.exceptionOrNull() ?: IllegalStateException("فشل جلب الفصول من MangaDex")
            )
        }
        val arFeed = arRes.getOrNull()
        val enFeed = enRes.getOrNull()
        val arChapters = arFeed?.chapters.orEmpty().filter { it.language.equals("ar", ignoreCase = true) }
        val enChapters = enFeed?.chapters.orEmpty()

        val arKeys = arChapters.map { chapterKey(it.chapterNumber) }.toSet()
        val enMissing = enChapters.filter { chapterKey(it.chapterNumber) !in arKeys }

        val combined = (arChapters + enMissing)
            .groupBy { "${chapterKey(it.chapterNumber)}_${it.language.trim().lowercase()}" }
            .values
            .map { group -> group.maxBy { it.pagesCount } }
            .sortedWith(
                compareBy<MangaDexChapterDto> { it.chapterNumber }
                    .thenBy { if (it.language.trim().lowercase() == "ar") 0 else 1 }
                    .thenBy { it.externalId }
            )

        val warnings = buildList {
            arRes.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }?.let { add("ar: $it") }
            enRes.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }?.let { add("en: $it") }
            arFeed?.partialError?.takeIf { it.isNotBlank() }?.let { add("ar: $it") }
            enFeed?.partialError?.takeIf { it.isNotBlank() }?.let { add("en: $it") }
        }

        Result.success(
            MangaDexFeedResult(
                chapters = combined,
                totalAvailable = (arFeed?.totalAvailable ?: 0) + (enFeed?.totalAvailable ?: 0),
                pagesWalked = (arFeed?.pagesWalked ?: 0) + (enFeed?.pagesWalked ?: 0),
                externalOnlySkipped = (arFeed?.externalOnlySkipped ?: 0) + (enFeed?.externalOnlySkipped ?: 0),
                emptyPagesSkipped = (arFeed?.emptyPagesSkipped ?: 0) + (enFeed?.emptyPagesSkipped ?: 0),
                usedLanguageFallback = enMissing.isNotEmpty(),
                partialError = warnings.joinToString(" | ").ifBlank { null },
                arabicCount = arChapters.size,
                fallbackFilledCount = enMissing.size,
                firstChapterNumber = combined.firstOrNull()?.chapterNumber,
                lastChapterNumber = combined.lastOrNull()?.chapterNumber
            )
        )
    }

    private suspend fun paginateFeed(
        cleanId: String,
        languages: List<String>,
        maxChapters: Int
    ): Result<MangaDexFeedResult> {
        val pageSize = 100
        val cappedMax = maxChapters.coerceIn(100, 5000)
        val maxPages = (cappedMax + pageSize - 1) / pageSize
        val collected = mutableListOf<MangaDexChapterDto>()
        var offset = 0
        var totalRemote = 0
        var pagesWalked = 0
        var externalOnlySkipped = 0
        var emptyPagesSkipped = 0
        var lastError: Throwable? = null
        val failedOffsets = mutableListOf<Int>()
        var consecutiveFailures = 0

        for (page in 0 until maxPages) {
            val base = "$API_BASE_URL/manga/$cleanId/feed".toHttpUrlOrNull()
                ?: return Result.failure(IllegalArgumentException("Malformed MangaDex feed URL"))
            val builder = base.newBuilder()
                .addQueryParameter("limit", pageSize.toString())
                .addQueryParameter("offset", offset.toString())
                .addQueryParameter("order[chapter]", "asc")
                .addQueryParameter("includes[]", "scanlation_group")
                .addQueryParameter("contentRating[]", "safe")
                .addQueryParameter("contentRating[]", "suggestive")
                .addQueryParameter("includeEmptyPages", "0")
                .addQueryParameter("includeExternalUrl", "0")
            languages.map { it.trim().lowercase() }.filter { it.isNotBlank() }.forEach { lang ->
                builder.addQueryParameter("translatedLanguage[]", lang)
            }
            val url = builder.build().toString()
            var res = executeGetJson(url)
            var retries = 0
            while (res.isFailure && retries < 3) {
                retries++
                val isRateLimited = (res.exceptionOrNull() as? MangaDexHttpException)?.httpCode == 429
                val waitMs = when {
                    isRateLimited && retries == 1 -> 1200L
                    isRateLimited && retries == 2 -> 2500L
                    isRateLimited -> 4200L
                    retries == 1 -> 600L
                    retries == 2 -> 1400L
                    else -> 2500L
                }
                delay(waitMs)
                res = executeGetJson(url)
            }
            if (res.isFailure) {
                lastError = res.exceptionOrNull()
                failedOffsets.add(offset)
                consecutiveFailures++
                offset += pageSize
                if (totalRemote > 0 && offset < totalRemote && consecutiveFailures < 3) {
                    continue
                }
                break
            }
            consecutiveFailures = 0
            pagesWalked++
            val raw = res.getOrThrow()
            val stats = parseChaptersFeedPageWithStats(raw)
            if (stats.total > 0) totalRemote = stats.total
            externalOnlySkipped += stats.externalOnlySkipped
            emptyPagesSkipped += stats.emptyPagesSkipped
            collected.addAll(stats.chapters)
            offset += pageSize
            if (stats.rawDataCount == 0) break
            if (totalRemote > 0 && offset >= totalRemote) break
            if (totalRemote == 0 && stats.rawDataCount < pageSize) break
        }

        if (collected.isEmpty() && lastError != null) {
            return Result.failure(lastError)
        }
        val deduplicated = collected
            .groupBy { "${chapterKey(it.chapterNumber)}_${it.language.trim().lowercase()}" }
            .values
            .map { group -> group.maxBy { it.pagesCount } }
            .sortedWith(
                compareBy<MangaDexChapterDto> { it.chapterNumber }
                    .thenBy { if (it.language.trim().lowercase() == "ar") 0 else 1 }
                    .thenBy { it.externalId }
            )
        val arCount = deduplicated.count { it.language.trim().lowercase() == "ar" }
        val warning = if (failedOffsets.isNotEmpty() && lastError != null) {
            "توقف الترقيم عند offset=${failedOffsets.first()}: ${lastError.message.orEmpty()}"
        } else {
            lastError?.message
        }
        return Result.success(
            MangaDexFeedResult(
                chapters = deduplicated,
                totalAvailable = totalRemote.coerceAtLeast(deduplicated.size),
                pagesWalked = pagesWalked,
                externalOnlySkipped = externalOnlySkipped,
                emptyPagesSkipped = emptyPagesSkipped,
                usedLanguageFallback = false,
                partialError = warning,
                arabicCount = arCount,
                fallbackFilledCount = 0,
                firstChapterNumber = deduplicated.firstOrNull()?.chapterNumber,
                lastChapterNumber = deduplicated.lastOrNull()?.chapterNumber
            )
        )
    }

    suspend fun fetchAllChapters(
        mangaExternalId: String,
        translatedLanguages: List<String> = listOf("ar", "en"),
        arabicOnly: Boolean = false,
        maxChapters: Int = 5000
    ): Result<List<MangaDexChapterDto>> = fetchAllChaptersDetailed(
        mangaExternalId = mangaExternalId,
        translatedLanguages = translatedLanguages,
        arabicOnly = arabicOnly,
        allowEnglishFallback = true,
        maxChapters = maxChapters
    ).map { it.chapters }

    suspend fun fetchChapterPages(
        chapterExternalId: String,
        preferDataSaver: Boolean = true
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        val cleanId = chapterExternalId.trim()
        if (cleanId.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("معرّف الفصل على MangaDex فارغ (external_id missing).")
            )
        }
        executeGetJson("$API_BASE_URL/at-home/server/$cleanId").mapCatching { raw ->
            val result = parseAtHomeResponse(raw)
            val chosen = if (preferDataSaver) {
                result.dataSaverUrls.ifEmpty { result.dataUrls }
            } else {
                result.dataUrls.ifEmpty { result.dataSaverUrls }
            }
            if (chosen.isEmpty()) {
                throw IllegalStateException(
                    "استجاب خادم MangaDex @Home بدون صور (empty pages / 0 images) للفصل: $cleanId."
                )
            }
            chosen
        }
    }

    private suspend fun executeGetJson(url: String): Result<String> {
        val safe = if (resolveHostCheck) {
            UrlSecurityValidator.isResolvedHostSafe(url)
        } else {
            UrlSecurityValidator.isSafeHttpsUrl(url)
        }
        if (!safe) {
            return Result.failure(SecurityException("Blocked unsafe URL (must be public HTTPS)"))
        }

        var attempt = 0
        var lastError: Throwable? = null
        while (attempt < MAX_RETRIES) {
            attempt++
            throttle()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()
            try {
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        return Result.success(body)
                    }
                    val retryable = resp.code == 429 || resp.code in 500..504
                    if (retryable && attempt < MAX_RETRIES) {
                        val retryAfterSec = resp.header("Retry-After")?.toLongOrNull() ?: 0L
                        val waitMs = if (retryAfterSec > 0) {
                            (retryAfterSec * 1000L).coerceIn(500L, 5000L)
                        } else {
                            (attempt * 700L).coerceAtMost(3000L)
                        }
                        delay(waitMs)
                    } else {
                        val rawMsg = resp.message.ifBlank { "Request failed" }
                        return Result.failure(
                            MangaDexHttpException(
                                httpCode = resp.code,
                                rawMessage = rawMsg,
                                diagnosticAr = formatHttpErrorAr(resp.code, rawMsg)
                            )
                        )
                    }
                }
            } catch (t: Throwable) {
                lastError = t
                if (attempt < MAX_RETRIES) {
                    delay(attempt * 500L)
                }
            }
        }
        val finalMsg = when (lastError) {
            is java.net.UnknownHostException -> "تعذر الوصول إلى خادم MangaDex (خطأ DNS/انقطاع الإنترنت)."
            is java.net.SocketTimeoutException -> "انتهت مهلة الاتصال بخادم MangaDex (Timeout)."
            is javax.net.ssl.SSLException -> "خطأ في شهادة الأمان SSL أثناء الاتصال بـ MangaDex."
            is java.io.IOException -> "خطأ شبكة أثناء جلب البيانات من MangaDex: ${lastError?.message.orEmpty()}"
            else -> lastError?.message ?: "فشل الطلب من خادم MangaDex."
        }
        return Result.failure(IllegalStateException(finalMsg, lastError))
    }

    private suspend fun throttle() {
        if (minRequestIntervalMs <= 0L) return
        val now = System.currentTimeMillis()
        val elapsed = now - lastRequestAtMs
        if (elapsed < minRequestIntervalMs) {
            delay(minRequestIntervalMs - elapsed)
        }
        lastRequestAtMs = System.currentTimeMillis()
    }

    companion object {
        const val API_BASE_URL = "https://api.mangadex.org"
        const val UPLOADS_BASE_URL = "https://uploads.mangadex.org"
        const val USER_AGENT = "MY-MANGA-Android/1.0"
        const val ATTRIBUTION_NOTE = "MangaDex API v5 (public metadata & hosted chapters)"
        private const val MAX_RETRIES = 3
        private val UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

        private fun chapterKey(chapterNumber: Double): Long = (chapterNumber * 100.0).roundToLong()

        fun isValidUuid(value: String?): Boolean = !value.isNullOrBlank() && UUID_REGEX.matches(value.trim())

        fun containsArabicScript(text: String): Boolean =
            text.any { it in '\u0600'..'\u06FF' || it in '\u0750'..'\u077F' || it in '\u08A0'..'\u08FF' }

        fun formatHttpErrorAr(code: Int, rawMessage: String): String = when (code) {
            404, 410 -> "الفصل أو الصور غير موجودة على خادم MangaDex (HTTP $code)."
            403 -> "تم رفض الوصول من خادم الصور (HTTP 403)."
            429 -> "تم تجاوز حد الطلبات المؤقت لخادم MangaDex (HTTP 429)."
            in 500..599 -> "خادم MangaDex يواجه عطلاً مؤقتاً (HTTP $code)."
            else -> "خطأ من خادم MangaDex (HTTP $code: $rawMessage)"
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()

        fun mapLanguageToCountry(originalLanguage: String): String = when (originalLanguage.trim().lowercase()) {
            "ja" -> "JP"
            "ko" -> "KR"
            "zh", "zh-hk", "zh-ro" -> "CN"
            else -> ""
        }

        fun parseTagsResponse(raw: String): List<MangaDexTag> {
            val data = JSONObject(raw).optJSONArray("data") ?: return emptyList()
            val out = mutableListOf<MangaDexTag>()
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val attrs = obj.optJSONObject("attributes") ?: continue
                val nameEn = attrs.optJSONObject("name")?.optString("en").orEmpty().trim()
                val group = attrs.optString("group").trim()
                if (id.isNotBlank() && nameEn.isNotBlank()) {
                    out.add(MangaDexTag(id = id, nameEn = nameEn, group = group))
                }
            }
            return out.sortedWith(compareBy({ it.group != "genre" }, { it.nameEn }))
        }

        fun parseMangaSearchResponse(raw: String): MangaDexSearchResult {
            val root = JSONObject(raw)
            val total = root.optInt("total", 0)
            val offset = root.optInt("offset", 0)
            val limit = root.optInt("limit", 20)
            val data = root.optJSONArray("data") ?: return MangaDexSearchResult(emptyList(), total, offset, limit)
            val items = mutableListOf<MangaDexMangaDto>()
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                parseMangaObject(obj)?.let { items.add(it) }
            }
            return MangaDexSearchResult(items = items, total = total, offset = offset, limit = limit)
        }

        fun parseMangaObject(obj: JSONObject): MangaDexMangaDto? {
            val id = obj.optString("id").trim()
            if (id.isBlank()) return null
            val attrs = obj.optJSONObject("attributes") ?: return null
            val titleObj = attrs.optJSONObject("title")
            val altArray = attrs.optJSONArray("altTitles")
            val arabicFromTitle = titleObj?.optString("ar").orEmpty().trim()
            val arabicFromAlt = extractLocalizedFromAltTitles(altArray, listOf("ar", "ar-sa", "ar-eg"))
            val arabicTitle = arabicFromTitle.ifBlank { arabicFromAlt }
            val fallbackTitle = pickLocalizedText(titleObj, listOf("en", "ja-ro", "ko-ro", "zh-ro"))
            val altTitlesList = extractAltTitles(titleObj, altArray)
            val resolvedTitle = arabicTitle.ifBlank { fallbackTitle }.ifBlank { altTitlesList.firstOrNull().orEmpty() }
            if (resolvedTitle.isBlank()) return null

            val descObj = attrs.optJSONObject("description")
            val hasArabicDesc = !descObj?.optString("ar").isNullOrBlank()
            val description = pickLocalizedText(descObj, listOf("ar", "en", "fr"))
                .replace(Regex("\\[([^]]+)]\\([^)]+\\)"), "$1")
                .trim()

            val originalLanguage = attrs.optString("originalLanguage").trim().lowercase()
            val originCountry = mapLanguageToCountry(originalLanguage)
            val status = attrs.optString("status").trim().lowercase().let {
                if (it in setOf("ongoing", "completed", "hiatus", "cancelled")) it else "ongoing"
            }
            val year = if (attrs.isNull("year")) null else attrs.optInt("year")

            val tagsArr = attrs.optJSONArray("tags") ?: JSONArray()
            val tags = buildList {
                for (t in 0 until tagsArr.length()) {
                    val tagAttrs = tagsArr.optJSONObject(t)?.optJSONObject("attributes") ?: continue
                    val nameEn = tagAttrs.optJSONObject("name")?.optString("en").orEmpty().trim()
                    if (nameEn.isNotBlank()) add(nameEn)
                }
            }.distinct().take(8)

            val rels = obj.optJSONArray("relationships") ?: JSONArray()
            var coverFileName = ""
            val authors = mutableListOf<String>()
            val artists = mutableListOf<String>()
            for (r in 0 until rels.length()) {
                val rel = rels.optJSONObject(r) ?: continue
                val type = rel.optString("type")
                val relAttrs = rel.optJSONObject("attributes") ?: continue
                when (type) {
                    "cover_art" -> if (coverFileName.isBlank()) {
                        coverFileName = relAttrs.optString("fileName").trim()
                    }
                    "author" -> relAttrs.optString("name").trim().takeIf { it.isNotBlank() }?.let { authors.add(it) }
                    "artist" -> relAttrs.optString("name").trim().takeIf { it.isNotBlank() }?.let { artists.add(it) }
                }
            }

            val coverUrl = if (coverFileName.isNotBlank()) {
                "$UPLOADS_BASE_URL/covers/$id/$coverFileName.512.jpg"
            } else {
                ""
            }
            val bannerUrl = if (coverFileName.isNotBlank()) {
                "$UPLOADS_BASE_URL/covers/$id/$coverFileName"
            } else {
                ""
            }

            return MangaDexMangaDto(
                externalId = id,
                title = resolvedTitle,
                altTitles = altTitlesList.filter { !it.equals(resolvedTitle, ignoreCase = true) }.distinct().take(12),
                description = description,
                coverUrl = coverUrl,
                bannerUrl = bannerUrl,
                author = authors.distinct().joinToString(", "),
                artist = artists.distinct().joinToString(", "),
                tags = tags,
                status = status,
                originalLanguage = originalLanguage,
                originCountry = originCountry,
                year = year,
                hasArabicTitle = arabicTitle.isNotBlank(),
                hasArabicDescription = hasArabicDesc
            )
        }

        data class ParsedFeedPage(
            val chapters: List<MangaDexChapterDto>,
            val total: Int,
            val rawDataCount: Int,
            val externalOnlySkipped: Int,
            val emptyPagesSkipped: Int
        )

        fun parseChaptersFeedPageWithStats(raw: String): ParsedFeedPage {
            val root = JSONObject(raw)
            val total = root.optInt("total", 0)
            val data = root.optJSONArray("data") ?: return ParsedFeedPage(emptyList(), total, 0, 0, 0)
            val parsed = mutableListOf<MangaDexChapterDto>()
            var externalOnlySkipped = 0
            var emptyPagesSkipped = 0
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                if (id.isBlank()) continue
                val attrs = obj.optJSONObject("attributes") ?: continue
                val pages = attrs.optInt("pages", 0)
                val externalUrl = if (attrs.isNull("externalUrl")) "" else attrs.optString("externalUrl").trim()
                if (externalUrl.isNotBlank()) {
                    externalOnlySkipped++
                    continue
                }
                if (pages <= 0) {
                    emptyPagesSkipped++
                    continue
                }

                val chNumStr = if (attrs.isNull("chapter")) "" else attrs.optString("chapter").trim()
                val chapterNumber = ChapterOrdering.parseChapterNumber(chNumStr)
                val title = if (attrs.isNull("title")) "" else attrs.optString("title").trim()
                val language = attrs.optString("translatedLanguage", "ar").trim().lowercase()
                val publishedStr = attrs.optString("publishAt").ifBlank { attrs.optString("readableAt") }
                val publishedAt = parseIsoUtcMillis(publishedStr)

                val rels = obj.optJSONArray("relationships") ?: JSONArray()
                var groupName = ""
                for (r in 0 until rels.length()) {
                    val rel = rels.optJSONObject(r) ?: continue
                    if (rel.optString("type") == "scanlation_group") {
                        groupName = rel.optJSONObject("attributes")?.optString("name").orEmpty().trim()
                        if (groupName.isNotBlank()) break
                    }
                }

                parsed.add(
                    MangaDexChapterDto(
                        externalId = id,
                        chapterNumber = chapterNumber,
                        title = title,
                        language = language,
                        pagesCount = pages,
                        externalUrl = externalUrl,
                        publishedAt = publishedAt,
                        scanlationGroup = groupName
                    )
                )
            }
            return ParsedFeedPage(
                chapters = parsed,
                total = total,
                rawDataCount = data.length(),
                externalOnlySkipped = externalOnlySkipped,
                emptyPagesSkipped = emptyPagesSkipped
            )
        }

        fun parseChaptersFeedResponse(raw: String): List<MangaDexChapterDto> {
            val page = parseChaptersFeedPageWithStats(raw)
            return page.chapters
                .groupBy { "${chapterKey(it.chapterNumber)}_${it.language}" }
                .values
                .map { group -> group.maxBy { it.pagesCount } }
                .sortedWith(compareBy<MangaDexChapterDto> { it.chapterNumber }.thenBy { if (it.language == "ar") 0 else 1 })
        }

        fun parseAtHomeResponse(raw: String): MangaDexAtHomeResult {
            val root = JSONObject(raw)
            val baseUrl = root.optString("baseUrl").trim().trimEnd('/')
            if (!UrlSecurityValidator.isSafeHttpsUrl(baseUrl)) {
                throw SecurityException("Unsafe MangaDex @Home baseUrl")
            }
            val chapter = root.optJSONObject("chapter") ?: JSONObject()
            val hash = chapter.optString("hash").trim()
            if (hash.isBlank()) {
                return MangaDexAtHomeResult(baseUrl, "", emptyList(), emptyList())
            }
            val dataArr = chapter.optJSONArray("data") ?: JSONArray()
            val dataSaverArr = chapter.optJSONArray("dataSaver") ?: JSONArray()
            val dataUrls = buildList {
                for (i in 0 until dataArr.length()) {
                    val file = dataArr.optString(i).trim()
                    if (file.isBlank()) continue
                    val url = "$baseUrl/data/$hash/$file"
                    if (UrlSecurityValidator.isSafeHttpsUrl(url)) add(url)
                }
            }
            val dataSaverUrls = buildList {
                for (i in 0 until dataSaverArr.length()) {
                    val file = dataSaverArr.optString(i).trim()
                    if (file.isBlank()) continue
                    val url = "$baseUrl/data-saver/$hash/$file"
                    if (UrlSecurityValidator.isSafeHttpsUrl(url)) add(url)
                }
            }
            return MangaDexAtHomeResult(baseUrl, hash, dataUrls, dataSaverUrls)
        }

        private fun extractLocalizedFromAltTitles(altArray: JSONArray?, langs: List<String>): String {
            if (altArray == null) return ""
            val wanted = langs.map { it.lowercase() }
            for (lang in wanted) {
                for (i in 0 until altArray.length()) {
                    val obj = altArray.optJSONObject(i) ?: continue
                    val v = obj.optString(lang).trim()
                    if (v.isNotBlank()) return v
                }
            }
            return ""
        }

        private fun pickLocalizedText(obj: JSONObject?, langs: List<String>): String {
            if (obj == null) return ""
            for (lang in langs) {
                val v = obj.optString(lang).trim()
                if (v.isNotBlank()) return v
            }
            val keys = obj.keys()
            while (keys.hasNext()) {
                val v = obj.optString(keys.next()).trim()
                if (v.isNotBlank()) return v
            }
            return ""
        }

        private fun extractAltTitles(titleObj: JSONObject?, altArray: JSONArray?): List<String> {
            val out = mutableListOf<String>()
            titleObj?.keys()?.forEach { k ->
                titleObj.optString(k).trim().takeIf { it.isNotBlank() }?.let(out::add)
            }
            if (altArray != null) {
                for (i in 0 until altArray.length()) {
                    val obj = altArray.optJSONObject(i) ?: continue
                    obj.keys().forEach { k ->
                        obj.optString(k).trim().takeIf { it.isNotBlank() }?.let(out::add)
                    }
                }
            }
            return out.distinct()
        }

        private fun parseIsoUtcMillis(value: String): Long {
            if (value.isBlank()) return System.currentTimeMillis()
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ss'Z'"
            )
            for (pattern in patterns) {
                try {
                    val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }
                    val parsed = sdf.parse(value)
                    if (parsed != null) return parsed.time
                } catch (_: Throwable) {
                }
            }
            return System.currentTimeMillis()
        }
    }
}
