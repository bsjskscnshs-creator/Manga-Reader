package com.example.data.importer

import com.example.core.UrlSecurityValidator
import com.example.data.local.PendingContentEntity
import com.example.data.local.SourceEntity
import com.example.data.remote.PingResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

data class ImportFetchResult(
    val fetchedItems: List<PendingContentEntity>,
    val errorMessage: String? = null
)

/**
 * Authorized External Source Importer.
 * Supports:
 * 1) MangaDex API (Arabic + English with automatic fallback)
 * 2) AniList / Jikan (metadata-only fallback)
 * 3) Internet Archive Public Domain Comics / Gutendex / Authorized JSON feeds
 * Never scrapes protected sites or fabricates mock entries.
 */
class SourceImporterEngine(
    val mangaDexClient: MangaDexClient = MangaDexClient(),
    val jikanClient: JikanSourceClient = JikanSourceClient(),
    val aniListClient: AniListSourceClient = AniListSourceClient()
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false) // prevent redirect SSRF bypasses
        .build()

    fun capabilityOf(adapterType: String): SourceCapability = when (adapterType.trim().lowercase()) {
        "jikan", "anilist", "gutendex" -> SourceCapability.METADATA_ONLY
        else -> SourceCapability.CHAPTERS_AND_PAGES
    }

    suspend fun testSource(source: SourceEntity): PingResult = withContext(Dispatchers.IO) {
        if (source.adapterType.equals(AniListSourceClient.ADAPTER_TYPE, ignoreCase = true)) {
            return@withContext aniListClient.ping().fold(
                onSuccess = { latency ->
                    PingResult(ok = true, httpCode = 200, latencyMs = latency, message = "OK 200 · ${latency}ms · GraphQL")
                },
                onFailure = { err ->
                    PingResult(ok = false, httpCode = 0, latencyMs = 0, message = err.message ?: "AniList ping failed")
                }
            )
        }
        val targetUrl = source.apiEndpoint.ifBlank { source.baseUrl }.trim()
        if (!UrlSecurityValidator.isResolvedHostSafe(targetUrl)) {
            return@withContext PingResult(
                ok = false,
                httpCode = 0,
                latencyMs = 0,
                message = "Blocked unsafe URL (must be public HTTPS)"
            )
        }
        val start = System.currentTimeMillis()
        try {
            val req = Request.Builder()
                .url(targetUrl)
                .header("User-Agent", "MY-MANGA-Android/1.0")
                .header("Accept", "application/json")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val latency = System.currentTimeMillis() - start
                val contentType = resp.header("Content-Type").orEmpty()
                if (resp.isSuccessful) {
                    PingResult(
                        ok = true,
                        httpCode = resp.code,
                        latencyMs = latency,
                        message = "OK ${resp.code} · ${latency}ms · ${contentType.substringBefore(";")}"
                    )
                } else {
                    PingResult(
                        ok = false,
                        httpCode = resp.code,
                        latencyMs = latency,
                        message = "HTTP ${resp.code} ${resp.message}"
                    )
                }
            }
        } catch (t: Throwable) {
            PingResult(
                ok = false,
                httpCode = 0,
                latencyMs = System.currentTimeMillis() - start,
                message = t.message ?: "Connection failed"
            )
        }
    }

    suspend fun fetchPendingFromSource(
        source: SourceEntity,
        jobId: String,
        limit: Int = 12,
        arabicOnly: Boolean = false
    ): ImportFetchResult = withContext(Dispatchers.IO) {
        if (!source.termsConfirmed) {
            return@withContext ImportFetchResult(
                emptyList(),
                "Source terms must be confirmed before importing."
            )
        }
        return@withContext when (source.adapterType.trim().lowercase()) {
            "mangadex" -> fetchMangaDexPending(source, jobId, limit = limit, arabicOnly = arabicOnly)
            JikanSourceClient.ADAPTER_TYPE -> {
                val res = jikanClient.search(source, jobId, UnifiedImportQuery(limit = limit, arabicOnly = arabicOnly))
                ImportFetchResult(res.items, res.errorMessage)
            }
            AniListSourceClient.ADAPTER_TYPE -> {
                val res = aniListClient.search(source, jobId, UnifiedImportQuery(limit = limit, arabicOnly = arabicOnly))
                ImportFetchResult(res.items, res.errorMessage)
            }
            "internet_archive" -> fetchInternetArchivePublicDomain(source, jobId, limit)
            "gutendex" -> fetchGutendexNovels(source, jobId, limit)
            else -> fetchCustomJsonFeed(source, jobId, limit)
        }
    }

    suspend fun bulkImportUnified(
        source: SourceEntity,
        jobId: String,
        query: UnifiedImportQuery,
        allowAutoFallback: Boolean = true
    ): UnifiedImportResult = withContext(Dispatchers.IO) {
        val primaryType = source.adapterType.trim().lowercase().ifBlank { "mangadex" }
        val primaryResult = runSingleAdapter(primaryType, source, jobId, query)
        if (!allowAutoFallback || primaryResult.items.isNotEmpty()) {
            return@withContext primaryResult
        }

        // Fallback chain across adapters when primary fails (429/timeout) or yields 0 hits
        val fallbackOrder = listOf("mangadex", AniListSourceClient.ADAPTER_TYPE, JikanSourceClient.ADAPTER_TYPE)
            .filter { it != primaryType }
        val errors = mutableListOf<String>()
        primaryResult.errorMessage?.takeIf { it.isNotBlank() }?.let { errors.add("$primaryType: $it") }

        for (fbType in fallbackOrder) {
            // If user strictly requested Arabic-only chapters, metadata-only adapters cannot guarantee AR chapters
            if (query.arabicOnly && capabilityOf(fbType) == SourceCapability.METADATA_ONLY) {
                continue
            }
            val fbRes = runSingleAdapter(fbType, source, jobId, query)
            if (fbRes.items.isNotEmpty()) {
                val label = when (fbType) {
                    JikanSourceClient.ADAPTER_TYPE -> "Jikan (MAL)"
                    AniListSourceClient.ADAPTER_TYPE -> "AniList"
                    else -> "MangaDex"
                }
                val note = if (primaryResult.errorMessage != null) {
                    "تعذر الجلب من $primaryType وتم استخدام المصدر البديل $label تلقائياً."
                } else {
                    "لا توجد نتائج في $primaryType، تم الجلب من المصدر البديل $label."
                }
                return@withContext fbRes.copy(
                    usedFallbackSource = fbType,
                    fallbackNotice = note
                )
            }
            fbRes.errorMessage?.takeIf { it.isNotBlank() }?.let { errors.add("$fbType: $it") }
        }

        UnifiedImportResult(
            items = emptyList(),
            totalAvailable = 0,
            errorMessage = errors.joinToString(" | ").ifBlank { primaryResult.errorMessage }
        )
    }

    private suspend fun runSingleAdapter(
        adapterType: String,
        source: SourceEntity,
        jobId: String,
        query: UnifiedImportQuery
    ): UnifiedImportResult = when (adapterType) {
        JikanSourceClient.ADAPTER_TYPE -> jikanClient.search(source, jobId, query)
        AniListSourceClient.ADAPTER_TYPE -> aniListClient.search(source, jobId, query)
        else -> {
            val res = fetchMangaDexPending(
                source = source,
                jobId = jobId,
                query = query.query,
                originalLanguages = query.origin.mdxLanguages,
                tagIds = query.tagIds,
                statuses = query.statuses,
                sort = query.sort,
                limit = query.limit,
                offset = query.offset,
                arabicOnly = query.arabicOnly
            )
            UnifiedImportResult(
                items = res.fetchedItems,
                totalAvailable = if (res.fetchedItems.size == query.limit) query.offset + res.fetchedItems.size + 1 else query.offset + res.fetchedItems.size,
                errorMessage = res.errorMessage
            )
        }
    }

    suspend fun fetchMangaDexPending(
        source: SourceEntity,
        jobId: String,
        query: String = "",
        originalLanguages: List<String> = emptyList(),
        tagIds: List<String> = emptyList(),
        statuses: List<String> = emptyList(),
        sort: String = "followedCount",
        limit: Int = 20,
        offset: Int = 0,
        arabicOnly: Boolean = false
    ): ImportFetchResult = withContext(Dispatchers.IO) {
        val result = mangaDexClient.searchManga(
            query = query,
            originalLanguages = originalLanguages,
            includedTagIds = tagIds,
            statuses = statuses,
            sort = sort,
            limit = limit,
            offset = offset,
            availableTranslatedLanguages = if (arabicOnly) listOf("ar") else listOf("ar", "en")
        )
        return@withContext result.fold(
            onSuccess = { search ->
                val items = search.items.map { dto ->
                    PendingContentEntity(
                        id = UUID.randomUUID().toString(),
                        sourceId = source.id,
                        sourceName = source.name,
                        jobId = jobId,
                        externalId = dto.externalId,
                        contentType = "manga",
                        title = dto.title,
                        titleAlt = dto.altTitles.joinToString(" | "),
                        description = dto.description,
                        coverUrl = dto.coverUrl,
                        author = dto.author,
                        artist = dto.artist,
                        categoriesText = dto.tags.joinToString(","),
                        originCountry = dto.originCountry,
                        originalLanguage = dto.originalLanguage,
                        workStatus = dto.status,
                        licenseNote = MangaDexClient.ATTRIBUTION_NOTE,
                        pageUrlsCsv = "",
                        status = "pending"
                    )
                }
                ImportFetchResult(items)
            },
            onFailure = { err ->
                ImportFetchResult(emptyList(), err.message ?: "MangaDex fetch failed")
            }
        )
    }

    private fun fetchInternetArchivePublicDomain(
        source: SourceEntity,
        jobId: String,
        limit: Int
    ): ImportFetchResult {
        val safeBase = source.apiEndpoint.ifBlank { INTERNET_ARCHIVE_SEARCH_URL }
        if (!UrlSecurityValidator.isResolvedHostSafe(safeBase)) {
            return ImportFetchResult(emptyList(), "Invalid or unsafe source URL")
        }
        return try {
            val parsedUrl = safeBase.toHttpUrlOrNull()
                ?: return ImportFetchResult(emptyList(), "Malformed endpoint URL")
            val url = parsedUrl.newBuilder()
                .apply {
                    if (parsedUrl.queryParameter("output") == null) addQueryParameter("output", "json")
                    if (parsedUrl.queryParameter("rows") == null) addQueryParameter("rows", limit.toString())
                }
                .build()

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "MY-MANGA-Android/1.0 (Public Domain Reader)")
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return ImportFetchResult(emptyList(), "HTTP ${resp.code}: ${resp.message}")
                }
                val root = JSONObject(raw)
                val docs = root.optJSONObject("response")?.optJSONArray("docs") ?: JSONArray()
                val items = mutableListOf<PendingContentEntity>()
                for (i in 0 until minOf(docs.length(), limit)) {
                    val doc = docs.optJSONObject(i) ?: continue
                    val identifier = doc.optString("identifier").trim()
                    if (identifier.isBlank()) continue
                    val title = doc.optString("title").trim().ifBlank { identifier }
                    val desc = extractStringOrArray(doc, "description")
                    val creator = extractStringOrArray(doc, "creator")
                    val subjects = extractStringOrArray(doc, "subject")
                    val coverUrl = "https://archive.org/services/img/$identifier"
                    val pageUrls = fetchArchivePageImages(identifier, maxPages = 12)

                    items.add(
                        PendingContentEntity(
                            id = UUID.randomUUID().toString(),
                            sourceId = source.id,
                            sourceName = source.name,
                            jobId = jobId,
                            externalId = identifier,
                            contentType = "manga",
                            title = title,
                            description = desc.ifBlank { "Public domain archive item ($identifier)." },
                            coverUrl = coverUrl,
                            author = creator.ifBlank { "Unknown" },
                            artist = creator.ifBlank { "Unknown" },
                            categoriesText = subjects.split(",", ";").take(4).joinToString(",") { it.trim() },
                            licenseNote = "Internet Archive Public Domain / Open Collection",
                            pageUrlsCsv = pageUrls.joinToString("\n"),
                            status = "pending"
                        )
                    )
                }
                ImportFetchResult(items)
            }
        } catch (t: Throwable) {
            ImportFetchResult(emptyList(), t.message ?: "Internet Archive fetch failed")
        }
    }

    private fun fetchArchivePageImages(identifier: String, maxPages: Int): List<String> {
        val metaUrl = "https://archive.org/metadata/$identifier"
        if (!UrlSecurityValidator.isSafeHttpsUrl(metaUrl)) return emptyList()
        return try {
            val req = Request.Builder()
                .url(metaUrl)
                .header("User-Agent", "MY-MANGA-Android/1.0")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val json = JSONObject(resp.body?.string().orEmpty())
                val files = json.optJSONArray("files") ?: return emptyList()
                val pages = mutableListOf<String>()
                for (i in 0 until files.length()) {
                    val f = files.optJSONObject(i) ?: continue
                    val name = f.optString("name")
                    val lower = name.lowercase()
                    if ((lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")) &&
                        !lower.contains("thumb") && !lower.startsWith("__")
                    ) {
                        val safeName = name.replace(" ", "%20")
                        pages.add("https://archive.org/download/$identifier/$safeName")
                        if (pages.size >= maxPages) break
                    }
                }
                pages
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun fetchCustomJsonFeed(
        source: SourceEntity,
        jobId: String,
        limit: Int
    ): ImportFetchResult {
        val endpoint = source.apiEndpoint.trim()
        if (!UrlSecurityValidator.isResolvedHostSafe(endpoint)) {
            return ImportFetchResult(emptyList(), "Blocked unsafe URL (must be public HTTPS)")
        }
        return try {
            val req = Request.Builder()
                .url(endpoint)
                .header("User-Agent", "MY-MANGA-Android/1.0")
                .header("Accept", "application/json")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return ImportFetchResult(emptyList(), "HTTP ${resp.code}: ${resp.message}")
                }
                val trimmed = raw.trim()
                val array = when {
                    trimmed.startsWith("[") -> JSONArray(trimmed)
                    trimmed.startsWith("{") -> {
                        val obj = JSONObject(trimmed)
                        obj.optJSONArray("items")
                            ?: obj.optJSONArray("data")
                            ?: obj.optJSONArray("results")
                            ?: JSONArray()
                    }
                    else -> return ImportFetchResult(emptyList(), "Response is not valid JSON")
                }

                val items = mutableListOf<PendingContentEntity>()
                for (i in 0 until minOf(array.length(), limit)) {
                    val obj = array.optJSONObject(i) ?: continue
                    val extId = obj.optString("id")
                        .ifBlank { obj.optString("external_id") }
                        .ifBlank { obj.optString("slug") }
                        .ifBlank { UUID.randomUUID().toString() }
                    val title = obj.optString("title")
                        .ifBlank { obj.optString("name") }
                        .trim()
                    if (title.isBlank()) continue
                    val cover = obj.optString("cover_url")
                        .ifBlank { obj.optString("cover") }
                        .ifBlank { obj.optString("image") }
                        .let { if (UrlSecurityValidator.isSafeHttpsUrl(it)) it else "" }
                    val pagesArr = obj.optJSONArray("pages") ?: obj.optJSONArray("page_urls")
                    val pageUrls = mutableListOf<String>()
                    if (pagesArr != null) {
                        for (p in 0 until pagesArr.length()) {
                            val u = pagesArr.optString(p).trim()
                            if (UrlSecurityValidator.isSafeHttpsUrl(u)) pageUrls.add(u)
                        }
                    }
                    items.add(
                        PendingContentEntity(
                            id = UUID.randomUUID().toString(),
                            sourceId = source.id,
                            sourceName = source.name,
                            jobId = jobId,
                            externalId = extId,
                            contentType = obj.optString("content_type").ifBlank { obj.optString("type") }.ifBlank { "manga" }.lowercase(),
                            title = title,
                            description = obj.optString("description").trim(),
                            coverUrl = cover,
                            author = obj.optString("author").trim(),
                            artist = obj.optString("artist").trim(),
                            categoriesText = extractStringOrArray(obj, "categories"),
                            licenseNote = obj.optString("license").ifBlank { "Authorized JSON Feed" },
                            pageUrlsCsv = pageUrls.joinToString("\n"),
                            bodyText = obj.optString("body_text").trim(),
                            status = "pending"
                        )
                    )
                }
                ImportFetchResult(items)
            }
        } catch (t: Throwable) {
            ImportFetchResult(emptyList(), t.message ?: "Custom JSON import failed")
        }
    }

    private fun fetchGutendexNovels(
        source: SourceEntity,
        jobId: String,
        limit: Int
    ): ImportFetchResult {
        val endpoint = source.apiEndpoint.ifBlank { GUTENDEX_NOVELS_URL }.trim()
        if (!UrlSecurityValidator.isResolvedHostSafe(endpoint)) {
            return ImportFetchResult(emptyList(), "Blocked unsafe URL (must be public HTTPS)")
        }
        return try {
            val req = Request.Builder()
                .url(endpoint)
                .header("User-Agent", "MY-MANGA-Android/1.0 (Public Domain Reader)")
                .header("Accept", "application/json")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return ImportFetchResult(emptyList(), "HTTP ${resp.code}: ${resp.message}")
                }
                val results = JSONObject(raw).optJSONArray("results") ?: JSONArray()
                val items = mutableListOf<PendingContentEntity>()
                for (i in 0 until minOf(results.length(), limit)) {
                    val book = results.optJSONObject(i) ?: continue
                    val id = book.optInt("id", 0)
                    if (id == 0) continue
                    val title = book.optString("title").trim()
                    if (title.isBlank()) continue
                    val authorsArr = book.optJSONArray("authors") ?: JSONArray()
                    val author = buildList {
                        for (a in 0 until authorsArr.length()) {
                            val name = authorsArr.optJSONObject(a)?.optString("name").orEmpty().trim()
                            if (name.isNotBlank()) add(name)
                        }
                    }.joinToString(", ")
                    val formats = book.optJSONObject("formats") ?: JSONObject()
                    val cover = formats.optString("image/jpeg").trim()
                        .let { if (UrlSecurityValidator.isSafeHttpsUrl(it)) it else "" }
                    val textUrl = formats.optString("text/plain; charset=utf-8")
                        .ifBlank { formats.optString("text/plain; charset=us-ascii") }
                        .ifBlank { formats.optString("text/plain") }
                    val subjects = extractStringOrArray(book, "subjects").split(",").take(3).joinToString(",") { it.trim() }
                    val summaryArr = book.optJSONArray("summaries")
                    val summary = if (summaryArr != null && summaryArr.length() > 0) summaryArr.optString(0) else ""
                    val previewExcerpt = if (summary.isNotBlank()) summary else "Public domain classic from Project Gutenberg (#$id)."
                    val bodyPreview = if (UrlSecurityValidator.isSafeHttpsUrl(textUrl)) {
                        "$previewExcerpt\n\nSource text URL: $textUrl"
                    } else previewExcerpt

                    items.add(
                        PendingContentEntity(
                            id = UUID.randomUUID().toString(),
                            sourceId = source.id,
                            sourceName = source.name,
                            jobId = jobId,
                            externalId = "gutendex-$id",
                            contentType = "novel",
                            title = title,
                            description = previewExcerpt,
                            coverUrl = cover,
                            author = author.ifBlank { "Classic Author" },
                            artist = "",
                            categoriesText = subjects.ifBlank { "classic, novel" },
                            licenseNote = "Project Gutenberg Public Domain (Gutendex API)",
                            pageUrlsCsv = "",
                            bodyText = bodyPreview,
                            status = "pending"
                        )
                    )
                }
                ImportFetchResult(items)
            }
        } catch (t: Throwable) {
            ImportFetchResult(emptyList(), t.message ?: "Gutendex fetch failed")
        }
    }

    private fun extractStringOrArray(obj: JSONObject, key: String): String {
        val raw = obj.opt(key) ?: return ""
        return when (raw) {
            is String -> raw.trim()
            is JSONArray -> buildList {
                for (i in 0 until raw.length()) {
                    val v = raw.optString(i).trim()
                    if (v.isNotBlank()) add(v)
                }
            }.joinToString(", ")
            else -> raw.toString().trim()
        }
    }

    companion object {
        const val MANGADEX_SOURCE_ID = "src-mangadex-global"
        const val MANGADEX_BASE_URL = "https://api.mangadex.org"
        const val MANGADEX_SEARCH_URL =
            "https://api.mangadex.org/manga?limit=20&includes[]=cover_art&order[followedCount]=desc&contentRating[]=safe&contentRating[]=suggestive&hasAvailableChapters=true"
        const val INTERNET_ARCHIVE_BASE_URL = "https://archive.org"
        const val INTERNET_ARCHIVE_SEARCH_URL =
            "https://archive.org/advancedsearch.php?q=collection%3Acomics+AND+mediatype%3Atexts+AND+(manga+OR+comic)&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=description&fl%5B%5D=creator&fl%5B%5D=subject&sort%5B%5D=downloads+desc&rows=10&page=1&output=json"
        const val GUTENDEX_BASE_URL = "https://gutendex.com"
        const val GUTENDEX_NOVELS_URL = "https://gutendex.com/books/?mime_type=text%2Fplain"
    }
}
