package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.core.ChapterOrdering
import com.example.core.CrashReporter
import com.example.core.GoogleSignInHelper
import com.example.core.PreferencesManager
import com.example.core.SafeJson
import com.example.core.StoredSession
import com.example.core.SupabaseConfig
import com.example.core.UrlSecurityValidator
import kotlinx.coroutines.CancellationException
import com.example.data.importer.MangaDexTag
import com.example.data.importer.SourceImporterEngine
import com.example.data.local.CategoryEntity
import com.example.data.local.ChapterEntity
import com.example.data.local.ChapterPageEntity
import com.example.data.local.CommentEntity
import com.example.data.local.FavoriteEntity
import com.example.data.local.ImportJobEntity
import com.example.data.local.MangaEntity
import com.example.data.local.MyMangaDatabase
import com.example.data.local.NotificationEntity
import com.example.data.local.PendingContentEntity
import com.example.data.local.ProfileEntity
import com.example.data.local.RatingEntity
import com.example.data.local.ReadingHistoryEntity
import com.example.data.local.ReportEntity
import com.example.data.local.SourceEntity
import com.example.data.remote.AuthResultData
import com.example.data.remote.AuthSettingsStatus
import com.example.data.remote.PingResult
import com.example.data.remote.SupabaseClient
import com.example.data.remote.SupabaseErrorTranslator
import com.example.data.remote.SupabaseHttpException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

sealed interface SyncState {
    data object Idle : SyncState
    data object Syncing : SyncState
    data class Connected(val message: String, val latencyMs: Long = 0) : SyncState
    data class Disconnected(val reason: String, val isMissingKey: Boolean = false) : SyncState
}

