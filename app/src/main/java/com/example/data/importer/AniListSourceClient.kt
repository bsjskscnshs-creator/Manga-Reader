package com.example.data.importer

import com.example.core.UrlSecurityValidator
import com.example.data.local.PendingContentEntity
import com.example.data.local.SourceEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Official public AniList GraphQL API metadata client.
 * Capability: METADATA_ONLY (rich indexing/metadata — does NOT provide chapter pages).
 * Uses parameterized GraphQL variables, SSRF checks, polite throttling, and HTTP 429/5xx retries.
 */
class AniListSourceClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val resolveHostCheck: Boolean = true,
    private val minRequestIntervalMs: Long = 400L
) : MangaSourceAdapter {

    override val sourceId: String = SOURCE_ID
    override val adapterType: String = ADAPTER_TYPE
    override val displayName: String = "AniList GraphQL"
    override val capability: SourceCapability = SourceCapability.METADATA_ONLY
    override val attributionNote: String = "AniList GraphQL API (فهرسة وبيانات فقط — بدون صفحات فصول)"

    @Volatile
    private var lastRequestAtMs: Long = 0L

    override suspend fun search(
        source: SourceEntity,
        jobId: String,
        query: UnifiedImportQuery
    ): UnifiedImportResult = withContext(Dispatchers.IO) {
        val safeLimit = query.limit.coerceIn(1, 50)
        val page = (query.offset.coerceAtLeast(0) / safeLimit) + 1
        val sortEnum = when (query.sort) {
            "rating" -> "SCORE_DESC"
            "latestUploadedChapter" -> "UPDATED_AT_DESC"
            else -> "POPULARITY_DESC"
        }
        val statusEnum = when (query.statuses.firstOrNull()?.trim()?.lowercase()) {
            "ongoing" -> "RELEASING"
            "completed" -> "FINISHED"
            "hiatus" -> "HIATUS"
            else -> null
        }

        val variables = JSONObject().apply {
            put("page", page)
            put("perPage", safeLimit)
            put("sort", JSONArray().put(sortEnum))
            if (query.query.isNotBlank()) put("search", query.query.trim())
            query.origin.anilistCountry?.let { put("countryOfOrigin", it) }
            statusEnum?.let { put("status", it) }
        }
        val payload = JSONObject().apply {
            put("query", GRAPHQL_SEARCH_QUERY)
            put("variables", variables)
        }.toString()

        executeGraphQl(payload).fold(
            onSuccess = { raw ->
                val parsed = parseResponse(raw, source, jobId)
                UnifiedImportResult(items = parsed.first, totalAvailable = parsed.second)
            },
            onFailure = { err ->
                UnifiedImportResult(emptyList(), errorMessage = err.message ?: "فشل الجلب من AniList")
            }
        )
    }

    suspend fun ping(): Result<Long> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val payload = JSONObject().put("query", "{ Page(page:1,perPage:1){ media(type:MANGA){ id } } }").toString()
        executeGraphQl(payload).map { System.currentTimeMillis() - start }
    }

    private suspend fun executeGraphQl(payloadJson: String): Result<String> {
        val safe = if (resolveHostCheck) {
            UrlSecurityValidator.isResolvedHostSafe(GRAPHQL_ENDPOINT)
        } else {
            UrlSecurityValidator.isSafeHttpsUrl(GRAPHQL_ENDPOINT)
        }
        if (!safe) {
            return Result.failure(SecurityException("Blocked unsafe AniList URL"))
        }

        var attempt = 0
        var lastError: Throwable? = null
        val mediaType = "application/json; charset=utf-8".toMediaType()
        while (attempt < MAX_RETRIES) {
            attempt++
            throttle()
            val req = Request.Builder()
                .url(GRAPHQL_ENDPOINT)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .post(payloadJson.toRequestBody(mediaType))
                .build()
            try {
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) return Result.success(body)
                    val retryable = resp.code == 429 || resp.code in 500..504
                    if (retryable && attempt < MAX_RETRIES) {
                        val retryAfter = resp.header("Retry-After")?.toLongOrNull() ?: 0L
                        val waitMs = if (retryAfter > 0) (retryAfter * 1000L).coerceIn(600L, 4000L) else attempt * 750L
                        delay(waitMs)
                    } else {
                        return Result.failure(IllegalStateException(formatHttpErrorAr(resp.code, resp.message)))
                    }
                }
            } catch (t: Throwable) {
                lastError = t
                if (attempt < MAX_RETRIES) delay(attempt * 600L)
            }
        }
        return Result.failure(
            IllegalStateException(
                when (lastError) {
                    is java.net.SocketTimeoutException -> "انتهت مهلة الاتصال بخادم AniList (Timeout)."
                    else -> "تعذر الاتصال بخادم AniList: ${lastError?.message.orEmpty()}"
                },
                lastError
            )
        )
    }

    private suspend fun throttle() {
        if (minRequestIntervalMs <= 0L) return
        val elapsed = System.currentTimeMillis() - lastRequestAtMs
        if (elapsed < minRequestIntervalMs) delay(minRequestIntervalMs - elapsed)
        lastRequestAtMs = System.currentTimeMillis()
    }

    companion object {
        const val SOURCE_ID = "src-anilist-graphql"
        const val ADAPTER_TYPE = "anilist"
        const val BASE_URL = "https://anilist.co"
        const val GRAPHQL_ENDPOINT = "https://graphql.anilist.co"
        private const val USER_AGENT = "MY-MANGA-Android/1.0"
        private const val MAX_RETRIES = 3

        private const val GRAPHQL_SEARCH_QUERY = """
            query (${'$'}page: Int, ${'$'}perPage: Int, ${'$'}search: String, ${'$'}countryOfOrigin: CountryCode, ${'$'}status: MediaStatus, ${'$'}sort: [MediaSort]) {
              Page(page: ${'$'}page, perPage: ${'$'}perPage) {
                pageInfo { total }
                media(type: MANGA, isAdult: false, search: ${'$'}search, countryOfOrigin: ${'$'}countryOfOrigin, status: ${'$'}status, sort: ${'$'}sort) {
                  id
                  title { romaji english native }
                  description(asHtml: false)
                  status
                  countryOfOrigin
                  genres
                  coverImage { extraLarge large }
                  staff(perPage: 3) { edges { role node { name { full } } } }
                }
              }
            }
        """

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()

        private fun formatHttpErrorAr(code: Int, raw: String): String = when (code) {
            429 -> "تم تجاوز حد الطلبات على AniList (HTTP 429). حاول بعد قليل."
            in 500..599 -> "خادم AniList غير متاح مؤقتاً (HTTP $code)."
            else -> "خطأ AniList HTTP $code: $raw"
        }

        private fun stripBasicTags(text: String): String =
            text.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()

        fun parseResponse(
            raw: String,
            source: SourceEntity,
            jobId: String
        ): Pair<List<PendingContentEntity>, Int> {
            val root = JSONObject(raw)
            val pageObj = root.optJSONObject("data")?.optJSONObject("Page") ?: return emptyList<PendingContentEntity>() to 0
            val total = pageObj.optJSONObject("pageInfo")?.optInt("total", 0) ?: 0
            val mediaArr = pageObj.optJSONArray("media") ?: JSONArray()

            val items = mutableListOf<PendingContentEntity>()
            for (i in 0 until mediaArr.length()) {
                val obj = mediaArr.optJSONObject(i) ?: continue
                val id = obj.optInt("id", 0)
                if (id <= 0) continue
                val titleObj = obj.optJSONObject("title")
                val english = titleObj?.optString("english").orEmpty().trim()
                val romaji = titleObj?.optString("romaji").orEmpty().trim()
                val native = titleObj?.optString("native").orEmpty().trim()
                val title = english.ifBlank { romaji }.ifBlank { native }
                if (title.isBlank()) continue
                val alts = listOf(romaji, native, english).distinct().filter { it.isNotBlank() && it != title }

                val coverObj = obj.optJSONObject("coverImage")
                val coverUrl = coverObj?.optString("extraLarge").orEmpty()
                    .ifBlank { coverObj?.optString("large").orEmpty() }
                    .let { if (UrlSecurityValidator.isSafeHttpsUrl(it)) it else "" }

                val country = obj.optString("countryOfOrigin").trim().uppercase()
                val (originCountry, originalLang) = when (country) {
                    "KR" -> "KR" to "ko"
                    "CN", "TW", "HK" -> "CN" to "zh"
                    else -> "JP" to "ja"
                }
                val mappedStatus = when (obj.optString("status").trim().uppercase()) {
                    "FINISHED" -> "completed"
                    "HIATUS" -> "hiatus"
                    "CANCELLED" -> "cancelled"
                    else -> "ongoing"
                }
                val genresArr = obj.optJSONArray("genres") ?: JSONArray()
                val genres = buildList {
                    for (g in 0 until genresArr.length()) {
                        genresArr.optString(g).trim().takeIf { it.isNotBlank() }?.let(::add)
                    }
                }.joinToString(",")

                val staffEdges = obj.optJSONObject("staff")?.optJSONArray("edges") ?: JSONArray()
                val authors = buildList {
                    for (s in 0 until staffEdges.length()) {
                        val edge = staffEdges.optJSONObject(s) ?: continue
                        val role = edge.optString("role").lowercase()
                        val name = edge.optJSONObject("node")?.optJSONObject("name")?.optString("full").orEmpty().trim()
                        if (name.isNotBlank() && (role.contains("story") || role.contains("art") || role.contains("author"))) {
                            add(name)
                        }
                    }
                }.distinct().joinToString(", ")

                val description = stripBasicTags(obj.optString("description"))

                items.add(
                    PendingContentEntity(
                        id = UUID.randomUUID().toString(),
                        sourceId = source.id,
                        sourceName = source.name,
                        jobId = jobId,
                        externalId = "anilist-$id",
                        contentType = "manga",
                        title = title,
                        titleAlt = alts.joinToString(" | "),
                        description = description.ifBlank { "فهرسة من AniList (#$id)." },
                        coverUrl = coverUrl,
                        author = authors.ifBlank { "Unknown" },
                        artist = authors.ifBlank { "Unknown" },
                        categoriesText = genres,
                        originCountry = originCountry,
                        originalLanguage = originalLang,
                        workStatus = mappedStatus,
                        licenseNote = "AniList GraphQL API (metadata only)",
                        pageUrlsCsv = "",
                        status = "pending"
                    )
                )
            }
            return items to total
        }
    }
}
