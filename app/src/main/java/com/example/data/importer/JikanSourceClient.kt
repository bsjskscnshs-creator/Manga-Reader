package com.example.data.importer

import com.example.core.UrlSecurityValidator
import com.example.data.local.PendingContentEntity
import com.example.data.local.SourceEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Official public Jikan v4 (MyAnimeList) metadata client.
 * Capability: METADATA_ONLY (rich search/indexing — does NOT provide chapter pages).
 * Includes polite throttling, SSRF HTTPS checks, and HTTP 429/5xx retry backoff.
 */
class JikanSourceClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val resolveHostCheck: Boolean = true,
    private val minRequestIntervalMs: Long = 450L
) : MangaSourceAdapter {

    override val sourceId: String = SOURCE_ID
    override val adapterType: String = ADAPTER_TYPE
    override val displayName: String = "Jikan / MyAnimeList"
    override val capability: SourceCapability = SourceCapability.METADATA_ONLY
    override val attributionNote: String = "Jikan API v4 / MyAnimeList (فهرسة وبيانات فقط — بدون صفحات فصول)"

    @Volatile
    private var lastRequestAtMs: Long = 0L

    override suspend fun search(
        source: SourceEntity,
        jobId: String,
        query: UnifiedImportQuery
    ): UnifiedImportResult = withContext(Dispatchers.IO) {
        val base = "$API_BASE_URL/manga".toHttpUrlOrNull()
            ?: return@withContext UnifiedImportResult(emptyList(), errorMessage = "Invalid Jikan endpoint")
        val safeLimit = query.limit.coerceIn(1, 25)
        val page = (query.offset.coerceAtLeast(0) / safeLimit) + 1
        val builder = base.newBuilder()
            .addQueryParameter("limit", safeLimit.toString())
            .addQueryParameter("page", page.toString())
            .addQueryParameter("sfw", "true")

        if (query.query.isNotBlank()) {
            builder.addQueryParameter("q", query.query.trim())
        }
        query.origin.jikanType?.let { builder.addQueryParameter("type", it) }

        val firstStatus = query.statuses.firstOrNull()?.trim()?.lowercase()
        when (firstStatus) {
            "ongoing" -> builder.addQueryParameter("status", "publishing")
            "completed" -> builder.addQueryParameter("status", "complete")
            "hiatus" -> builder.addQueryParameter("status", "hiatus")
        }

        val orderBy = when (query.sort) {
            "rating" -> "score"
            "latestUploadedChapter" -> "start_date"
            else -> "members"
        }
        builder.addQueryParameter("order_by", orderBy)
        builder.addQueryParameter("sort", "desc")

        val url = builder.build().toString()
        val res = executeGetJson(url)
        res.fold(
            onSuccess = { raw ->
                val parsed = parseResponse(raw, source, jobId)
                UnifiedImportResult(items = parsed.first, totalAvailable = parsed.second)
            },
            onFailure = { err ->
                UnifiedImportResult(emptyList(), errorMessage = err.message ?: "فشل الجلب من Jikan API")
            }
        )
    }

    private suspend fun executeGetJson(url: String): Result<String> {
        val safe = if (resolveHostCheck) {
            UrlSecurityValidator.isResolvedHostSafe(url)
        } else {
            UrlSecurityValidator.isSafeHttpsUrl(url)
        }
        if (!safe) {
            return Result.failure(SecurityException("Blocked unsafe Jikan URL"))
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
                    is java.net.SocketTimeoutException -> "انتهت مهلة الاتصال بخادم Jikan (Timeout)."
                    else -> "تعذر الاتصال بخادم Jikan: ${lastError?.message.orEmpty()}"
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
        const val SOURCE_ID = "src-jikan-mal"
        const val ADAPTER_TYPE = "jikan"
        const val API_BASE_URL = "https://api.jikan.moe/v4"
        const val SEARCH_ENDPOINT = "https://api.jikan.moe/v4/manga?limit=20&sfw=true&order_by=members&sort=desc"
        private const val USER_AGENT = "MY-MANGA-Android/1.0"
        private const val MAX_RETRIES = 3

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()

        private fun formatHttpErrorAr(code: Int, raw: String): String = when (code) {
            429 -> "تم تجاوز حد الطلبات على Jikan (HTTP 429). حاول بعد قليل."
            404 -> "المسار غير موجود على Jikan (HTTP 404)."
            in 500..599 -> "خادم Jikan غير متاح مؤقتاً (HTTP $code)."
            else -> "خطأ Jikan HTTP $code: $raw"
        }

        fun parseResponse(
            raw: String,
            source: SourceEntity,
            jobId: String
        ): Pair<List<PendingContentEntity>, Int> {
            val root = JSONObject(raw)
            val data = root.optJSONArray("data") ?: JSONArray()
            val total = root.optJSONObject("pagination")
                ?.optJSONObject("items")
                ?.optInt("total", data.length()) ?: data.length()

            val items = mutableListOf<PendingContentEntity>()
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                val malId = obj.optInt("mal_id", 0)
                if (malId <= 0) continue
                val title = obj.optString("title").trim().ifBlank { obj.optString("title_english").trim() }
                if (title.isBlank()) continue
                val altTitles = buildList {
                    obj.optString("title_english").trim().takeIf { it.isNotBlank() && it != title }?.let(::add)
                    obj.optString("title_japanese").trim().takeIf { it.isNotBlank() }?.let(::add)
                }
                val images = obj.optJSONObject("images")?.optJSONObject("jpg")
                val coverUrl = images?.optString("large_image_url").orEmpty()
                    .ifBlank { images?.optString("image_url").orEmpty() }
                    .let { if (UrlSecurityValidator.isSafeHttpsUrl(it)) it else "" }

                val typeRaw = obj.optString("type").trim().lowercase()
                val (originCountry, originalLang) = when (typeRaw) {
                    "manhwa" -> "KR" to "ko"
                    "manhua" -> "CN" to "zh"
                    else -> "JP" to "ja"
                }
                val statusRaw = obj.optString("status").trim().lowercase()
                val mappedStatus = when {
                    statusRaw.contains("finished") -> "completed"
                    statusRaw.contains("hiatus") -> "hiatus"
                    else -> "ongoing"
                }
                val authorsArr = obj.optJSONArray("authors") ?: JSONArray()
                val authorNames = buildList {
                    for (a in 0 until authorsArr.length()) {
                        authorsArr.optJSONObject(a)?.optString("name")?.trim()?.takeIf { it.isNotBlank() }?.let(::add)
                    }
                }.joinToString(", ")
                val genresArr = obj.optJSONArray("genres") ?: JSONArray()
                val genres = buildList {
                    for (g in 0 until genresArr.length()) {
                        genresArr.optJSONObject(g)?.optString("name")?.trim()?.takeIf { it.isNotBlank() }?.let(::add)
                    }
                }.joinToString(",")
                val synopsis = obj.optString("synopsis").trim()

                items.add(
                    PendingContentEntity(
                        id = UUID.randomUUID().toString(),
                        sourceId = source.id,
                        sourceName = source.name,
                        jobId = jobId,
                        externalId = "mal-$malId",
                        contentType = "manga",
                        title = title,
                        titleAlt = altTitles.joinToString(" | "),
                        description = synopsis.ifBlank { "فهرسة من Jikan / MyAnimeList (#$malId)." },
                        coverUrl = coverUrl,
                        author = authorNames.ifBlank { "Unknown" },
                        artist = authorNames.ifBlank { "Unknown" },
                        categoriesText = genres,
                        originCountry = originCountry,
                        originalLanguage = originalLang,
                        workStatus = mappedStatus,
                        licenseNote = "Jikan / MyAnimeList API v4 (metadata only)",
                        pageUrlsCsv = "",
                        status = "pending"
                    )
                )
            }
            return items to total
        }
    }
}