class MangaRepository(
    private val context: Context,
    private val db: MyMangaDatabase,
    val preferences: PreferencesManager,
    val supabase: SupabaseClient,
    private val importer: SourceImporterEngine
) {
    private val mangaDao = db.mangaDao()
    private val chapterDao = db.chapterDao()
    private val categoryDao = db.categoryDao()
    private val activityDao = db.userActivityDao()
    private val adminDao = db.adminPipelineDao()

    private val _syncState = MutableStateFlow<SyncState>(SyncState.Idle)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    private val _authSettingsStatus = MutableStateFlow(AuthSettingsStatus())
    val authSettingsStatus: StateFlow<AuthSettingsStatus> = _authSettingsStatus.asStateFlow()

    val approvedManga: Flow<List<MangaEntity>> = mangaDao.observeApprovedManga()
    val allManga: Flow<List<MangaEntity>> = mangaDao.observeAllManga()
    val latestChapters: Flow<List<ChapterEntity>> = chapterDao.observeLatestChapters()
    val categories: Flow<List<CategoryEntity>> = categoryDao.observeAll()
    val sources: Flow<List<SourceEntity>> = adminDao.observeSources()
    val importJobs: Flow<List<ImportJobEntity>> = adminDao.observeImportJobs()
    val pendingItems: Flow<List<PendingContentEntity>> = adminDao.observeAllPending()
    val reports: Flow<List<ReportEntity>> = adminDao.observeReports()
    val allComments: Flow<List<CommentEntity>> = activityDao.observeAllComments()
    val profiles: Flow<List<ProfileEntity>> = adminDao.observeProfiles()

    val approvedMangaCount: Flow<Int> = mangaDao.observeApprovedCount()
    val totalChaptersCount: Flow<Int> = chapterDao.observeTotalCount()
    val pendingCount: Flow<Int> = adminDao.observePendingCount()
    val openReportsCount: Flow<Int> = adminDao.observeOpenReportsCount()
    val profilesCount: Flow<Int> = adminDao.observeProfilesCount()

    fun observeManga(id: String): Flow<MangaEntity?> = mangaDao.observeMangaById(id)
    fun observeChapters(mangaId: String): Flow<List<ChapterEntity>> = chapterDao.observeApprovedForManga(mangaId)
    fun observeAllChapters(mangaId: String): Flow<List<ChapterEntity>> = chapterDao.observeAllForManga(mangaId)
    fun observeChapterCountsByManga(): Flow<Map<String, Int>> =
        chapterDao.observeApprovedChapterCountsByManga().map { list ->
            list.associate { it.mangaId to it.count }
        }
    fun observeReadChapterIds(userId: String): Flow<Set<String>> = preferences.observeReadChapterIds(userId)
    suspend fun markChapterRead(userId: String, chapterId: String) {
        preferences.markChapterRead(userId, chapterId)
    }
    fun observePages(chapterId: String): Flow<List<ChapterPageEntity>> = chapterDao.observePages(chapterId)
    fun observeFavorites(userId: String): Flow<List<FavoriteEntity>> = activityDao.observeFavorites(userId)
    fun observeFavorite(userId: String, mangaId: String): Flow<FavoriteEntity?> = activityDao.observeFavorite(userId, mangaId)
    fun observeHistory(userId: String): Flow<List<ReadingHistoryEntity>> = activityDao.observeHistory(userId)
    fun observeHistoryForManga(userId: String, mangaId: String): Flow<ReadingHistoryEntity?> =
        activityDao.observeHistoryForManga(userId, mangaId)
    fun observeUserRating(userId: String, mangaId: String): Flow<RatingEntity?> =
        activityDao.observeUserRating(userId, mangaId)
    fun observeComments(mangaId: String): Flow<List<CommentEntity>> = activityDao.observeComments(mangaId)
    fun observeNotifications(userId: String): Flow<List<NotificationEntity>> =
        activityDao.observeNotifications(userId)

    /**
     * Initializes standard taxonomy categories (not fake manga).
     */
    suspend fun ensureDefaultCategories() = withContext(Dispatchers.IO) {
        val defaults = listOf(
            CategoryEntity("cat-action", "action", "أكشن", "Action", "Action", "", 1),
            CategoryEntity("cat-adventure", "adventure", "مغامرة", "Adventure", "Aventure", "", 2),
            CategoryEntity("cat-fantasy", "fantasy", "خيال", "Fantasy", "Fantaisie", "", 3),
            CategoryEntity("cat-romance", "romance", "رومانسية", "Romance", "Romance", "", 4),
            CategoryEntity("cat-comedy", "comedy", "كوميديا", "Comedy", "Comédie", "", 5),
            CategoryEntity("cat-horror", "horror", "رعب", "Horror", "Horreur", "", 6),
            CategoryEntity("cat-drama", "drama", "دراما", "Drama", "Drame", "", 7),
            CategoryEntity("cat-mystery", "mystery", "غموض", "Mystery", "Mystère", "", 8),
            CategoryEntity("cat-martial-arts", "martial arts", "فنون قتالية", "Martial Arts", "Arts Martiaux", "", 9),
            CategoryEntity("cat-isekai", "isekai", "إيسيكاي", "Isekai", "Isekai", "", 10),
            CategoryEntity("cat-scifi", "sci-fi", "خيال علمي", "Sci-Fi", "Science-Fiction", "", 11),
            CategoryEntity("cat-slice-of-life", "slice of life", "شريحة من الحياة", "Slice of Life", "Tranche de Vie", "", 12),
            CategoryEntity("cat-historical", "historical", "تاريخي", "Historical", "Historique", "", 13)
        )
        categoryDao.upsertAll(defaults)
    }

    suspend fun refreshAuthSettings(): AuthSettingsStatus {
        val status = supabase.checkAuthSettings()
        _authSettingsStatus.value = status
        return status
    }

    suspend fun checkSupabaseAndSync(): PingResult {
        _syncState.value = SyncState.Syncing
        return try {
            val ping = supabase.checkHealth()
            runCatching { refreshAuthSettings() }
            if (!ping.ok) {
                _syncState.value = SyncState.Disconnected(ping.message, isMissingKey = ping.isMissingKey)
                if (ping.isPermissionDenied) {
                    val stored = preferences.getSessionSnapshot()
                    if (stored.isSignedIn) {
                        restoreAndRefreshSessionIfNeeded(stored)
                    }
                }
                return ping
            }
            _syncState.value = SyncState.Connected(ping.message, ping.latencyMs)
            syncPublicCatalogFromSupabase()
            val stored = preferences.getSessionSnapshot()
            if (stored.isSignedIn) {
                restoreAndRefreshSessionIfNeeded(stored)
            }
            ping
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e("MangaRepository", "checkSupabaseAndSync failed safely: ${t.message}", t)
            CrashReporter.record(t, source = "supabase_sync", isFatal = false, persist = false)
            val fallback = PingResult(
                ok = false,
                httpCode = 0,
                latencyMs = 0,
                message = "تعذرت مزامنة البيانات حالياً: ${t.message ?: t.javaClass.simpleName}"
            )
            _syncState.value = SyncState.Disconnected(fallback.message, isMissingKey = false)
            fallback
        }
    }

    /**
     * Verifies a persisted session against Supabase Auth. If the access token expired (HTTP 401),
     * refreshes it automatically using refresh_token; clears local session only if Supabase explicitly
     * rejects the refresh token (never logs out users on transient network errors).
     */
    suspend fun restoreAndRefreshSessionIfNeeded(stored: StoredSession) {
        try {
            val userCheck = supabase.getUserFromAccessToken(stored.accessToken, stored.refreshToken)
            if (userCheck.isSuccess) {
                val freshUser = userCheck.getOrThrow()
                finalizeAuthSession(freshUser)
                return
            }
            val err = userCheck.exceptionOrNull()
            if (err is SupabaseHttpException && err.httpCode == 401) {
                if (stored.refreshToken.isNotBlank()) {
                    val refreshed = supabase.refreshSession(stored.refreshToken)
                    if (refreshed.isSuccess) {
                        finalizeAuthSession(refreshed.getOrThrow())
                        return
                    }
                    val refreshErr = refreshed.exceptionOrNull()
                    if (refreshErr is SupabaseHttpException && refreshErr.httpCode in listOf(400, 401)) {
                        preferences.clearSession()
                        return
                    }
                } else {
                    preferences.clearSession()
                    return
                }
            }
            // Network error or temporary server issue — keep the stored session intact
            val isAdmin = runCatching {
                supabase.verifyServerAdminRole(stored.accessToken, stored.userId)
            }.getOrDefault(stored.isAdminVerified)
            preferences.updateAdminVerified(isAdmin)
            runCatching { syncUserDataFromSupabase(stored) }
                .onFailure { Log.w("MangaRepository", "User data sync skipped: ${it.message}") }
            if (isAdmin) {
                runCatching { syncAdminDataFromSupabase(stored.accessToken) }
                    .onFailure { Log.w("MangaRepository", "Admin data sync skipped: ${it.message}") }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e("MangaRepository", "restoreAndRefreshSessionIfNeeded error: ${t.message}", t)
        }
    }

    private suspend fun syncPublicCatalogFromSupabase() {
        val token = runCatching { preferences.getSessionSnapshot().accessToken.ifBlank { null } }.getOrNull()

        // 1. Categories (isolated per-table + per-row guards)
        try {
            supabase.getTable(
                "categories",
                mapOf("select" to "*", "order" to "sort_order.asc"),
                token
            ).onSuccess { arr ->
                val seenSlugs = mutableSetOf<String>()
                val mapped = buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = SafeJson.string(o, "id")
                        val slug = SafeJson.string(o, "slug").lowercase()
                        if (id.isBlank() || slug.isBlank() || !seenSlugs.add(slug)) continue
                        add(
                            CategoryEntity(
                                id = id,
                                slug = slug,
                                nameAr = SafeJson.string(o, "name_ar", slug),
                                nameEn = SafeJson.string(o, "name_en", slug),
                                nameFr = SafeJson.string(o, "name_fr", slug),
                                description = SafeJson.string(o, "description"),
                                sortOrder = SafeJson.int(o, "sort_order", i)
                            )
                        )
                    }
                }
                if (mapped.isNotEmpty()) {
                    try {
                        categoryDao.upsertAll(mapped)
                    } catch (e: Throwable) {
                        Log.w("MangaRepository", "Batch category upsert fallback: ${e.message}")
                        mapped.forEach { cat -> runCatching { categoryDao.upsert(cat) } }
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w("MangaRepository", "Failed to sync categories safely: ${t.message}")
        }

        // 2. Approved Manga (isolated per-table + per-row guards)
        val fetchedMangaIds = mutableSetOf<String>()
        try {
            supabase.getTable(
                "manga",
                mapOf(
                    "select" to "*",
                    "approval_status" to "eq.approved",
                    "order" to "updated_at.desc",
                    "limit" to "200"
                ),
                token
            ).onSuccess { arr ->
                val seenSourceExt = mutableSetOf<String>()
                val mapped = buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val entity = runCatching { o.toMangaEntity() }.getOrNull() ?: continue
                        if (entity.id.isBlank() || entity.title.isBlank()) continue
                        val src = entity.sourceId
                        val ext = entity.externalId
                        if (!src.isNullOrBlank() && !ext.isNullOrBlank()) {
                            val pairKey = "$src::$ext"
                            if (!seenSourceExt.add(pairKey)) continue
                        }
                        fetchedMangaIds.add(entity.id)
                        add(entity)
                    }
                }
                if (mapped.isNotEmpty()) {
                    try {
                        mangaDao.upsertAll(mapped)
                    } catch (e: Throwable) {
                        Log.w("MangaRepository", "Batch manga upsert fallback: ${e.message}")
                        mapped.forEach { m -> runCatching { mangaDao.upsert(m) } }
                    }
                }
            }.onFailure { err ->
                Log.w("MangaRepository", "Failed to sync approved manga from Supabase: ${err.message}")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w("MangaRepository", "Failed to parse/save manga safely: ${t.message}")
        }

        // 3. Approved Chapters (isolated per-table + per-row guards + FK protection)
        try {
            supabase.getTable(
                "chapters",
                mapOf(
                    "select" to "*",
                    "approval_status" to "eq.approved",
                    "order" to "published_at.desc",
                    "limit" to "500"
                ),
                token
            ).onSuccess { arr ->
                val existingMangaCache = mutableMapOf<String, Boolean>()
                val mapped = buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val mangaId = SafeJson.string(o, "manga_id")
                        val chId = SafeJson.string(o, "id")
                        if (mangaId.isBlank() || chId.isBlank()) continue
                        val mangaExists = existingMangaCache.getOrPut(mangaId) {
                            mangaId in fetchedMangaIds || (runCatching { mangaDao.getMangaById(mangaId) != null }.getOrDefault(false))
                        }
                        if (!mangaExists) continue
                        val rawNum = SafeJson.double(o, "chapter_number", 1.0)
                        val safeNum = if (rawNum.isFinite() && rawNum >= 0.0) rawNum else 0.0
                        add(
                            ChapterEntity(
                                id = chId,
                                mangaId = mangaId,
                                chapterNumber = safeNum,
                                title = SafeJson.string(o, "title"),
                                language = SafeJson.string(o, "language", "ar").ifBlank { "ar" },
                                pagesCount = SafeJson.int(o, "pages_count", 0).coerceAtLeast(0),
                                viewsCount = SafeJson.long(o, "views_count", 0L).coerceAtLeast(0L),
                                approvalStatus = SafeJson.string(o, "approval_status", "approved"),
                                sourceId = SafeJson.nullableString(o, "source_id"),
                                externalId = SafeJson.nullableString(o, "external_id"),
                                externalUrl = SafeJson.safeImageUrl(SafeJson.string(o, "external_url")),
                                publishedAt = parseIsoMillis(SafeJson.string(o, "published_at"))
                            )
                        )
                    }
                }
                if (mapped.isNotEmpty()) {
                    try {
                        chapterDao.upsertAll(mapped)
                    } catch (e: Throwable) {
                        Log.w("MangaRepository", "Batch chapter upsert fallback: ${e.message}")
                        mapped.forEach { ch -> runCatching { chapterDao.upsert(ch) } }
                    }
                    // Recompute distinct chapter counts locally so cards stay accurate
                    mapped.map { it.mangaId }.distinct().forEach { mid ->
                        runCatching {
                            val count = chapterDao.countForManga(mid)
                            val latestAt = chapterDao.latestPublishedAtForManga(mid) ?: System.currentTimeMillis()
                            mangaDao.updateChapterStats(mid, count, latestAt)
                        }
                    }
                }
            }.onFailure { err ->
                Log.w("MangaRepository", "Failed to sync approved chapters from Supabase: ${err.message}")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w("MangaRepository", "Failed to parse/save chapters safely: ${t.message}")
        }
    }

    fun observeMangaIdsWithLanguage(language: String): Flow<Set<String>> =
        chapterDao.observeMangaIdsWithLanguage(language.trim().lowercase()).map { it.toSet() }

    private suspend fun syncUserDataFromSupabase(session: StoredSession) {
        runCatching { fetchAndApplyOwnProfile(session) }
            .onFailure { Log.w("MangaRepository", "Own profile sync skipped: ${it.message}") }
        runCatching {
            supabase.getTable(
                "favorites",
                mapOf("select" to "*", "user_id" to "eq.${session.userId}"),
                session.accessToken
            ).onSuccess { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val mangaId = SafeJson.string(o, "manga_id")
                    if (mangaId.isBlank()) continue
                    runCatching {
                        activityDao.upsertFavorite(
                            FavoriteEntity(
                                userId = session.userId,
                                mangaId = mangaId,
                                isFavorite = true,
                                isFollowing = SafeJson.bool(o, "is_following", true),
                                createdAt = parseIsoMillis(SafeJson.string(o, "created_at"))
                            )
                        )
                    }
                }
            }
        }
        runCatching {
            supabase.getTable(
                "notifications",
                mapOf("select" to "*", "user_id" to "eq.${session.userId}", "order" to "created_at.desc"),
                session.accessToken
            ).onSuccess { arr ->
                val list = buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = SafeJson.string(o, "id")
                        if (id.isBlank()) continue
                        add(
                            NotificationEntity(
                                id = id,
                                userId = session.userId,
                                mangaId = SafeJson.nullableString(o, "manga_id"),
                                chapterId = SafeJson.nullableString(o, "chapter_id"),
                                title = SafeJson.string(o, "title"),
                                body = SafeJson.string(o, "body"),
                                isRead = SafeJson.bool(o, "is_read", false),
                                createdAt = parseIsoMillis(SafeJson.string(o, "created_at"))
                            )
                        )
                    }
                }
                if (list.isNotEmpty()) {
                    runCatching { activityDao.upsertNotifications(list) }
                }
            }
        }
    }

    private suspend fun syncAdminDataFromSupabase(accessToken: String) {
        runCatching {
            supabase.getTable("sources", mapOf("select" to "*"), accessToken).onSuccess { arr ->
                val list = buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = SafeJson.string(o, "id")
                        if (id.isBlank()) continue
                        add(
                            SourceEntity(
                                id = id,
                                name = SafeJson.string(o, "name"),
                                baseUrl = SafeJson.string(o, "base_url"),
                                adapterType = SafeJson.string(o, "adapter_type", "custom_json"),
                                apiEndpoint = SafeJson.string(o, "api_endpoint"),
                                authHeaderName = SafeJson.string(o, "auth_header_name"),
                                scheduleHours = SafeJson.int(o, "schedule_hours", 24).coerceAtLeast(1),
                                termsConfirmed = SafeJson.bool(o, "terms_confirmed", false),
                                enabled = SafeJson.bool(o, "enabled", true),
                                lastStatus = SafeJson.string(o, "last_status", "idle"),
                                lastLatencyMs = if (o.isNull("last_latency_ms")) null else SafeJson.int(o, "last_latency_ms"),
                                lastError = SafeJson.nullableString(o, "last_error")
                            )
                        )
                    }
                }
                if (list.isNotEmpty()) runCatching { adminDao.upsertSources(list) }
            }
        }
        runCatching {
            supabase.getTable("pending_content", mapOf("select" to "*", "order" to "created_at.desc"), accessToken)
                .onSuccess { arr ->
                    val seenSrcExt = mutableSetOf<String>()
                    val list = buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val id = SafeJson.string(o, "id")
                            if (id.isBlank()) continue
                            val srcId = SafeJson.nullableString(o, "source_id")
                            val extId = SafeJson.string(o, "external_id")
                            if (!srcId.isNullOrBlank() && extId.isNotBlank()) {
                                if (!seenSrcExt.add("$srcId::$extId")) continue
                            }
                            val pagesArr = o.optJSONArray("page_urls") ?: JSONArray()
                            val pageList = buildList {
                                for (p in 0 until pagesArr.length()) {
                                    val url = SafeJson.safeImageUrl(pagesArr.optString(p))
                                    if (url.isNotBlank()) add(url)
                                }
                            }
                            add(
                                PendingContentEntity(
                                    id = id,
                                    sourceId = srcId,
                                    jobId = SafeJson.nullableString(o, "job_id"),
                                    externalId = extId,
                                    contentType = SafeJson.string(o, "content_type", "manga"),
                                    title = SafeJson.string(o, "title"),
                                    description = SafeJson.string(o, "description"),
                                    coverUrl = SafeJson.safeImageUrl(SafeJson.string(o, "cover_url")),
                                    author = SafeJson.string(o, "author"),
                                    artist = SafeJson.string(o, "artist"),
                                    categoriesText = SafeJson.string(o, "categories_text"),
                                    licenseNote = SafeJson.string(o, "license_note"),
                                    pageUrlsCsv = pageList.joinToString("\n"),
                                    status = SafeJson.string(o, "status", "pending"),
                                    rejectionReason = SafeJson.nullableString(o, "rejection_reason"),
                                    publishedMangaId = SafeJson.nullableString(o, "published_manga_id"),
                                    createdAt = parseIsoMillis(SafeJson.string(o, "created_at"))
                                )
                            )
                        }
                    }
                    if (list.isNotEmpty()) runCatching { adminDao.upsertPendingAll(list) }
                }
        }
        runCatching {
            supabase.getTable("import_jobs", mapOf("select" to "*", "order" to "started_at.desc", "limit" to "50"), accessToken)
                .onSuccess { arr ->
                    val list = buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val id = SafeJson.string(o, "id")
                            if (id.isBlank()) continue
                            add(
                                ImportJobEntity(
                                    id = id,
                                    sourceId = SafeJson.nullableString(o, "source_id"),
                                    status = SafeJson.string(o, "status", "completed"),
                                    itemsFetched = SafeJson.int(o, "items_fetched", 0),
                                    itemsQueued = SafeJson.int(o, "items_queued", 0),
                                    duplicatesSkipped = SafeJson.int(o, "duplicates_skipped", 0),
                                    errorMessage = SafeJson.nullableString(o, "error_message"),
                                    startedAt = parseIsoMillis(SafeJson.string(o, "started_at")),
                                    finishedAt = if (o.isNull("finished_at")) null else parseIsoMillis(SafeJson.string(o, "finished_at"))
                                )
                            )
                        }
                    }
                    if (list.isNotEmpty()) runCatching { adminDao.upsertImportJobs(list) }
                }
        }
        runCatching {
            supabase.getTable("profiles", mapOf("select" to "*"), accessToken).onSuccess { arr ->
                val list = buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = SafeJson.string(o, "id")
                        if (id.isBlank()) continue
                        add(
                            ProfileEntity(
                                id = id,
                                username = SafeJson.string(o, "username"),
                                displayName = SafeJson.string(o, "display_name"),
                                avatarUrl = SafeJson.safeImageUrl(SafeJson.string(o, "avatar_url")),
                                bio = SafeJson.string(o, "bio"),
                                preferredLanguage = SafeJson.string(o, "preferred_language", "ar"),
                                readingDirection = SafeJson.string(o, "reading_direction", "vertical")
                            )
                        )
                    }
                }
                if (list.isNotEmpty()) runCatching { adminDao.upsertProfiles(list) }
            }
        }
    }

    // ------------------------------------------------------------------------
    // AUTH
    // ------------------------------------------------------------------------
    /**
     * Loads the signed-in user's authoritative row from public.profiles so custom display_name,
     * bio, and avatar_url are NEVER overwritten by stale Google auth.users.user_metadata.
     */
    private suspend fun fetchAndApplyOwnProfile(session: StoredSession): StoredSession {
        if (!session.isSignedIn) return session
        var merged = session
        supabase.getTable(
            table = "profiles",
            queryParams = mapOf(
                "select" to "id,display_name,bio,avatar_url",
                "id" to "eq.${session.userId}",
                "limit" to "1"
            ),
            bearerToken = session.accessToken
        ).onSuccess { arr ->
            if (arr.length() > 0) {
                val o = arr.optJSONObject(0) ?: return@onSuccess
                val dbName = o.optString("display_name").takeIf { !o.isNull("display_name") }.orEmpty()
                val dbBio = o.optString("bio").takeIf { !o.isNull("bio") }.orEmpty()
                val dbAvatar = o.optString("avatar_url").takeIf { !o.isNull("avatar_url") }.orEmpty()
                merged = session.copy(
                    displayName = dbName.ifBlank { session.displayName },
                    bio = dbBio,
                    avatarUrl = dbAvatar.ifBlank { session.avatarUrl }
                )
                preferences.saveSession(merged)
                adminDao.upsertProfile(
                    ProfileEntity(
                        id = merged.userId,
                        displayName = merged.displayName,
                        bio = merged.bio,
                        avatarUrl = merged.avatarUrl
                    )
                )
            }
        }
        return merged
    }

    private suspend fun finalizeAuthSession(auth: AuthResultData): StoredSession {
        val existing = preferences.getSessionSnapshot().takeIf { it.userId == auth.userId }
        // Save session immediately so DB hiccups in public.profiles never cancel a successful login,
        // while preserving any locally saved custom profile values until public.profiles responds.
        val isAdmin = supabase.verifyServerAdminRole(auth.accessToken, auth.userId)
        val initialSession = StoredSession(
            accessToken = auth.accessToken,
            refreshToken = auth.refreshToken,
            userId = auth.userId,
            email = auth.email,
            displayName = existing?.displayName?.ifBlank { auth.displayName } ?: auth.displayName,
            bio = existing?.bio.orEmpty(),
            avatarUrl = existing?.avatarUrl?.ifBlank { auth.avatarUrl } ?: auth.avatarUrl,
            isAdminVerified = isAdmin
        )
        preferences.saveSession(initialSession)
        adminDao.upsertProfile(
            ProfileEntity(
                id = initialSession.userId,
                displayName = initialSession.displayName,
                bio = initialSession.bio,
                avatarUrl = initialSession.avatarUrl
            )
        )
        // Ensure public.profiles row exists without duplicates (non-fatal if DB rejects)
        runCatching {
            supabase.ensureProfileRow(
                accessToken = auth.accessToken,
                userId = auth.userId,
                email = auth.email,
                displayName = auth.displayName,
                avatarUrl = auth.avatarUrl
            )
        }
        val session = runCatching { fetchAndApplyOwnProfile(initialSession) }.getOrDefault(initialSession)
        runCatching { syncUserDataFromSupabase(session) }
        if (isAdmin) {
            runCatching { syncAdminDataFromSupabase(session.accessToken) }
        }
        return session
    }

    suspend fun signIn(email: String, password: String): Result<StoredSession> {
        val result = supabase.signIn(email, password)
        return result.map { auth -> finalizeAuthSession(auth) }
    }

    suspend fun signInWithGoogle(idToken: String, rawNonce: String): Result<StoredSession> {
        val result = supabase.signInWithGoogleIdToken(idToken, rawNonce)
        return result.map { auth -> finalizeAuthSession(auth) }
    }

    /**
     * Generates a PKCE S256 verifier + challenge, stores the verifier securely in DataStore
     * (surviving Activity death while Chrome Custom Tabs is open), and builds the Supabase Google OAuth URL.
     */
    suspend fun prepareGoogleOAuthUrl(): String {
        val verifier = GoogleSignInHelper.generatePkceVerifier()
        val challenge = GoogleSignInHelper.generatePkceChallenge(verifier)
        preferences.savePendingPkceVerifier(verifier)
        return SupabaseConfig.buildGoogleOAuthUrl(codeChallenge = challenge)
    }

    suspend fun handleOAuthCallback(uri: Uri): Result<StoredSession> {
        val params = linkedMapOf<String, String>()
        listOfNotNull(uri.encodedQuery, uri.encodedFragment).forEach { part ->
            part.split("&").forEach { pair ->
                if (pair.isNotBlank()) {
                    val idx = pair.indexOf('=')
                    if (idx > 0) {
                        val k = URLDecoder.decode(pair.substring(0, idx), Charsets.UTF_8.name())
                        val v = URLDecoder.decode(pair.substring(idx + 1), Charsets.UTF_8.name())
                        params[k] = v
                    }
                }
            }
        }
        Log.i(
            GoogleSignInHelper.LOG_TAG,
            "OAuth callback received | scheme=${uri.scheme} | host=${uri.host} | paramKeys=${params.keys.joinToString(",")}"
        )
        val errDesc = params["error_description"] ?: params["error"]
        if (!errDesc.isNullOrBlank()) {
            Log.e(GoogleSignInHelper.LOG_TAG, "OAuth callback returned error: $errDesc")
            val localized = SupabaseErrorTranslator.translateHttpError(400, errDesc, params["error"].orEmpty())
            return Result.failure(Exception(localized))
        }
        val accessToken = params["access_token"].orEmpty()
        val refreshToken = params["refresh_token"].orEmpty()
        if (accessToken.isNotBlank()) {
            return supabase.getUserFromAccessToken(accessToken, refreshToken)
                .map { auth -> finalizeAuthSession(auth) }
        }
        val authCode = params["code"].orEmpty()
        if (authCode.isNotBlank()) {
            val verifier = preferences.consumePendingPkceVerifier()
            if (verifier.isBlank()) {
                Log.e(GoogleSignInHelper.LOG_TAG, "PKCE auth code received but saved code_verifier is missing")
                return Result.failure(
                    Exception("انتهت جلسة PKCE المؤقتة. يرجى الضغط على تسجيل الدخول بحساب Google مرة أخرى.")
                )
            }
            return supabase.exchangePkceCode(authCode, verifier)
                .map { auth -> finalizeAuthSession(auth) }
        }
        return Result.failure(Exception("لم يكتمل تسجيل الدخول عبر Google (لم يُعثر على رمز الجلسة أو رمز التحقق)."))
    }

    suspend fun signUp(email: String, password: String, displayName: String): Result<Boolean> {
        val result = supabase.signUp(email, password, displayName)
        return result.map { auth ->
            if (auth != null) {
                finalizeAuthSession(auth)
                true // signed in immediately
            } else {
                false // requires email verification
            }
        }
    }

    suspend fun resetPassword(email: String): Result<Unit> = supabase.resetPassword(email)

    suspend fun signOut() {
        val session = preferences.getSessionSnapshot()
        if (session.accessToken.isNotBlank()) supabase.signOut(session.accessToken)
        preferences.clearSession()
    }

    suspend fun uploadAvatar(uri: Uri): Result<String> {
        val session = preferences.getSessionSnapshot()
        if (!session.isSignedIn) {
            return Result.failure(IllegalStateException("يجب تسجيل الدخول أولاً لرفع الصورة الرمزية."))
        }
        if (!SupabaseConfig.isConfigured) {
            return Result.failure(IllegalStateException("مفتاح SUPABASE_ANON_KEY غير مضاف بعد."))
        }
        val path = "${session.userId}/avatar_${System.currentTimeMillis()}.jpg"
        return supabase.uploadImage(context, "avatars", path, uri, session.accessToken)
    }

    suspend fun updateProfile(displayName: String, bio: String, avatarUrl: String): Result<StoredSession> {
        val session = preferences.getSessionSnapshot()
        if (!session.isSignedIn) {
            return Result.failure(IllegalStateException("يجب تسجيل الدخول أولاً لحفظ الملف الشخصي."))
        }
        if (!SupabaseConfig.isConfigured) {
            return Result.failure(IllegalStateException("مفتاح SUPABASE_ANON_KEY غير مضاف بعد."))
        }

        val cleanName = displayName.trim()
        val cleanBio = bio.trim()
        val cleanAvatar = avatarUrl.trim()

        val payload = JSONObject()
            .put("id", session.userId)
            .put("display_name", cleanName)
            .put("bio", cleanBio)
            .put("avatar_url", if (cleanAvatar.isBlank()) JSONObject.NULL else cleanAvatar)
        if (session.email.isNotBlank()) {
            payload.put("email", session.email.trim())
        }

        var remoteResult = supabase.upsertRow(
            table = "profiles",
            payload = payload,
            bearerToken = session.accessToken,
            onConflict = "id"
        )
        // Graceful fallback only if remote schema lacks email column
        val firstErr = remoteResult.exceptionOrNull()
        if (firstErr is SupabaseHttpException &&
            firstErr.httpCode == 400 &&
            firstErr.rawMessage.lowercase().contains("email")
        ) {
            payload.remove("email")
            remoteResult = supabase.upsertRow(
                table = "profiles",
                payload = payload,
                bearerToken = session.accessToken,
                onConflict = "id"
            )
        }

        if (remoteResult.isFailure) {
            return Result.failure(remoteResult.exceptionOrNull() ?: Exception("تعذر حفظ الملف الشخصي في Supabase."))
        }

        val rows = remoteResult.getOrThrow()
        if (rows.length() == 0) {
            return Result.failure(
                IllegalStateException("لم يتم حفظ التعديل في public.profiles. تحقق من سياسات RLS على INSERT وUPDATE.")
            )
        }

        val savedRow = rows.optJSONObject(0)
        val savedName = savedRow?.optString("display_name")?.takeIf { !savedRow.isNull("display_name") } ?: cleanName
        val savedBio = savedRow?.optString("bio")?.takeIf { !savedRow.isNull("bio") } ?: cleanBio
        val savedAvatar = savedRow?.optString("avatar_url")?.takeIf { !savedRow.isNull("avatar_url") } ?: cleanAvatar

        val updatedSession = session.copy(
            displayName = savedName,
            bio = savedBio,
            avatarUrl = savedAvatar
        )
        preferences.saveSession(updatedSession)
        adminDao.upsertProfile(
            ProfileEntity(
                id = session.userId,
                displayName = savedName,
                bio = savedBio,
                avatarUrl = savedAvatar
            )
        )
        return Result.success(updatedSession)
    }

    // ------------------------------------------------------------------------
    // USER ACTIVITY (Favorites, Follow, History, Ratings, Comments, Reports)
    // ------------------------------------------------------------------------
    suspend fun toggleFavorite(userId: String, mangaId: String) {
        val existing = activityDao.getFavorite(userId, mangaId)
        val nextFav = !(existing?.isFavorite ?: false)
        val nextFollow = existing?.isFollowing ?: false
        if (!nextFav && !nextFollow) {
            activityDao.deleteFavorite(userId, mangaId)
        } else {
            activityDao.upsertFavorite(
                FavoriteEntity(userId = userId, mangaId = mangaId, isFavorite = nextFav, isFollowing = nextFollow)
            )
        }
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && SupabaseConfig.isConfigured) {
            if (!nextFav && !nextFollow) {
                supabase.deleteRow("favorites", mapOf("user_id" to "eq.${session.userId}", "manga_id" to "eq.$mangaId"), session.accessToken)
            } else {
                supabase.upsertRow(
                    "favorites",
                    JSONObject().put("user_id", session.userId).put("manga_id", mangaId).put("is_following", nextFollow),
                    session.accessToken,
                    onConflict = "user_id,manga_id"
                )
            }
        }
    }

    suspend fun toggleFollow(userId: String, mangaId: String) {
        val existing = activityDao.getFavorite(userId, mangaId)
        val nextFav = existing?.isFavorite ?: false
        val nextFollow = !(existing?.isFollowing ?: false)
        if (!nextFav && !nextFollow) {
            activityDao.deleteFavorite(userId, mangaId)
        } else {
            activityDao.upsertFavorite(
                FavoriteEntity(userId = userId, mangaId = mangaId, isFavorite = nextFav, isFollowing = nextFollow)
            )
        }
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && SupabaseConfig.isConfigured) {
            supabase.upsertRow(
                "favorites",
                JSONObject().put("user_id", session.userId).put("manga_id", mangaId).put("is_following", nextFollow),
                session.accessToken,
                onConflict = "user_id,manga_id"
            )
        }
    }

    suspend fun recordMangaView(mangaId: String) {
        mangaDao.incrementViews(mangaId)
    }

    suspend fun saveReadingProgress(
        userId: String,
        mangaId: String,
        chapterId: String,
        chapterNumber: Double,
        chapterTitle: String,
        lastPage: Int,
        totalPages: Int
    ) {
        val safeTotal = totalPages.coerceAtLeast(1)
        val safePage = lastPage.coerceIn(1, safeTotal)
        val pct = (safePage.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
        activityDao.upsertHistory(
            ReadingHistoryEntity(
                userId = userId,
                mangaId = mangaId,
                chapterId = chapterId,
                chapterNumber = chapterNumber,
                chapterTitle = chapterTitle,
                lastPage = safePage,
                totalPages = safeTotal,
                progressPercent = pct,
                updatedAt = System.currentTimeMillis()
            )
        )
        preferences.markChapterRead(userId, chapterId)
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && SupabaseConfig.isConfigured) {
            val remoteChapterId = toRemoteUuid(chapterId, null)
            supabase.upsertRow(
                "reading_history",
                JSONObject()
                    .put("user_id", session.userId)
                    .put("manga_id", mangaId)
                    .put("chapter_id", remoteChapterId)
                    .put("last_page", safePage)
                    .put("total_pages", safeTotal)
                    .put("progress_percent", pct),
                session.accessToken,
                onConflict = "user_id,manga_id"
            )
        }
    }

    suspend fun clearReadingHistory(userId: String) {
        activityDao.clearHistory(userId)
    }

    suspend fun submitRating(userId: String, mangaId: String, score: Int) {
        val clamped = score.coerceIn(1, 5)
        activityDao.upsertRating(RatingEntity(userId, mangaId, clamped))
        val ratings = activityDao.getRatingsForManga(mangaId)
        val avg = if (ratings.isEmpty()) 0f else ratings.map { it.score }.average().toFloat()
        mangaDao.updateRating(mangaId, avg, ratings.size)
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && SupabaseConfig.isConfigured) {
            supabase.upsertRow(
                "ratings",
                JSONObject().put("user_id", session.userId).put("manga_id", mangaId).put("score", clamped),
                session.accessToken,
                onConflict = "user_id,manga_id"
            )
        }
    }

    suspend fun addComment(userId: String, authorName: String, mangaId: String, body: String, chapterId: String? = null) {
        val clean = body.trim()
        if (clean.isEmpty()) return
        val entity = CommentEntity(
            id = UUID.randomUUID().toString(),
            mangaId = mangaId,
            chapterId = chapterId,
            userId = userId,
            authorName = authorName.ifBlank { "Reader" },
            body = clean
        )
        activityDao.upsertComment(entity)
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && SupabaseConfig.isConfigured) {
            supabase.upsertRow(
                "comments",
                JSONObject()
                    .put("id", entity.id)
                    .put("manga_id", mangaId)
                    .put("user_id", session.userId)
                    .put("body", clean),
                session.accessToken
            )
        }
    }

    suspend fun deleteComment(commentId: String) {
        activityDao.deleteCommentById(commentId)
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && SupabaseConfig.isConfigured) {
            supabase.deleteRow("comments", mapOf("id" to "eq.$commentId"), session.accessToken)
        }
    }

    suspend fun submitReport(
        userId: String,
        mangaId: String?,
        mangaTitle: String,
        chapterId: String?,
        chapterNumber: Double?,
        reportType: String,
        description: String
    ) {
        val report = ReportEntity(
            id = UUID.randomUUID().toString(),
            userId = userId,
            mangaId = mangaId,
            mangaTitle = mangaTitle,
            chapterId = chapterId,
            chapterNumber = chapterNumber,
            reportType = reportType,
            description = description.trim()
        )
        adminDao.upsertReport(report)
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && SupabaseConfig.isConfigured) {
            val payload = JSONObject()
                .put("id", report.id)
                .put("user_id", session.userId)
                .put("report_type", reportType)
                .put("description", report.description)
            if (mangaId != null) payload.put("manga_id", mangaId)
            if (chapterId != null) payload.put("chapter_id", chapterId)
            supabase.upsertRow("reports", payload, session.accessToken)
        }
    }

    suspend fun markNotificationRead(id: String) = activityDao.markNotificationRead(id)
    suspend fun markAllNotificationsRead(userId: String) = activityDao.markAllNotificationsRead(userId)

    // ------------------------------------------------------------------------
    // ADMIN: MANGA, CHAPTERS, PAGES, CATEGORIES, REPORTS
    // ------------------------------------------------------------------------
    suspend fun upsertManga(item: MangaEntity, coverUri: Uri? = null): Result<MangaEntity> {
        var finalCover = item.coverUrl
        val session = preferences.getSessionSnapshot()
        if (coverUri != null) {
            finalCover = if (session.isSignedIn && SupabaseConfig.isConfigured) {
                supabase.uploadImage(context, "covers", "${item.id}.jpg", coverUri, session.accessToken)
                    .getOrDefault(coverUri.toString())
            } else {
                coverUri.toString()
            }
        }
        val saved = item.copy(coverUrl = finalCover, updatedAt = System.currentTimeMillis())
        mangaDao.upsert(saved)
        if (session.isSignedIn && session.isAdminVerified && SupabaseConfig.isConfigured) {
            val remoteRes = upsertMangaRemote(saved, session.accessToken)
            if (remoteRes.isFailure) {
                val err = remoteRes.exceptionOrNull()
                Log.w("MangaRepository", "Remote upsertManga failed for ${saved.id}: ${err?.message}")
                return Result.failure(err ?: IllegalStateException("Supabase manga sync failed"))
            }
        }
        return Result.success(saved)
    }

    internal suspend fun upsertMangaRemote(saved: MangaEntity, accessToken: String): Result<Unit> {
        val fullRes = supabase.upsertRow("manga", saved.toJson(), accessToken, onConflict = "id")
        if (fullRes.isSuccess) return Result.success(Unit)
        val errMsg = fullRes.exceptionOrNull()?.message.orEmpty()
        val isMissingColumn = errMsg.contains("42703") ||
            errMsg.contains("origin_country", ignoreCase = true) ||
            errMsg.contains("original_language", ignoreCase = true) ||
            errMsg.contains("does not exist", ignoreCase = true) ||
            errMsg.contains("column", ignoreCase = true)
        if (!isMissingColumn) {
            return Result.failure(fullRes.exceptionOrNull() ?: IllegalStateException("Supabase upsert failed"))
        }
        // Fallback payload without newer optional columns so publishing still works before SQL migration runs
        return supabase.upsertRow("manga", saved.toLegacyJson(), accessToken, onConflict = "id")
            .map { Unit }
    }

    internal suspend fun upsertChapterRemote(chapter: ChapterEntity, accessToken: String): Result<Unit> {
        val remoteId = toRemoteUuid(chapter.id, chapter.externalId)
        val payload = JSONObject()
            .put("id", remoteId)
            .put("manga_id", chapter.mangaId)
            .put("chapter_number", chapter.chapterNumber)
            .put("title", chapter.title)
            .put("language", chapter.language.ifBlank { "ar" })
            .put("pages_count", chapter.pagesCount)
            .put("approval_status", chapter.approvalStatus.ifBlank { "approved" })
            .put("external_id", chapter.externalId.orEmpty())
            .put("external_url", chapter.externalUrl)
        val res = supabase.upsertRow("chapters", payload, accessToken, onConflict = "id")
        if (res.isSuccess) return Result.success(Unit)
        val msg = res.exceptionOrNull()?.message.orEmpty()
        if (msg.contains("external_url", ignoreCase = true) || msg.contains("42703")) {
            val legacy = JSONObject()
                .put("id", remoteId)
                .put("manga_id", chapter.mangaId)
                .put("chapter_number", chapter.chapterNumber)
                .put("title", chapter.title)
                .put("language", chapter.language.ifBlank { "ar" })
                .put("pages_count", chapter.pagesCount)
                .put("approval_status", chapter.approvalStatus.ifBlank { "approved" })
            return supabase.upsertRow("chapters", legacy, accessToken, onConflict = "id").map { Unit }
        }
        return Result.failure(res.exceptionOrNull() ?: IllegalStateException("Supabase chapter upsert failed"))
    }

    suspend fun deleteManga(id: String) {
        mangaDao.deleteById(id)
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && session.isAdminVerified && SupabaseConfig.isConfigured) {
            supabase.deleteRow("manga", mapOf("id" to "eq.$id"), session.accessToken)
        }
    }

    suspend fun upsertChapterWithPages(
        chapter: ChapterEntity,
        pageUrls: List<String>,
        localImageUris: List<Uri> = emptyList()
    ): Result<ChapterEntity> {
        val session = preferences.getSessionSnapshot()
        val resolvedUrls = pageUrls.filter { UrlSecurityValidator.isSafeDisplayUrl(it) }.toMutableList()
        localImageUris.forEachIndexed { idx, uri ->
            val uploaded = if (session.isSignedIn && SupabaseConfig.isConfigured) {
                supabase.uploadImage(
                    context,
                    "pages",
                    "${chapter.id}/p_${idx + 1}.jpg",
                    uri,
                    session.accessToken
                ).getOrDefault(uri.toString())
            } else {
                uri.toString()
            }
            resolvedUrls.add(uploaded)
        }

        val savedChapter = chapter.copy(pagesCount = resolvedUrls.size, publishedAt = System.currentTimeMillis())
        chapterDao.upsert(savedChapter)
        chapterDao.deletePagesForChapter(savedChapter.id)
        val pageEntities = resolvedUrls.mapIndexed { index, url ->
            ChapterPageEntity(
                id = "${savedChapter.id}_p${index + 1}",
                chapterId = savedChapter.id,
                pageNumber = index + 1,
                imageUrl = url
            )
        }
        if (pageEntities.isNotEmpty()) chapterDao.upsertPages(pageEntities)
        val total = chapterDao.countForManga(chapter.mangaId)
        mangaDao.updateChapterStats(chapter.mangaId, total, savedChapter.publishedAt)

        // Create local notification for followers
        val manga = mangaDao.getMangaById(chapter.mangaId)
        if (manga != null) {
            val uid = session.userId.ifBlank { "local" }
            activityDao.upsertNotification(
                NotificationEntity(
                    id = UUID.randomUUID().toString(),
                    userId = uid,
                    mangaId = manga.id,
                    chapterId = savedChapter.id,
                    title = "${manga.title}",
                    body = "Ch. ${formatChapterNumber(savedChapter.chapterNumber)} · ${savedChapter.title}"
                )
            )
        }

        if (session.isSignedIn && session.isAdminVerified && SupabaseConfig.isConfigured) {
            upsertChapterRemote(savedChapter, session.accessToken).onFailure { err ->
                Log.w("MangaRepository", "Remote chapter upsert failed: ${err.message}")
            }
        }
        return Result.success(savedChapter)
    }

    suspend fun deleteChapter(chapter: ChapterEntity) {
        chapterDao.deleteById(chapter.id)
        val count = chapterDao.countForManga(chapter.mangaId)
        mangaDao.updateChapterStats(chapter.mangaId, count, System.currentTimeMillis())
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && session.isAdminVerified && SupabaseConfig.isConfigured) {
            supabase.deleteRow("chapters", mapOf("id" to "eq.${chapter.id}"), session.accessToken)
        }
    }

    suspend fun upsertCategory(category: CategoryEntity) {
        categoryDao.upsert(category)
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && session.isAdminVerified && SupabaseConfig.isConfigured) {
            supabase.upsertRow(
                "categories",
                JSONObject()
                    .put("id", category.id)
                    .put("slug", category.slug)
                    .put("name_ar", category.nameAr)
                    .put("name_en", category.nameEn)
                    .put("name_fr", category.nameFr)
                    .put("sort_order", category.sortOrder),
                session.accessToken,
                onConflict = "id"
            )
        }
    }

    suspend fun deleteCategory(id: String) = categoryDao.deleteById(id)

    suspend fun updateReportStatus(report: ReportEntity, newStatus: String) {
        adminDao.updateReport(report.copy(status = newStatus, resolvedAt = System.currentTimeMillis()))
    }

    // ------------------------------------------------------------------------
    // SOURCES MANAGER & APPROVAL WORKFLOW (Pending -> Approved/Rejected/Failed)
    // ------------------------------------------------------------------------
    suspend fun upsertSource(source: SourceEntity) {
        adminDao.upsertSource(source.copy(updatedAt = System.currentTimeMillis()))
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && session.isAdminVerified && SupabaseConfig.isConfigured) {
            supabase.upsertRow(
                "sources",
                JSONObject()
                    .put("id", source.id)
                    .put("name", source.name)
                    .put("base_url", source.baseUrl)
                    .put("adapter_type", source.adapterType)
                    .put("api_endpoint", source.apiEndpoint)
                    .put("schedule_hours", source.scheduleHours)
                    .put("terms_confirmed", source.termsConfirmed)
                    .put("enabled", source.enabled),
                session.accessToken,
                onConflict = "id"
            )
        }
    }

    suspend fun deleteSource(id: String) {
        adminDao.deleteSourceById(id)
    }

    suspend fun testSourceConnection(source: SourceEntity): PingResult {
        val result = importer.testSource(source)
        adminDao.upsertSource(
            source.copy(
                lastCheckedAt = System.currentTimeMillis(),
                lastStatus = if (result.ok) "ok" else "error",
                lastLatencyMs = result.latencyMs.toInt(),
                lastError = if (result.ok) null else result.message,
                updatedAt = System.currentTimeMillis()
            )
        )
        return result
    }

    suspend fun addInternetArchivePreset(): SourceEntity {
        val preset = SourceEntity(
            id = "src-internet-archive-pd",
            name = "Internet Archive (Public Domain Comics)",
            baseUrl = SourceImporterEngine.INTERNET_ARCHIVE_BASE_URL,
            adapterType = "internet_archive",
            apiEndpoint = SourceImporterEngine.INTERNET_ARCHIVE_SEARCH_URL,
            scheduleHours = 24,
            termsConfirmed = true,
            enabled = true,
            lastStatus = "idle"
        )
        upsertSource(preset)
        return preset
    }

    suspend fun addGutendexNovelsPreset(): SourceEntity {
        val preset = SourceEntity(
            id = "src-gutendex-novels",
            name = "Gutendex / Project Gutenberg (Novels)",
            baseUrl = SourceImporterEngine.GUTENDEX_BASE_URL,
            adapterType = "gutendex",
            apiEndpoint = SourceImporterEngine.GUTENDEX_NOVELS_URL,
            scheduleHours = 24,
            termsConfirmed = true,
            enabled = true,
            lastStatus = "idle"
        )
        upsertSource(preset)
        return preset
    }

    suspend fun addMangaDexPreset(): SourceEntity {
        val preset = SourceEntity(
            id = SourceImporterEngine.MANGADEX_SOURCE_ID,
            name = "MangaDex (Global Manga · Manhwa · Manhua)",
            baseUrl = SourceImporterEngine.MANGADEX_BASE_URL,
            adapterType = "mangadex",
            apiEndpoint = SourceImporterEngine.MANGADEX_SEARCH_URL,
            scheduleHours = 12,
            termsConfirmed = true,
            enabled = true,
            lastStatus = "idle"
        )
        upsertSource(preset)
        return preset
    }

    suspend fun ensureMangaDexSource(): SourceEntity {
        return adminDao.getSourceById(SourceImporterEngine.MANGADEX_SOURCE_ID)
            ?: addMangaDexPreset()
    }

    suspend fun fetchMangaDexTags(): Result<List<MangaDexTag>> {
        return importer.mangaDexClient.fetchTags()
    }

    /**
     * Bulk-imports real works from the official MangaDex API v5.
     * Supports filtering by country/origin languages (ja/ko/zh/zh-hk), genres/tags, status, sort, and batch size.
     * Never creates mock items or fake covers.
     */
    suspend fun bulkImportFromMangaDex(
        query: String = "",
        originalLanguages: List<String> = emptyList(),
        tagIds: List<String> = emptyList(),
        statuses: List<String> = emptyList(),
        sort: String = "followedCount",
        limit: Int = 20,
        offset: Int = 0,
        publishImmediately: Boolean = false,
        arabicOnly: Boolean = false
    ): ImportJobEntity {
        val source = ensureMangaDexSource()
        val jobId = UUID.randomUUID().toString()
        val runningJob = ImportJobEntity(
            id = jobId,
            sourceId = source.id,
            sourceName = source.name,
            status = "running",
            startedAt = System.currentTimeMillis()
        )
        adminDao.upsertImportJob(runningJob)

        val fetchResult = importer.fetchMangaDexPending(
            source = source,
            jobId = jobId,
            query = query,
            originalLanguages = originalLanguages,
            tagIds = tagIds,
            statuses = statuses,
            sort = sort,
            limit = limit,
            offset = offset,
            arabicOnly = arabicOnly
        )

        if (fetchResult.errorMessage != null && fetchResult.fetchedItems.isEmpty()) {
            val failed = runningJob.copy(
                status = "failed",
                errorMessage = fetchResult.errorMessage,
                finishedAt = System.currentTimeMillis()
            )
            adminDao.upsertImportJob(failed)
            adminDao.upsertSource(source.copy(lastStatus = "error", lastError = fetchResult.errorMessage, lastCheckedAt = System.currentTimeMillis()))
            return failed
        }

        var queued = 0
        var skipped = 0
        val errors = mutableListOf<String>()
        for (item in fetchResult.fetchedItems) {
            val duplicatePending = adminDao.countPendingDuplicate(source.id, item.externalId) > 0
            val duplicateManga = mangaDao.findBySourceExternal(source.id, item.externalId) != null
            if (duplicatePending || duplicateManga) {
                skipped++
                continue
            }
            adminDao.upsertPending(item)
            if (publishImmediately) {
                approvePending(item, arabicOnly = arabicOnly).onFailure { err ->
                    errors.add("${item.title}: ${err.message}")
                }
            }
            queued++
        }

        val completed = runningJob.copy(
            status = if (errors.isEmpty() && fetchResult.errorMessage == null) "completed" else "partial",
            itemsFetched = fetchResult.fetchedItems.size,
            itemsQueued = queued,
            duplicatesSkipped = skipped,
            errorMessage = (listOfNotNull(fetchResult.errorMessage) + errors).take(3).joinToString(" | ").ifBlank { null },
            finishedAt = System.currentTimeMillis()
        )
        adminDao.upsertImportJob(completed)
        adminDao.upsertSource(
            source.copy(
                lastCheckedAt = System.currentTimeMillis(),
                lastStatus = "ok",
                lastError = null
            )
        )
        return completed
    }

    /**
     * Fetches and persists real chapters for a MangaDex-backed manga (Room + Supabase for admins).
     * When [arabicOnly] is true, fetches strictly Arabic (`ar`) chapters and never silently falls back to English.
     */
    suspend fun syncChaptersForManga(manga: MangaEntity, arabicOnly: Boolean = false): Result<Int> = withContext(Dispatchers.IO) {
        val externalId = manga.externalId?.trim().orEmpty()
        val sourceId = manga.sourceId?.trim().orEmpty()
        if (externalId.isBlank() || !isMangaDexSource(sourceId)) {
            return@withContext Result.success(0)
        }
        val fetched = importer.mangaDexClient.fetchAllChapters(
            mangaExternalId = externalId,
            translatedLanguages = if (arabicOnly) listOf("ar") else listOf("ar", "en"),
            arabicOnly = arabicOnly,
            maxChapters = 400
        ).getOrElse { err ->
            return@withContext Result.failure(err)
        }

        var addedCount = 0
        val toInsert = mutableListOf<ChapterEntity>()
        for (dto in fetched) {
            val existing = chapterDao.findBySourceExternal(sourceId, dto.externalId)
            if (existing != null) {
                continue
            }
            val chapterId = "mdx-${dto.externalId}"
            toInsert.add(
                ChapterEntity(
                    id = chapterId,
                    mangaId = manga.id,
                    chapterNumber = dto.chapterNumber,
                    title = dto.title.ifBlank {
                        if (dto.scanlationGroup.isNotBlank()) dto.scanlationGroup else ""
                    },
                    language = dto.language,
                    pagesCount = dto.pagesCount,
                    approvalStatus = "approved",
                    sourceId = sourceId,
                    externalId = dto.externalId,
                    externalUrl = dto.externalUrl,
                    pagesFetchedAt = 0L, // loaded on demand via @Home
                    publishedAt = dto.publishedAt
                )
            )
            addedCount++
        }
        if (toInsert.isNotEmpty()) {
            chapterDao.upsertAll(toInsert)
        }
        val total = chapterDao.countForManga(manga.id)
        val latestAt = chapterDao.latestPublishedAtForManga(manga.id) ?: System.currentTimeMillis()
        mangaDao.updateChapterStats(manga.id, total, latestAt, System.currentTimeMillis())

        // Push newly synced chapters to Supabase so ALL users & new accounts see them
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && session.isAdminVerified && SupabaseConfig.isConfigured && toInsert.isNotEmpty()) {
            toInsert.forEach { ch ->
                upsertChapterRemote(ch, session.accessToken).onFailure { err ->
                    Log.w("MangaRepository", "Remote chapter sync failed for ${ch.id}: ${err.message}")
                }
            }
            val updatedManga = mangaDao.getMangaById(manga.id)
            if (updatedManga != null) {
                upsertMangaRemote(updatedManga, session.accessToken)
            }
        }

        if (addedCount > 0) {
            val uid = session.userId.ifBlank { "local" }
            val fav = activityDao.getFavorite(uid, manga.id)
            if (fav?.isFollowing == true) {
                activityDao.upsertNotification(
                    NotificationEntity(
                        id = UUID.randomUUID().toString(),
                        userId = uid,
                        mangaId = manga.id,
                        title = manga.title,
                        body = "+$addedCount new chapter(s)"
                    )
                )
            }
        }
        Result.success(addedCount)
    }

    /**
     * Dynamically loads (or refreshes expired >12min) real ordered page URLs from MangaDex @Home.
     * For non-MangaDex chapters, returns persisted pages as-is.
     */
    suspend fun ensureChapterPagesLoaded(
        chapterId: String,
        forceRefresh: Boolean = false
    ): Result<List<ChapterPageEntity>> = withContext(Dispatchers.IO) {
        val chapter = chapterDao.getById(chapterId)
            ?: return@withContext Result.failure(IllegalStateException("Chapter not found"))
        val cached = chapterDao.getPages(chapterId)
        val sourceId = chapter.sourceId.orEmpty()
        val extId = chapter.externalId.orEmpty()
        if (!isMangaDexSource(sourceId) || extId.isBlank()) {
            return@withContext Result.success(cached)
        }
        val now = System.currentTimeMillis()
        val isFresh = cached.isNotEmpty() && !forceRefresh && (now - chapter.pagesFetchedAt) < MANGADEX_AT_HOME_TTL_MS
        if (isFresh) {
            return@withContext Result.success(cached)
        }
        val urlsResult = importer.mangaDexClient.fetchChapterPages(extId, preferDataSaver = true)
        return@withContext urlsResult.map { urls ->
            val pages = urls.mapIndexed { idx, url ->
                ChapterPageEntity(
                    id = "${chapter.id}_p${idx + 1}",
                    chapterId = chapter.id,
                    pageNumber = idx + 1,
                    imageUrl = url
                )
            }
            chapterDao.deletePagesForChapter(chapter.id)
            chapterDao.upsertPages(pages)
            chapterDao.updatePagesMeta(chapter.id, pages.size, now)
            pages
        }
    }

    /**
     * Loads pages for a specific chapter without mutating global reader error/loading state.
     */
    suspend fun loadChapterPages(
        chapterId: String,
        forceRefresh: Boolean = false
    ): Result<List<ChapterPageEntity>> = ensureChapterPagesLoaded(chapterId, forceRefresh)

    /**
     * Silently prefetches chapter pages in the background so continuous scrolling stays seamless.
     */
    suspend fun prefetchChapterPages(chapterId: String): Result<List<ChapterPageEntity>> =
        ensureChapterPagesLoaded(chapterId, forceRefresh = false)

    private suspend fun isMangaDexSource(sourceId: String): Boolean {
        if (sourceId.isBlank()) return false
        if (sourceId == SourceImporterEngine.MANGADEX_SOURCE_ID) return true
        return adminDao.getSourceById(sourceId)?.adapterType == "mangadex"
    }

    /**
     * Checks all enabled, terms-confirmed sources and queues newly discovered items into Pending.
     * Creates a local notification when new works are found.
     */
    suspend fun syncEnabledSources(respectSchedule: Boolean): Int {
        val allSources = adminDao.observeSources().first()
        val now = System.currentTimeMillis()
        var totalNew = 0
        for (src in allSources) {
            if (!src.enabled || !src.termsConfirmed) continue
            val elapsedMs = now - (src.lastCheckedAt ?: 0L)
            val intervalMs = src.scheduleHours.coerceAtLeast(1) * 3600_000L
            if (respectSchedule && src.lastCheckedAt != null && elapsedMs < intervalMs) continue
            val job = runImportJob(src, limit = 6)
            totalNew += job.itemsQueued
        }
        if (totalNew > 0) {
            val uid = preferences.getSessionSnapshot().userId.ifBlank { "local" }
            activityDao.upsertNotification(
                NotificationEntity(
                    id = UUID.randomUUID().toString(),
                    userId = uid,
                    title = "MY MANGA · تحديث جديد",
                    body = "تم جلب $totalNew عمل/فصل جديد إلى قائمة المراجعة والمزامنة."
                )
            )
        }
        return totalNew
    }

    /**
     * Runs a real HTTP import job, deduplicates against pending_content and manga,
     * queues new records STRICTLY into Pending (never directly visible to readers),
     * and records outcomes/errors in import_jobs.
     */
    suspend fun runImportJob(source: SourceEntity, limit: Int = 8): ImportJobEntity {
        val jobId = UUID.randomUUID().toString()
        val runningJob = ImportJobEntity(
            id = jobId,
            sourceId = source.id,
            sourceName = source.name,
            status = "running",
            startedAt = System.currentTimeMillis()
        )
        adminDao.upsertImportJob(runningJob)

        val fetchResult = importer.fetchPendingFromSource(source, jobId, limit)
        if (fetchResult.errorMessage != null && fetchResult.fetchedItems.isEmpty()) {
            val failed = runningJob.copy(
                status = "failed",
                errorMessage = fetchResult.errorMessage,
                finishedAt = System.currentTimeMillis()
            )
            adminDao.upsertImportJob(failed)
            adminDao.upsertSource(source.copy(lastStatus = "error", lastError = fetchResult.errorMessage))
            return failed
        }

        var queued = 0
        var skipped = 0
        for (item in fetchResult.fetchedItems) {
            val duplicatePending = adminDao.countPendingDuplicate(source.id, item.externalId) > 0
            val duplicateManga = mangaDao.findBySourceExternal(source.id, item.externalId) != null
            if (duplicatePending || duplicateManga) {
                skipped++
            } else {
                adminDao.upsertPending(item)
                queued++
            }
        }

        val completed = runningJob.copy(
            status = if (fetchResult.errorMessage == null) "completed" else "partial",
            itemsFetched = fetchResult.fetchedItems.size,
            itemsQueued = queued,
            duplicatesSkipped = skipped,
            errorMessage = fetchResult.errorMessage,
            finishedAt = System.currentTimeMillis()
        )
        adminDao.upsertImportJob(completed)
        adminDao.upsertSource(
            source.copy(
                lastCheckedAt = System.currentTimeMillis(),
                lastStatus = "ok",
                lastError = null
            )
        )
        return completed
    }

    suspend fun updatePending(item: PendingContentEntity) = adminDao.upsertPending(item)

    suspend fun approvePending(item: PendingContentEntity, arabicOnly: Boolean = false): Result<MangaEntity> {
        val existingByExt = item.sourceId?.let { srcId ->
            mangaDao.findBySourceExternal(srcId, item.externalId)
        }
        val mangaId = item.publishedMangaId ?: existingByExt?.id ?: UUID.randomUUID().toString()
        val pageUrls = item.pageUrlsCsv.lines().map { it.trim() }.filter { UrlSecurityValidator.isSafeHttpsUrl(it) }
        val isMangaDex = isMangaDexSource(item.sourceId.orEmpty())
        val manga = MangaEntity(
            id = mangaId,
            title = item.title.trim(),
            titleAlt = item.titleAlt.trim(),
            description = item.description.trim(),
            coverUrl = item.coverUrl.trim(),
            bannerUrl = item.coverUrl.trim(),
            author = item.author.trim(),
            artist = item.artist.trim(),
            categoriesCsv = item.categoriesText.trim(),
            status = item.workStatus.ifBlank { "ongoing" },
            contentType = if (item.contentType == "novel") "novel" else "manga",
            originCountry = item.originCountry.trim(),
            originalLanguage = item.originalLanguage.trim(),
            approvalStatus = "approved",
            isFeatured = false,
            chaptersCount = if (pageUrls.isNotEmpty() || item.bodyText.isNotBlank()) 1 else (existingByExt?.chaptersCount ?: 0),
            sourceId = item.sourceId,
            externalId = item.externalId,
            licenseNote = item.licenseNote,
            lastChapterAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        val upsertResult = upsertManga(manga)
        if (isMangaDex) {
            runCatching { syncChaptersForManga(manga, arabicOnly = arabicOnly) }
        } else if (pageUrls.isNotEmpty() || item.bodyText.isNotBlank()) {
            val chapter = ChapterEntity(
                id = "${mangaId}_ch1",
                mangaId = mangaId,
                chapterNumber = 1.0,
                title = if (item.contentType == "novel") "Chapter 1" else "Ch. 1",
                language = "en",
                bodyText = item.bodyText,
                pagesCount = if (pageUrls.isNotEmpty()) pageUrls.size else 1,
                approvalStatus = "approved",
                sourceId = item.sourceId,
                externalId = "${item.externalId}_ch1"
            )
            upsertChapterWithPages(chapter, pageUrls)
        }
        adminDao.upsertPending(
            item.copy(
                status = "approved",
                publishedMangaId = mangaId,
                reviewedAt = System.currentTimeMillis(),
                rejectionReason = null
            )
        )
        if (upsertResult.isFailure) {
            return Result.failure(upsertResult.exceptionOrNull() ?: IllegalStateException("Supabase sync failed"))
        }
        return Result.success(mangaDao.getMangaById(mangaId) ?: manga)
    }

    suspend fun rejectPending(item: PendingContentEntity, reason: String) {
        adminDao.upsertPending(
            item.copy(
                status = "rejected",
                rejectionReason = reason.trim().ifBlank { "Rejected by admin" },
                reviewedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deletePending(id: String) = adminDao.deletePendingById(id)

    private fun JSONObject.toMangaEntity(): MangaEntity {
        val origLang = SafeJson.string(this, "original_language")
        val rawCountry = SafeJson.string(this, "origin_country")
        val resolvedCountry = rawCountry.ifBlank {
            com.example.data.importer.MangaDexClient.mapLanguageToCountry(origLang)
        }
        return MangaEntity(
            id = SafeJson.string(this, "id"),
            title = SafeJson.string(this, "title"),
            titleAlt = SafeJson.string(this, "title_alt"),
            description = SafeJson.string(this, "description"),
            coverUrl = SafeJson.safeImageUrl(SafeJson.string(this, "cover_url")),
            bannerUrl = SafeJson.safeImageUrl(SafeJson.string(this, "banner_url")),
            author = SafeJson.string(this, "author"),
            artist = SafeJson.string(this, "artist"),
            status = SafeJson.string(this, "status", "ongoing"),
            contentType = SafeJson.string(this, "content_type", "manga").lowercase().let { if (it == "novel") "novel" else "manga" },
            originCountry = resolvedCountry,
            originalLanguage = origLang,
            approvalStatus = SafeJson.string(this, "approval_status", "approved"),
            isFeatured = SafeJson.bool(this, "is_featured", false),
            ratingAvg = SafeJson.float(this, "rating_avg", 0f).coerceIn(0f, 5f),
            ratingCount = SafeJson.int(this, "rating_count", 0).coerceAtLeast(0),
            viewsCount = SafeJson.long(this, "views_count", 0L).coerceAtLeast(0L),
            chaptersCount = SafeJson.int(this, "chapters_count", 0).coerceAtLeast(0),
            sourceId = SafeJson.nullableString(this, "source_id"),
            externalId = SafeJson.nullableString(this, "external_id"),
            licenseNote = SafeJson.string(this, "license_note"),
            lastChapterAt = parseIsoMillis(SafeJson.string(this, "last_chapter_at")),
            updatedAt = parseIsoMillis(SafeJson.string(this, "updated_at")),
            createdAt = parseIsoMillis(SafeJson.string(this, "created_at"))
        )
    }

    private fun MangaEntity.toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("title_alt", titleAlt)
        .put("description", description)
        .put("cover_url", coverUrl)
        .put("banner_url", bannerUrl)
        .put("author", author)
        .put("artist", artist)
        .put("status", status)
        .put("content_type", contentType)
        .put("origin_country", originCountry)
        .put("original_language", originalLanguage)
        .put("approval_status", approvalStatus)
        .put("is_featured", isFeatured)
        .put("chapters_count", chaptersCount)
        .put("license_note", licenseNote)

    private fun MangaEntity.toLegacyJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("title_alt", titleAlt)
        .put("description", description)
        .put("cover_url", coverUrl)
        .put("banner_url", bannerUrl)
        .put("author", author)
        .put("artist", artist)
        .put("status", status)
        .put("content_type", contentType)
        .put("approval_status", approvalStatus)
        .put("is_featured", isFeatured)
        .put("chapters_count", chaptersCount)
        .put("license_note", licenseNote)

    private fun toRemoteUuid(localId: String, externalId: String?): String {
        val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        if (uuidRegex.matches(localId)) return localId
        if (!externalId.isNullOrBlank() && uuidRegex.matches(externalId)) return externalId
        return UUID.nameUUIDFromBytes(localId.toByteArray(Charsets.UTF_8)).toString()
    }

    private fun parseIsoMillis(value: String): Long {
        if (value.isBlank()) return System.currentTimeMillis()
        val formats = listOf("yyyy-MM-dd'T'HH:mm:ss.SSSSSSX", "yyyy-MM-dd'T'HH:mm:ss.SSSX", "yyyy-MM-dd'T'HH:mm:ssX")
        for (pattern in formats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = sdf.parse(value)
                if (parsed != null) return parsed.time
            } catch (_: Throwable) {
                // try next pattern
            }
        }
        return System.currentTimeMillis()
    }

    companion object {
        // MangaDex @Home image server tokens expire after ~15 minutes; refresh after 12 minutes
        const val MANGADEX_AT_HOME_TTL_MS = 12 * 60_000L

        fun formatChapterNumber(num: Double): String = ChapterOrdering.formatNumber(num)
    }
}
