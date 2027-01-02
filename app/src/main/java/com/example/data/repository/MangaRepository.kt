package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.util.Log
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.core.ChapterOrdering
import com.example.core.CrashReporter
import com.example.core.GoogleSignInHelper
import com.example.core.PreferencesManager
import com.example.core.SafeJson
import com.example.core.StoredSession
import com.example.core.SupabaseConfig
import com.example.core.UrlSecurityValidator
import com.example.data.importer.MangaDexTag
import com.example.data.importer.SourceImporterEngine
import com.example.data.local.CategoryEntity
import com.example.data.local.ChapterEntity
import com.example.data.local.ChapterPageEntity
import com.example.data.local.CommentEntity
import com.example.data.local.CommentReactionEntity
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
import com.example.data.remote.AuthCallbackParseResult
import com.example.data.remote.AuthCallbackParser
import com.example.data.remote.AuthResultData
import com.example.data.remote.AuthSettingsStatus
import com.example.data.remote.PingResult
import com.example.data.remote.SupabaseClient
import com.example.data.remote.SupabaseErrorTranslator
import com.example.data.remote.SupabaseHttpException
import kotlinx.coroutines.CancellationException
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
import kotlin.math.roundToLong

sealed interface SyncState {
    data object Idle : SyncState
    data object Syncing : SyncState
    data class Connected(val message: String, val latencyMs: Long = 0) : SyncState
    data class Disconnected(val reason: String, val isMissingKey: Boolean = false) : SyncState
}

data class ChapterSyncReport(
    val addedCount: Int,
    val skippedDuplicates: Int,
    val totalRemote: Int,
    val usedLanguageFallback: Boolean = false,
    val externalOnlySkipped: Int = 0,
    val emptyPagesSkipped: Int = 0,
    val partialWarning: String? = null,
    val arabicAddedCount: Int = 0,
    val fallbackAddedCount: Int = 0,
    val firstChapterNumber: Double? = null,
    val lastChapterNumber: Double? = null,
    val pagesWalked: Int = 0,
    val missingRanges: List<String> = emptyList()
)

data class BulkChapterSyncReport(
    val mangaChecked: Int,
    val totalChaptersAdded: Int,
    val totalSkippedDuplicates: Int,
    val errors: List<String> = emptyList()
)

data class BulkDeleteReport(
    val deletedCount: Int,
    val failedCount: Int,
    val failedTitles: List<String> = emptyList(),
    val errorMessage: String? = null
)

class ChapterPagesLoadException(
    val diagnosticMessageAr: String,
    val externalUrl: String = "",
    cause: Throwable? = null
) : IllegalStateException(diagnosticMessageAr, cause)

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

    private val _catalogHasMore = MutableStateFlow(true)
    val catalogHasMore: StateFlow<Boolean> = _catalogHasMore.asStateFlow()

    private val _isLoadingCatalogPage = MutableStateFlow(false)
    val isLoadingCatalogPage: StateFlow<Boolean> = _isLoadingCatalogPage.asStateFlow()

    private val inFlightChapterSyncs = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val lastChapterSyncAtMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val inFlightAtHomeFetches = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val lastFailedAtHomeMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile private var remoteCatalogOffset = 0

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
    suspend fun toggleChapterRead(userId: String, chapterId: String): Boolean =
        preferences.toggleChapterRead(userId, chapterId)
    fun observeDownloadedChapterIds(): Flow<Set<String>> = preferences.downloadedChapterIds
    fun observePages(chapterId: String): Flow<List<ChapterPageEntity>> = chapterDao.observePages(chapterId)
    fun observeFavorites(userId: String): Flow<List<FavoriteEntity>> = activityDao.observeFavorites(userId)
    fun observeFavorite(userId: String, mangaId: String): Flow<FavoriteEntity?> = activityDao.observeFavorite(userId, mangaId)
    fun observeHistory(userId: String): Flow<List<ReadingHistoryEntity>> = activityDao.observeHistory(userId)
    fun observeHistoryForManga(userId: String, mangaId: String): Flow<ReadingHistoryEntity?> =
        activityDao.observeHistoryForManga(userId, mangaId)
    fun observeUserRating(userId: String, mangaId: String): Flow<RatingEntity?> =
        activityDao.observeUserRating(userId, mangaId)
    fun observeComments(mangaId: String): Flow<List<CommentEntity>> = activityDao.observeComments(mangaId)
    fun observeCommentReactionsForManga(mangaId: String): Flow<List<CommentReactionEntity>> =
        activityDao.observeCommentReactionsForManga(mangaId)
    fun observeNotifications(userId: String): Flow<List<NotificationEntity>> =
        activityDao.observeNotifications(userId)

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

    private fun isJwtExpiringSoon(jwt: String, thresholdSeconds: Long = 300L): Boolean {
        return try {
            val parts = jwt.split(".")
            if (parts.size < 2) return false
            val payloadBytes = android.util.Base64.decode(
                parts[1],
                android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
            )
            val exp = JSONObject(String(payloadBytes, Charsets.UTF_8)).optLong("exp", 0L)
            if (exp <= 0L) return false
            val nowSec = System.currentTimeMillis() / 1000L
            exp <= (nowSec + thresholdSeconds)
        } catch (_: Throwable) {
            false
        }
    }

    private fun isExplicitTokenRevocation(err: Throwable?): Boolean {
        if (err !is SupabaseHttpException) return false
        if (err.httpCode !in listOf(400, 401, 403)) return false
        val msg = err.rawMessage.lowercase()
        return msg.contains("invalid_grant") ||
            msg.contains("invalid refresh token") ||
            msg.contains("refresh_token_not_found") ||
            msg.contains("session_not_found") ||
            msg.contains("session not found") ||
            msg.contains("user_not_found") ||
            msg.contains("user not found") ||
            msg.contains("user is banned") ||
            msg.contains("revoked")
    }

    suspend fun restoreAndRefreshSessionIfNeeded(stored: StoredSession) {
        try {
            var activeSession = stored
            // Proactively refresh if JWT is expired or expiring within 5 minutes
            if (activeSession.refreshToken.isNotBlank() && isJwtExpiringSoon(activeSession.accessToken)) {
                val refreshed = supabase.refreshSession(activeSession.refreshToken)
                if (refreshed.isSuccess) {
                    finalizeAuthSession(refreshed.getOrThrow())
                    return
                }
                val refreshErr = refreshed.exceptionOrNull()
                if (isExplicitTokenRevocation(refreshErr)) {
                    preferences.clearSession()
                    return
                }
                // Keep stored session alive on temporary network errors/timeouts/5xx
                Log.w("MangaRepository", "Proactive token refresh deferred safely: ${refreshErr?.message}")
                return
            }

            val userCheck = supabase.getUserFromAccessToken(activeSession.accessToken, activeSession.refreshToken)
            if (userCheck.isSuccess) {
                val freshUser = userCheck.getOrThrow()
                finalizeAuthSession(freshUser)
                return
            }
            val err = userCheck.exceptionOrNull()
            if (err is SupabaseHttpException && err.httpCode == 401) {
                if (activeSession.refreshToken.isNotBlank()) {
                    val refreshed = supabase.refreshSession(activeSession.refreshToken)
                    if (refreshed.isSuccess) {
                        finalizeAuthSession(refreshed.getOrThrow())
                        return
                    }
                    val refreshErr = refreshed.exceptionOrNull()
                    if (isExplicitTokenRevocation(refreshErr)) {
                        preferences.clearSession()
                        return
                    }
                }
                // Do not log out on transient network errors or missing refresh token without explicit revocation
                return
            }
            val isAdmin = runCatching {
                supabase.verifyServerAdminRole(activeSession.accessToken, activeSession.userId)
            }.getOrDefault(activeSession.isAdminVerified)
            preferences.updateAdminVerified(isAdmin)
            runCatching { syncUserDataFromSupabase(activeSession) }
                .onFailure { Log.w("MangaRepository", "User data sync skipped: ${it.message}") }
            if (isAdmin) {
                runCatching { syncAdminDataFromSupabase(activeSession.accessToken) }
                    .onFailure { Log.w("MangaRepository", "Admin data sync skipped: ${it.message}") }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e("MangaRepository", "restoreAndRefreshSessionIfNeeded error (session preserved): ${t.message}", t)
        }
    }

    private suspend fun syncPublicCatalogFromSupabase() {
        val token = runCatching { preferences.getSessionSnapshot().accessToken.ifBlank { null } }.getOrNull()

        try {
            supabase.getTable(
                "categories",
                mapOf("select" to CATEGORY_SELECT, "order" to "sort_order.asc", "limit" to "50"),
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

        val fetchedMangaIds = mutableSetOf<String>()
        remoteCatalogOffset = 0
        try {
            fetchMangaPageFromSupabase(offset = 0, limit = CATALOG_PAGE_SIZE)
                .onSuccess { ids -> fetchedMangaIds.addAll(ids) }
                .onFailure { err ->
                    Log.w("MangaRepository", "Failed to sync approved manga page from Supabase: ${err.message}")
                }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w("MangaRepository", "Failed to parse/save manga page safely: ${t.message}")
        }

        try {
            supabase.getTable(
                "chapters",
                mapOf(
                    "select" to CHAPTER_LIST_SELECT,
                    "approval_status" to "eq.approved",
                    "order" to "published_at.desc",
                    "limit" to HOME_LATEST_CHAPTERS_LIMIT.toString()
                ),
                token
            ).onSuccess { arr ->
                val knownMangaIds = buildSet {
                    addAll(fetchedMangaIds)
                    addAll(runCatching { mangaDao.getAllIds() }.getOrDefault(emptyList()))
                }
                val mapped = buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val mangaId = SafeJson.string(o, "manga_id")
                        val chId = SafeJson.string(o, "id")
                        if (mangaId.isBlank() || chId.isBlank() || mangaId !in knownMangaIds) continue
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
                    val latestByManga = mapped.groupBy { it.mangaId }
                        .mapValues { (_, list) -> list.maxOf { it.publishedAt } }
                    val countsByManga = runCatching {
                        chapterDao.observeApprovedChapterCountsByManga().first().associate { it.mangaId to it.count }
                    }.getOrDefault(emptyMap())
                    latestByManga.forEach { (mid, latestAt) ->
                        val count = countsByManga[mid] ?: return@forEach
                        runCatching { mangaDao.updateChapterStats(mid, count, latestAt) }
                    }
                }
            }.onFailure { err ->
                Log.w("MangaRepository", "Failed to sync latest approved chapters from Supabase: ${err.message}")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w("MangaRepository", "Failed to parse/save chapters safely: ${t.message}")
        }
    }

    suspend fun fetchMangaPageFromSupabase(
        offset: Int,
        limit: Int = CATALOG_PAGE_SIZE,
        order: String = "updated_at.desc"
    ): Result<Set<String>> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured) {
            _catalogHasMore.value = false
            return@withContext Result.success(emptySet())
        }
        val safeLimit = limit.coerceIn(20, 30)
        val safeOffset = offset.coerceAtLeast(0)
        val token = runCatching { preferences.getSessionSnapshot().accessToken.ifBlank { null } }.getOrNull()
        supabase.getTable(
            "manga",
            mapOf(
                "select" to MANGA_LIST_SELECT,
                "approval_status" to "eq.approved",
                "order" to order,
                "limit" to safeLimit.toString(),
                "offset" to safeOffset.toString()
            ),
            token
        ).map { arr ->
            val seenSourceExt = mutableSetOf<String>()
            val ids = mutableSetOf<String>()
            val mapped = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val entity = runCatching { o.toMangaEntity() }.getOrNull() ?: continue
                    if (entity.id.isBlank() || entity.title.isBlank()) continue
                    val src = entity.sourceId
                    val ext = entity.externalId
                    if (!src.isNullOrBlank() && !ext.isNullOrBlank()) {
                        if (!seenSourceExt.add("$src::$ext")) continue
                    }
                    ids.add(entity.id)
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
            _catalogHasMore.value = arr.length() >= safeLimit
            if (safeOffset == 0) {
                remoteCatalogOffset = arr.length()
            } else {
                remoteCatalogOffset = maxOf(remoteCatalogOffset, safeOffset + arr.length())
            }
            ids
        }
    }

    suspend fun loadNextCatalogPage(limit: Int = CATALOG_PAGE_SIZE): Result<Boolean> {
        if (_isLoadingCatalogPage.value || !_catalogHasMore.value || !SupabaseConfig.isConfigured) {
            return Result.success(_catalogHasMore.value)
        }
        _isLoadingCatalogPage.value = true
        return try {
            fetchMangaPageFromSupabase(offset = remoteCatalogOffset, limit = limit)
                .map { _catalogHasMore.value }
        } finally {
            _isLoadingCatalogPage.value = false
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
                mapOf("select" to FAVORITE_SELECT, "user_id" to "eq.${session.userId}", "limit" to "100"),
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
                mapOf(
                    "select" to NOTIFICATION_SELECT,
                    "user_id" to "eq.${session.userId}",
                    "order" to "created_at.desc",
                    "limit" to "50"
                ),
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
            supabase.getTable("sources", mapOf("select" to SOURCE_SELECT, "limit" to "50"), accessToken).onSuccess { arr ->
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
            supabase.getTable("pending_content", mapOf("select" to PENDING_SELECT, "order" to "created_at.desc", "limit" to "50"), accessToken)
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
            supabase.getTable("import_jobs", mapOf("select" to IMPORT_JOB_SELECT, "order" to "started_at.desc", "limit" to "30"), accessToken)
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
            supabase.getTable("profiles", mapOf("select" to PROFILE_ADMIN_SELECT, "order" to "updated_at.desc", "limit" to "50"), accessToken).onSuccess { arr ->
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
        val isAdmin = runCatching {
            supabase.verifyServerAdminRole(auth.accessToken, auth.userId)
        }.getOrDefault(existing?.isAdminVerified ?: false)
        val initialSession = StoredSession(
            accessToken = auth.accessToken,
            refreshToken = auth.refreshToken.ifBlank { existing?.refreshToken.orEmpty() },
            userId = auth.userId,
            email = auth.email.ifBlank { existing?.email.orEmpty() },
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

    suspend fun prepareGoogleOAuthUrl(): String {
        val verifier = GoogleSignInHelper.generatePkceVerifier()
        val challenge = GoogleSignInHelper.generatePkceChallenge(verifier)
        preferences.savePendingPkceVerifier(verifier)
        return SupabaseConfig.buildGoogleOAuthUrl(codeChallenge = challenge)
    }

    suspend fun handleOAuthCallback(uri: Uri): Result<StoredSession> {
        return handleParsedCallback(uri.toString(), fallbackDisplayName = "")
    }

    suspend fun verifyConfirmationLink(rawLink: String, displayName: String = ""): Result<StoredSession> {
        return handleParsedCallback(rawLink, fallbackDisplayName = displayName)
    }

    private suspend fun handleParsedCallback(rawUrl: String, fallbackDisplayName: String): Result<StoredSession> {
        val parsedResult = AuthCallbackParser.parse(rawUrl)
        val callback = when (parsedResult) {
            is AuthCallbackParseResult.Rejected -> return Result.failure(Exception(parsedResult.reasonAr))
            is AuthCallbackParseResult.Valid -> parsedResult.callback
        }

        val errDesc = callback.errorDescription.ifBlank { callback.error }
        if (errDesc.isNotBlank()) {
            val localized = SupabaseErrorTranslator.translateHttpError(400, errDesc, callback.error)
            return Result.failure(Exception(localized))
        }

        if (callback.accessToken.isNotBlank()) {
            return supabase.getUserFromAccessToken(callback.accessToken, callback.refreshToken)
                .map { auth ->
                    val merged = if (fallbackDisplayName.isNotBlank() && auth.displayName.isBlank()) {
                        auth.copy(displayName = fallbackDisplayName.trim())
                    } else auth
                    finalizeAuthSession(merged)
                }
        }

        val verifyHash = callback.tokenHash.ifBlank { callback.token }
        if (verifyHash.isNotBlank()) {
            val verifyType = callback.type.ifBlank { "signup" }
            return supabase.verifyTokenHash(verifyHash, verifyType, fallbackDisplayName)
                .map { auth -> finalizeAuthSession(auth) }
        }

        if (callback.code.isNotBlank()) {
            val verifier = preferences.consumePendingPkceVerifier()
            if (verifier.isBlank()) {
                return Result.failure(
                    Exception(
                        if (callback.isSignupVerification) {
                            "تم فتح رابط التأكيد لكن لا توجد جلسة PKCE محفوظة على هذا الجهاز. إذا تم تأكيد البريد بنجاح، سجّل الدخول مباشرة بالبريد وكلمة المرور."
                        } else {
                            "انتهت جلسة PKCE المؤقتة. إذا كان هذا رابط تأكيد بريد، جرّب تسجيل الدخول مباشرة بالبريد وكلمة المرور، أو أعد الضغط على تسجيل الدخول بحساب Google."
                        }
                    )
                )
            }
            return supabase.exchangePkceCode(callback.code, verifier)
                .map { auth -> finalizeAuthSession(auth) }
        }

        return Result.failure(
            Exception("لم يُعثر على رمز تأكيد أو جلسة صالحة داخل الرابط. تأكد من نسخ الرابط كاملاً من رسالة التفعيل.")
        )
    }

    suspend fun signUp(email: String, password: String, displayName: String): Result<Boolean> {
        val result = supabase.signUp(email, password, displayName)
        return result.map { auth ->
            if (auth != null) {
                finalizeAuthSession(auth)
                true
            } else {
                false
            }
        }
    }

    suspend fun verifySignupOtp(email: String, token: String, displayName: String = ""): Result<StoredSession> {
        val res = supabase.verifySignupOtp(email, token, fallbackDisplayName = displayName)
        return res.mapCatching { auth ->
            val session = finalizeAuthSession(auth)
            val cleanName = displayName.trim()
            if (cleanName.isNotBlank() && session.displayName.isBlank()) {
                runCatching { updateProfile(cleanName, session.bio, session.avatarUrl).getOrNull() }
                    .getOrNull() ?: session
            } else {
                session
            }
        }
    }

    suspend fun resendSignupOtp(email: String): Result<Unit> = supabase.resendSignupOtp(email)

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

    suspend fun addComment(
        userId: String,
        authorName: String,
        mangaId: String,
        body: String,
        chapterId: String? = null,
        parentId: String? = null
    ) {
        val clean = body.trim()
        if (clean.isEmpty()) return
        val resolvedName = authorName.trim().ifBlank { "Reader" }
        val entity = CommentEntity(
            id = UUID.randomUUID().toString(),
            mangaId = mangaId,
            chapterId = chapterId?.takeIf { it.isNotBlank() },
            parentId = parentId?.takeIf { it.isNotBlank() },
            userId = userId,
            authorName = resolvedName,
            body = clean
        )
        activityDao.upsertComment(entity)
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && SupabaseConfig.isConfigured) {
            val extendedPayload = JSONObject()
                .put("id", entity.id)
                .put("manga_id", mangaId)
                .put("user_id", session.userId)
                .put("author_name", resolvedName)
                .put("body", clean)
            if (entity.chapterId != null) extendedPayload.put("chapter_id", entity.chapterId)
            if (entity.parentId != null) extendedPayload.put("parent_id", entity.parentId)

            val res = supabase.upsertRow("comments", extendedPayload, session.accessToken)
            val err = res.exceptionOrNull()
            if (err is SupabaseHttpException && err.httpCode == 400) {
                // Fallback if remote schema hasn't added author_name/parent_id/chapter_id columns yet
                val legacyPayload = JSONObject()
                    .put("id", entity.id)
                    .put("manga_id", mangaId)
                    .put("user_id", session.userId)
                    .put("body", clean)
                runCatching { supabase.upsertRow("comments", legacyPayload, session.accessToken) }
            }
        }
    }

    suspend fun deleteComment(commentId: String) {
        activityDao.deleteReactionsForComment(commentId)
        activityDao.deleteRepliesForComment(commentId)
        activityDao.deleteCommentById(commentId)
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && SupabaseConfig.isConfigured) {
            runCatching { supabase.deleteRow("comments", mapOf("id" to "eq.$commentId"), session.accessToken) }
        }
    }

    suspend fun toggleCommentReaction(userId: String, commentId: String, reaction: String) {
        val cleanReaction = reaction.trim().lowercase()
        if (cleanReaction != "heart" && cleanReaction != "angry") return
        val effectiveUserId = userId.ifBlank { "local" }
        val existing = activityDao.getCommentReaction(commentId, effectiveUserId)
        val session = preferences.getSessionSnapshot()

        if (existing != null && existing.reaction == cleanReaction) {
            // Toggle off / remove reaction
            activityDao.deleteCommentReaction(commentId, effectiveUserId)
            if (session.isSignedIn && SupabaseConfig.isConfigured) {
                runCatching {
                    supabase.deleteRow(
                        "comment_reactions",
                        mapOf("comment_id" to "eq.$commentId", "user_id" to "eq.${session.userId}"),
                        session.accessToken
                    )
                }
            }
        } else {
            val entity = CommentReactionEntity(
                commentId = commentId,
                userId = effectiveUserId,
                reaction = cleanReaction,
                updatedAt = System.currentTimeMillis()
            )
            activityDao.upsertCommentReaction(entity)
            if (session.isSignedIn && SupabaseConfig.isConfigured) {
                runCatching {
                    supabase.upsertRow(
                        "comment_reactions",
                        JSONObject()
                            .put("comment_id", commentId)
                            .put("user_id", session.userId)
                            .put("reaction", cleanReaction),
                        session.accessToken,
                        onConflict = "comment_id,user_id"
                    )
                }
            }
        }
    }

    suspend fun syncCommentsForManga(mangaId: String) {
        if (mangaId.isBlank() || !SupabaseConfig.isConfigured) return
        val token = runCatching { preferences.getSessionSnapshot().accessToken.ifBlank { null } }.getOrNull()
        val extRes = supabase.getTable(
            table = "comments",
            queryParams = mapOf(
                "select" to "id,manga_id,chapter_id,parent_id,user_id,author_name,body,is_hidden,created_at",
                "manga_id" to "eq.$mangaId",
                "order" to "created_at.desc",
                "limit" to "200"
            ),
            bearerToken = token
        )
        val arr = if (extRes.isSuccess) {
            extRes.getOrNull()
        } else {
            val legacyRes = supabase.getTable(
                table = "comments",
                queryParams = mapOf(
                    "select" to "id,manga_id,user_id,body,is_hidden,created_at",
                    "manga_id" to "eq.$mangaId",
                    "order" to "created_at.desc",
                    "limit" to "200"
                ),
                bearerToken = token
            )
            legacyRes.getOrNull()
        } ?: return

        val commentEntities = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = SafeJson.string(o, "id")
                val body = SafeJson.string(o, "body")
                if (id.isBlank() || body.isBlank()) continue
                add(
                    CommentEntity(
                        id = id,
                        mangaId = SafeJson.string(o, "manga_id", mangaId),
                        chapterId = SafeJson.nullableString(o, "chapter_id"),
                        parentId = SafeJson.nullableString(o, "parent_id"),
                        userId = SafeJson.string(o, "user_id"),
                        authorName = SafeJson.string(o, "author_name").ifBlank { "قارئ" },
                        body = body,
                        isHidden = SafeJson.bool(o, "is_hidden", false),
                        createdAt = parseIsoMillis(SafeJson.string(o, "created_at"))
                    )
                )
            }
        }
        if (commentEntities.isNotEmpty()) {
            runCatching { activityDao.upsertComments(commentEntities) }
            val idsFilter = commentEntities.map { it.id }.take(150).joinToString(",")
            runCatching {
                supabase.getTable(
                    table = "comment_reactions",
                    queryParams = mapOf(
                        "select" to "comment_id,user_id,reaction,updated_at",
                        "comment_id" to "in.($idsFilter)",
                        "limit" to "1000"
                    ),
                    bearerToken = token
                ).onSuccess { rArr ->
                    val reactionEntities = buildList {
                        for (i in 0 until rArr.length()) {
                            val o = rArr.optJSONObject(i) ?: continue
                            val cId = SafeJson.string(o, "comment_id")
                            val uId = SafeJson.string(o, "user_id")
                            val rx = SafeJson.string(o, "reaction").lowercase()
                            if (cId.isBlank() || uId.isBlank() || (rx != "heart" && rx != "angry")) continue
                            add(
                                CommentReactionEntity(
                                    commentId = cId,
                                    userId = uId,
                                    reaction = rx,
                                    updatedAt = parseIsoMillis(SafeJson.string(o, "updated_at"))
                                )
                            )
                        }
                    }
                    if (reactionEntities.isNotEmpty()) {
                        activityDao.upsertCommentReactions(reactionEntities)
                    }
                }
            }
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
        return supabase.upsertRow("manga", saved.toLegacyJson(), accessToken, onConflict = "id")
            .map { Unit }
    }

    private fun ChapterEntity.toRemoteJson(remoteId: String, includeSourceId: Boolean = true, includeExternalUrl: Boolean = true): JSONObject {
        val obj = JSONObject()
            .put("id", remoteId)
            .put("manga_id", mangaId)
            .put("chapter_number", chapterNumber)
            .put("title", title)
            .put("language", language.ifBlank { "ar" })
            .put("pages_count", pagesCount)
            .put("approval_status", approvalStatus.ifBlank { "approved" })
            .put("external_id", externalId.orEmpty())
        if (includeExternalUrl) {
            obj.put("external_url", externalUrl)
        }
        if (includeSourceId && com.example.data.importer.MangaDexClient.isValidUuid(sourceId)) {
            obj.put("source_id", sourceId)
        }
        return obj
    }

    internal suspend fun upsertChapterRemote(chapter: ChapterEntity, accessToken: String): Result<Unit> {
        val remoteId = toRemoteUuid(chapter.id, chapter.externalId)
        val payload = chapter.toRemoteJson(remoteId, includeSourceId = true, includeExternalUrl = true)
        val res = supabase.upsertRow("chapters", payload, accessToken, onConflict = "id")
        if (res.isSuccess) return Result.success(Unit)
        val msg = res.exceptionOrNull()?.message.orEmpty()
        if (msg.contains("external_url", ignoreCase = true) ||
            msg.contains("source_id", ignoreCase = true) ||
            msg.contains("42703") ||
            msg.contains("PGRST204")
        ) {
            val legacy = chapter.toRemoteJson(remoteId, includeSourceId = false, includeExternalUrl = false)
            return supabase.upsertRow("chapters", legacy, accessToken, onConflict = "id").map { Unit }
        }
        if (msg.contains("23505") || msg.contains("duplicate key", ignoreCase = true)) {
            return Result.success(Unit)
        }
        return Result.failure(res.exceptionOrNull() ?: IllegalStateException("Supabase chapter upsert failed"))
    }

    internal suspend fun upsertChaptersBatchRemote(chapters: List<ChapterEntity>, accessToken: String): Result<Unit> {
        if (chapters.isEmpty()) return Result.success(Unit)
        val uniqueBatch = chapters
            .distinctBy { "${it.mangaId}_${(it.chapterNumber * 100.0).roundToLong()}_${it.language.ifBlank { "ar" }}" }
        for (chunk in uniqueBatch.chunked(100)) {
            val arr = JSONArray()
            chunk.forEach { ch ->
                arr.put(ch.toRemoteJson(toRemoteUuid(ch.id, ch.externalId), includeSourceId = true, includeExternalUrl = true))
            }
            val res = supabase.upsertRows("chapters", arr, accessToken, onConflict = "manga_id,chapter_number,language")
            if (res.isFailure) {
                val msg = res.exceptionOrNull()?.message.orEmpty()
                Log.w("MangaRepository", "Batch chapter upsert fallback per row: $msg")
                chunk.forEach { ch ->
                    upsertChapterRemote(ch, accessToken).onFailure { err ->
                        Log.w("MangaRepository", "Remote chapter fallback failed for ${ch.id}: ${err.message}")
                    }
                }
            }
        }
        return Result.success(Unit)
    }

    internal suspend fun upsertChapterPagesRemote(
        chapter: ChapterEntity,
        pages: List<ChapterPageEntity>,
        accessToken: String
    ): Result<Unit> {
        if (pages.isEmpty()) return Result.success(Unit)
        val remoteChapterId = toRemoteUuid(chapter.id, chapter.externalId)
        val arr = JSONArray()
        pages.forEach { page ->
            val safeUrl = SafeJson.safeImageUrl(page.imageUrl)
            if (safeUrl.isBlank()) return@forEach
            val rowId = UUID.nameUUIDFromBytes("${remoteChapterId}_p${page.pageNumber}".toByteArray(Charsets.UTF_8)).toString()
            arr.put(
                JSONObject()
                    .put("id", rowId)
                    .put("chapter_id", remoteChapterId)
                    .put("page_number", page.pageNumber)
                    .put("image_url", safeUrl)
            )
        }
        if (arr.length() == 0) return Result.success(Unit)
        val res = supabase.upsertRows("chapter_pages", arr, accessToken, onConflict = "chapter_id,page_number")
        if (res.isFailure) {
            Log.w("MangaRepository", "Remote chapter_pages upsert failed for ${chapter.id}: ${res.exceptionOrNull()?.message}")
        }
        return res.map { Unit }
    }

    internal suspend fun fetchChapterPagesFromSupabase(chapter: ChapterEntity): Result<List<ChapterPageEntity>> {
        if (!SupabaseConfig.isConfigured) return Result.success(emptyList())
        val token = runCatching { preferences.getSessionSnapshot().accessToken.ifBlank { null } }.getOrNull()
        val candidateIds = buildList {
            add(toRemoteUuid(chapter.id, chapter.externalId))
            if (com.example.data.importer.MangaDexClient.isValidUuid(chapter.id) && !contains(chapter.id)) {
                add(chapter.id)
            }
        }
        var lastError: Throwable? = null
        for (remoteId in candidateIds) {
            val res = supabase.getTable(
                "chapter_pages",
                mapOf(
                    "select" to "id,chapter_id,page_number,image_url,width,height",
                    "chapter_id" to "eq.$remoteId",
                    "order" to "page_number.asc"
                ),
                token
            )
            if (res.isFailure) {
                lastError = res.exceptionOrNull()
                continue
            }
            val arr = res.getOrThrow()
            val mapped = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val pageNum = SafeJson.int(o, "page_number", i + 1).coerceAtLeast(1)
                    val url = SafeJson.safeImageUrl(SafeJson.string(o, "image_url"))
                    if (url.isBlank()) continue
                    add(
                        ChapterPageEntity(
                            id = "${chapter.id}_p$pageNum",
                            chapterId = chapter.id,
                            pageNumber = pageNum,
                            imageUrl = url,
                            width = SafeJson.int(o, "width", 0).coerceAtLeast(0),
                            height = SafeJson.int(o, "height", 0).coerceAtLeast(0)
                        )
                    )
                }
            }.sortedBy { it.pageNumber }
            if (mapped.isNotEmpty()) {
                return Result.success(mapped)
            }
        }
        return if (lastError != null) Result.failure(lastError) else Result.success(emptyList())
    }

    suspend fun fetchChaptersPageFromSupabase(
        mangaId: String,
        offset: Int = 0,
        limit: Int = CHAPTERS_PAGE_SIZE,
        ascending: Boolean = true
    ): Result<Pair<Int, Boolean>> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured || mangaId.isBlank()) return@withContext Result.success(0 to false)
        val safeLimit = limit.coerceIn(20, 30)
        val safeOffset = offset.coerceAtLeast(0)
        val token = runCatching { preferences.getSessionSnapshot().accessToken.ifBlank { null } }.getOrNull()
        val existingManga = mangaDao.getMangaById(mangaId) ?: return@withContext Result.success(0 to false)

        val res = supabase.getTable(
            "chapters",
            mapOf(
                "select" to CHAPTER_LIST_SELECT,
                "manga_id" to "eq.$mangaId",
                "approval_status" to "eq.approved",
                "order" to if (ascending) "chapter_number.asc,language.asc" else "chapter_number.desc,language.asc",
                "limit" to safeLimit.toString(),
                "offset" to safeOffset.toString()
            ),
            token
        )
        if (res.isFailure) {
            return@withContext Result.failure(res.exceptionOrNull() ?: IllegalStateException("Failed to load chapters page"))
        }
        val arr = res.getOrThrow()
        val mapped = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val chId = SafeJson.string(o, "id")
                if (chId.isBlank()) continue
                val rawNum = SafeJson.double(o, "chapter_number", 1.0)
                val safeNum = if (rawNum.isFinite() && rawNum >= 0.0) rawNum else 0.0
                val rawExtId = SafeJson.nullableString(o, "external_id")
                val rawSourceId = SafeJson.nullableString(o, "source_id")
                val inferredSourceId = rawSourceId?.takeIf { it.isNotBlank() }
                    ?: if (com.example.data.importer.MangaDexClient.isValidUuid(rawExtId) &&
                        (existingManga.licenseNote.contains("MangaDex", ignoreCase = true) || isMangaDexSource(existingManga.sourceId.orEmpty()))
                    ) {
                        SourceImporterEngine.MANGADEX_SOURCE_ID
                    } else null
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
                        sourceId = inferredSourceId,
                        externalId = rawExtId,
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
                mapped.forEach { ch -> runCatching { chapterDao.upsert(ch) } }
            }
            if (safeOffset == 0) {
                runCatching {
                    val count = chapterDao.countForManga(mangaId)
                    val latestAt = chapterDao.latestPublishedAtForManga(mangaId) ?: System.currentTimeMillis()
                    mangaDao.updateChapterStats(mangaId, count, latestAt)
                }
            }
        }
        Result.success(mapped.size to (arr.length() >= safeLimit))
    }

    suspend fun fetchChaptersForMangaFromSupabase(mangaId: String): Result<Int> =
        fetchChaptersPageFromSupabase(mangaId = mangaId, offset = 0, limit = CHAPTERS_PAGE_SIZE, ascending = true)
            .map { it.first }

    suspend fun deleteManga(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        val report = deleteMangaCascade(listOf(id))
        if (report.failedCount > 0) {
            Result.failure(IllegalStateException(report.errorMessage ?: "فشل حذف العمل من Supabase"))
        } else {
            Result.success(Unit)
        }
    }

    suspend fun deleteMangaCascade(ids: List<String>): BulkDeleteReport = withContext(Dispatchers.IO) {
        val cleanIds = ids.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) return@withContext BulkDeleteReport(0, 0)

        val session = preferences.getSessionSnapshot()
        val syncRemote = session.isSignedIn && session.isAdminVerified && SupabaseConfig.isConfigured
        var deletedCount = 0
        var failedCount = 0
        val failedTitles = mutableListOf<String>()
        var lastError: String? = null

        for (mangaId in cleanIds) {
            val localManga = mangaDao.getMangaById(mangaId)
            val label = localManga?.title ?: mangaId
            if (syncRemote) {
                val token = session.accessToken
                val chapterIds = buildSet {
                    addAll(chapterDao.getIdsForManga(mangaId))
                    supabase.getTable(
                        "chapters",
                        mapOf("select" to "id", "manga_id" to "eq.$mangaId", "limit" to "500"),
                        token
                    ).onSuccess { arr ->
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.optString("id")?.trim()?.takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }.toList()

                for (chunk in chapterIds.chunked(50)) {
                    val inExpr = "in.(${chunk.joinToString(",")})"
                    supabase.deleteRow("chapter_pages", mapOf("chapter_id" to inExpr), token)
                }
                supabase.deleteRow("chapters", mapOf("manga_id" to "eq.$mangaId"), token)
                val remoteMangaRes = supabase.deleteRow("manga", mapOf("id" to "eq.$mangaId"), token)
                if (remoteMangaRes.isFailure) {
                    failedCount++
                    failedTitles.add(label)
                    lastError = remoteMangaRes.exceptionOrNull()?.message ?: "Supabase DELETE failed"
                    continue
                }
            }
            chapterDao.deletePagesForManga(mangaId)
            chapterDao.deleteAllForManga(mangaId)
            mangaDao.deleteById(mangaId)
            deletedCount++
        }

        BulkDeleteReport(
            deletedCount = deletedCount,
            failedCount = failedCount,
            failedTitles = failedTitles,
            errorMessage = lastError
        )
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

        val manga = mangaDao.getMangaById(chapter.mangaId)
        if (manga != null) {
            val uid = session.userId.ifBlank { "local" }
            activityDao.upsertNotification(
                NotificationEntity(
                    id = UUID.randomUUID().toString(),
                    userId = uid,
                    mangaId = manga.id,
                    chapterId = savedChapter.id,
                    title = manga.title,
                    body = "Ch. ${formatChapterNumber(savedChapter.chapterNumber)} · ${savedChapter.title}"
                )
            )
        }

        if (session.isSignedIn && session.isAdminVerified && SupabaseConfig.isConfigured) {
            upsertChapterRemote(savedChapter, session.accessToken).onSuccess {
                if (pageEntities.isNotEmpty()) {
                    upsertChapterPagesRemote(savedChapter, pageEntities, session.accessToken)
                }
            }.onFailure { err ->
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
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && session.isAdminVerified && SupabaseConfig.isConfigured) {
            runCatching { supabase.deleteRow("sources", mapOf("id" to "eq.$id"), session.accessToken) }
        }
    }

    suspend fun testSourceConnection(source: SourceEntity): PingResult {
        val result = importer.testSource(source)
        val updated = source.copy(
            lastCheckedAt = System.currentTimeMillis(),
            lastStatus = if (result.ok) "ok" else "error",
            lastLatencyMs = result.latencyMs.toInt(),
            lastError = if (result.ok) null else result.message,
            updatedAt = System.currentTimeMillis()
        )
        adminDao.upsertSource(updated)
        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && session.isAdminVerified && SupabaseConfig.isConfigured) {
            runCatching {
                supabase.upsertRow(
                    "sources",
                    JSONObject()
                        .put("id", updated.id)
                        .put("name", updated.name)
                        .put("base_url", updated.baseUrl)
                        .put("adapter_type", updated.adapterType)
                        .put("api_endpoint", updated.apiEndpoint)
                        .put("schedule_hours", updated.scheduleHours)
                        .put("terms_confirmed", updated.termsConfirmed)
                        .put("enabled", updated.enabled)
                        .put("last_status", updated.lastStatus)
                        .put("last_latency_ms", updated.lastLatencyMs ?: JSONObject.NULL)
                        .put("last_error", updated.lastError ?: JSONObject.NULL),
                    session.accessToken,
                    onConflict = "id"
                )
            }
        }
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
            name = "MangaDex (Arabic + English Fallback)",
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

    suspend fun addJikanPreset(): SourceEntity {
        val preset = SourceEntity(
            id = com.example.data.importer.JikanSourceClient.SOURCE_ID,
            name = "Jikan / MyAnimeList (Metadata Only)",
            baseUrl = com.example.data.importer.JikanSourceClient.API_BASE_URL,
            adapterType = com.example.data.importer.JikanSourceClient.ADAPTER_TYPE,
            apiEndpoint = com.example.data.importer.JikanSourceClient.SEARCH_ENDPOINT,
            scheduleHours = 24,
            termsConfirmed = true,
            enabled = true,
            lastStatus = "idle"
        )
        upsertSource(preset)
        return preset
    }

    suspend fun addAniListPreset(): SourceEntity {
        val preset = SourceEntity(
            id = com.example.data.importer.AniListSourceClient.SOURCE_ID,
            name = "AniList GraphQL (Metadata Only)",
            baseUrl = com.example.data.importer.AniListSourceClient.BASE_URL,
            adapterType = com.example.data.importer.AniListSourceClient.ADAPTER_TYPE,
            apiEndpoint = com.example.data.importer.AniListSourceClient.GRAPHQL_ENDPOINT,
            scheduleHours = 24,
            termsConfirmed = true,
            enabled = true,
            lastStatus = "idle"
        )
        upsertSource(preset)
        return preset
    }

    suspend fun ensureMangaDexSource(): SourceEntity =
        adminDao.getSourceById(SourceImporterEngine.MANGADEX_SOURCE_ID) ?: addMangaDexPreset()

    suspend fun ensurePresetSource(adapterType: String): SourceEntity = when (adapterType.trim().lowercase()) {
        com.example.data.importer.JikanSourceClient.ADAPTER_TYPE ->
            adminDao.getSourceById(com.example.data.importer.JikanSourceClient.SOURCE_ID) ?: addJikanPreset()
        com.example.data.importer.AniListSourceClient.ADAPTER_TYPE ->
            adminDao.getSourceById(com.example.data.importer.AniListSourceClient.SOURCE_ID) ?: addAniListPreset()
        else -> ensureMangaDexSource()
    }

    suspend fun fetchMangaDexTags(): Result<List<MangaDexTag>> = importer.mangaDexClient.fetchTags()

    suspend fun bulkImportFromSource(
        adapterType: String = "mangadex",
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
        val source = ensurePresetSource(adapterType)
        val jobId = UUID.randomUUID().toString()
        val runningJob = ImportJobEntity(
            id = jobId,
            sourceId = source.id,
            sourceName = source.name,
            status = "running",
            startedAt = System.currentTimeMillis()
        )
        adminDao.upsertImportJob(runningJob)

        val originFilter = com.example.data.importer.SourceOriginFilter.fromOriginalLanguages(originalLanguages)
        val fetchResult = importer.bulkImportUnified(
            source = source,
            jobId = jobId,
            query = com.example.data.importer.UnifiedImportQuery(
                query = query,
                origin = originFilter,
                tagIds = tagIds,
                statuses = statuses,
                sort = sort,
                limit = limit,
                offset = offset,
                arabicOnly = arabicOnly
            )
        )

        if (fetchResult.errorMessage != null && fetchResult.items.isEmpty()) {
            val failed = runningJob.copy(
                status = "failed",
                errorMessage = fetchResult.errorMessage,
                finishedAt = System.currentTimeMillis()
            )
            adminDao.upsertImportJob(failed)
            adminDao.upsertSource(source.copy(lastStatus = "error", lastError = fetchResult.errorMessage, lastCheckedAt = System.currentTimeMillis()))
            return failed
        }

        val existingTitles = allManga.first()
            .map { it.title.trim().lowercase() }
            .filter { it.isNotBlank() }
            .toMutableSet()

        var queued = 0
        var skipped = 0
        val errors = mutableListOf<String>()
        for (item in fetchResult.items) {
            val normalizedTitle = item.title.trim().lowercase()
            val duplicatePending = adminDao.countPendingDuplicate(source.id, item.externalId) > 0
            val duplicateManga = mangaDao.findBySourceExternal(source.id, item.externalId) != null
            val duplicateByTitle = normalizedTitle.isNotBlank() && normalizedTitle in existingTitles
            if (duplicatePending || duplicateManga || duplicateByTitle) {
                skipped++
                continue
            }
            adminDao.upsertPending(item)
            if (normalizedTitle.isNotBlank()) existingTitles.add(normalizedTitle)
            if (publishImmediately) {
                approvePending(item, arabicOnly = arabicOnly).onFailure { err ->
                    errors.add("${item.title}: ${err.message}")
                }
            }
            queued++
        }

        val notes = buildList {
            fetchResult.fallbackNotice?.takeIf { it.isNotBlank() }?.let(::add)
            fetchResult.errorMessage?.takeIf { it.isNotBlank() }?.let(::add)
            addAll(errors)
        }
        val completed = runningJob.copy(
            status = if (errors.isEmpty() && fetchResult.errorMessage == null && fetchResult.fallbackNotice == null) "completed" else "partial",
            itemsFetched = fetchResult.items.size,
            itemsQueued = queued,
            duplicatesSkipped = skipped,
            errorMessage = notes.take(3).joinToString(" | ").ifBlank { null },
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
    ): ImportJobEntity = bulkImportFromSource(
        adapterType = "mangadex",
        query = query,
        originalLanguages = originalLanguages,
        tagIds = tagIds,
        statuses = statuses,
        sort = sort,
        limit = limit,
        offset = offset,
        publishImmediately = publishImmediately,
        arabicOnly = arabicOnly
    )

    suspend fun syncChaptersForMangaDetailed(
        manga: MangaEntity,
        arabicOnly: Boolean = false,
        allowEnglishFallback: Boolean = true,
        backfillMissing: Boolean = true
    ): Result<ChapterSyncReport> = withContext(Dispatchers.IO) {
        val externalId = manga.externalId?.trim().orEmpty()
        val rawSourceId = manga.sourceId?.trim().orEmpty()
        val isMdx = isMangaDexSource(rawSourceId) ||
            (manga.licenseNote.contains("MangaDex", ignoreCase = true) && com.example.data.importer.MangaDexClient.isValidUuid(externalId))
        val effectiveSourceId = if (isMangaDexSource(rawSourceId)) rawSourceId else SourceImporterEngine.MANGADEX_SOURCE_ID
        if (externalId.isBlank() || !isMdx) {
            return@withContext Result.success(
                ChapterSyncReport(addedCount = 0, skippedDuplicates = 0, totalRemote = 0)
            )
        }
        if (!inFlightChapterSyncs.add(manga.id)) {
            return@withContext Result.success(
                ChapterSyncReport(addedCount = 0, skippedDuplicates = 0, totalRemote = 0, partialWarning = "المزامنة قيد التنفيذ بالفعل.")
            )
        }
        val effectiveFallback = if (arabicOnly) false else allowEnglishFallback
        val feed = try {
            lastChapterSyncAtMs[manga.id] = System.currentTimeMillis()
            val fetchResult = if (backfillMissing) {
                importer.mangaDexClient.backfillChaptersDetailed(
                    mangaExternalId = externalId,
                    maxChapters = 5000,
                    allowEnglishFallback = effectiveFallback
                )
            } else {
                importer.mangaDexClient.fetchAllChaptersDetailed(
                    mangaExternalId = externalId,
                    translatedLanguages = if (arabicOnly) listOf("ar") else listOf("ar", "en"),
                    arabicOnly = arabicOnly,
                    allowEnglishFallback = effectiveFallback,
                    maxChapters = 5000
                )
            }
            fetchResult.getOrElse { err ->
                return@withContext Result.failure(err)
            }
        } finally {
            inFlightChapterSyncs.remove(manga.id)
        }

        val existingChapters = chapterDao.getAllForManga(manga.id)
        val existingExternalIds = existingChapters.mapNotNull { it.externalId?.trim()?.takeIf { e -> e.isNotBlank() } }.toMutableSet()
        val existingNumLangKeys = existingChapters.map {
            "${(it.chapterNumber * 100.0).roundToLong()}_${it.language.trim().lowercase().ifBlank { "ar" }}"
        }.toMutableSet()

        var addedCount = 0
        var arabicAddedCount = 0
        var fallbackAddedCount = 0
        var skippedDuplicates = 0
        val toInsert = mutableListOf<ChapterEntity>()
        for (dto in feed.chapters) {
            val langKey = dto.language.trim().lowercase().ifBlank { "ar" }
            if (arabicOnly && langKey != "ar") continue
            val numLangKey = "${(dto.chapterNumber * 100.0).roundToLong()}_$langKey"
            val existingBySrcExt = chapterDao.findBySourceExternal(effectiveSourceId, dto.externalId)
            if (existingBySrcExt != null || dto.externalId in existingExternalIds || numLangKey in existingNumLangKeys) {
                skippedDuplicates++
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
                    language = langKey,
                    pagesCount = dto.pagesCount,
                    approvalStatus = "approved",
                    sourceId = effectiveSourceId,
                    externalId = dto.externalId,
                    externalUrl = dto.externalUrl,
                    pagesFetchedAt = 0L,
                    publishedAt = dto.publishedAt
                )
            )
            existingExternalIds.add(dto.externalId)
            existingNumLangKeys.add(numLangKey)
            addedCount++
            if (langKey == "ar") arabicAddedCount++ else fallbackAddedCount++
        }
        if (toInsert.isNotEmpty()) {
            chapterDao.upsertAll(toInsert)
        }
        val total = chapterDao.countForManga(manga.id)
        val latestAt = chapterDao.latestPublishedAtForManga(manga.id) ?: System.currentTimeMillis()
        mangaDao.updateChapterStats(manga.id, total, latestAt, System.currentTimeMillis())

        val session = preferences.getSessionSnapshot()
        if (session.isSignedIn && session.isAdminVerified && SupabaseConfig.isConfigured) {
            if (toInsert.isNotEmpty()) {
                upsertChaptersBatchRemote(toInsert, session.accessToken)
            }
            val updatedManga = mangaDao.getMangaById(manga.id)
            if (updatedManga != null && (toInsert.isNotEmpty() || manga.chaptersCount != total)) {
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
                        body = "+$addedCount فصل جديد"
                    )
                )
            }
        }
        val allNow = chapterDao.getAllForManga(manga.id).filter { it.chapterNumber.isFinite() }
        val gapsNow = ChapterOrdering.analyzeGaps(allNow)
        Result.success(
            ChapterSyncReport(
                addedCount = addedCount,
                skippedDuplicates = skippedDuplicates,
                totalRemote = feed.totalAvailable,
                usedLanguageFallback = feed.usedLanguageFallback,
                externalOnlySkipped = feed.externalOnlySkipped,
                emptyPagesSkipped = feed.emptyPagesSkipped,
                partialWarning = feed.partialError,
                arabicAddedCount = arabicAddedCount,
                fallbackAddedCount = fallbackAddedCount,
                firstChapterNumber = allNow.minOfOrNull { it.chapterNumber } ?: feed.firstChapterNumber,
                lastChapterNumber = allNow.maxOfOrNull { it.chapterNumber } ?: feed.lastChapterNumber,
                pagesWalked = feed.pagesWalked,
                missingRanges = gapsNow.missingRanges
            )
        )
    }

    suspend fun syncChaptersForManga(
        manga: MangaEntity,
        arabicOnly: Boolean = false,
        allowEnglishFallback: Boolean = true,
        backfillMissing: Boolean = true
    ): Result<Int> = syncChaptersForMangaDetailed(
        manga = manga,
        arabicOnly = arabicOnly,
        allowEnglishFallback = allowEnglishFallback,
        backfillMissing = backfillMissing
    ).map { it.addedCount }

    suspend fun syncNewChaptersForAllManga(
        arabicOnly: Boolean = false,
        allowEnglishFallback: Boolean = true,
        backfillMissing: Boolean = true,
        onProgress: ((current: Int, total: Int, mangaTitle: String) -> Unit)? = null
    ): BulkChapterSyncReport = withContext(Dispatchers.IO) {
        val candidates = allManga.first().filter { m ->
            !m.externalId.isNullOrBlank() && (
                isMangaDexSource(m.sourceId.orEmpty()) ||
                    (m.licenseNote.contains("MangaDex", ignoreCase = true) && com.example.data.importer.MangaDexClient.isValidUuid(m.externalId))
                )
        }
        var totalAdded = 0
        var totalSkipped = 0
        val errors = mutableListOf<String>()
        candidates.forEachIndexed { idx, manga ->
            onProgress?.invoke(idx + 1, candidates.size, manga.title)
            syncChaptersForMangaDetailed(
                manga = manga,
                arabicOnly = arabicOnly,
                allowEnglishFallback = if (arabicOnly) false else allowEnglishFallback,
                backfillMissing = backfillMissing
            ).onSuccess { report ->
                totalAdded += report.addedCount
                totalSkipped += report.skippedDuplicates
                if (!report.partialWarning.isNullOrBlank()) {
                    errors.add("${manga.title}: ${report.partialWarning}")
                }
            }.onFailure { err ->
                errors.add("${manga.title}: ${err.message ?: "خطأ غير معروف"}")
            }
        }
        BulkChapterSyncReport(
            mangaChecked = candidates.size,
            totalChaptersAdded = totalAdded,
            totalSkippedDuplicates = totalSkipped,
            errors = errors
        )
    }

    suspend fun ensureChapterPagesLoaded(
        chapterId: String,
        forceRefresh: Boolean = false
    ): Result<List<ChapterPageEntity>> = withContext(Dispatchers.IO) {
        val chapter = chapterDao.getById(chapterId)
            ?: return@withContext Result.failure(
                ChapterPagesLoadException("الفصل غير موجود في قاعدة البيانات المحلية (chapter_id='$chapterId').")
            )

        val cached = chapterDao.getPages(chapterId)
        val sourceId = chapter.sourceId.orEmpty().trim()
        val extId = chapter.externalId.orEmpty().trim()
        val parentManga = mangaDao.getMangaById(chapter.mangaId)
        val looksLikeMangaDex = isMangaDexSource(sourceId) ||
            chapter.id.startsWith("mdx-") ||
            (com.example.data.importer.MangaDexClient.isValidUuid(extId) &&
                (sourceId.isBlank() ||
                    parentManga?.licenseNote?.contains("MangaDex", ignoreCase = true) == true ||
                    isMangaDexSource(parentManga?.sourceId.orEmpty())))

        val now = System.currentTimeMillis()
        val isMangaDexHostCached = cached.any { it.imageUrl.contains("mangadex.network", ignoreCase = true) }
        val isFreshCache = cached.isNotEmpty() && !forceRefresh &&
            (!looksLikeMangaDex || !isMangaDexHostCached || (now - chapter.pagesFetchedAt) < MANGADEX_AT_HOME_TTL_MS)
        if (isFreshCache) {
            return@withContext Result.success(cached)
        }

        val remotePagesRes = fetchChapterPagesFromSupabase(chapter)
        val remotePages = remotePagesRes.getOrNull().orEmpty()
        val remoteAreEphemeralMdx = remotePages.any { it.imageUrl.contains("mangadex.network", ignoreCase = true) }
        if (remotePages.isNotEmpty() && (!forceRefresh || !looksLikeMangaDex || !remoteAreEphemeralMdx)) {
            chapterDao.deletePagesForChapter(chapter.id)
            chapterDao.upsertPages(remotePages)
            chapterDao.updatePagesMeta(chapter.id, remotePages.size, now)
            return@withContext Result.success(remotePages)
        }

        val resolvedExtId = extId.ifBlank {
            if (chapter.id.startsWith("mdx-")) chapter.id.removePrefix("mdx-") else ""
        }
        if (looksLikeMangaDex && resolvedExtId.isNotBlank()) {
            val lastFailAt = lastFailedAtHomeMs[resolvedExtId] ?: 0L
            if (!forceRefresh && lastFailAt > 0L && (now - lastFailAt) < AT_HOME_RETRY_COOLDOWN_MS) {
                return@withContext Result.failure(
                    ChapterPagesLoadException(
                        diagnosticMessageAr = "تم إيقاف إعادة المحاولة مؤقتاً لتفادي حظر الخادم (429/404). اضغط إعادة المحاولة بعد لحظات.",
                        externalUrl = chapter.externalUrl
                    )
                )
            }
            if (!inFlightAtHomeFetches.add(resolvedExtId)) {
                return@withContext if (cached.isNotEmpty()) Result.success(cached) else Result.success(remotePages)
            }
            val urlsResult = try {
                importer.mangaDexClient.fetchChapterPages(resolvedExtId, preferDataSaver = true)
            } finally {
                inFlightAtHomeFetches.remove(resolvedExtId)
            }
            if (urlsResult.isSuccess) {
                lastFailedAtHomeMs.remove(resolvedExtId)
                val urls = urlsResult.getOrThrow()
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
                val session = preferences.getSessionSnapshot()
                if (session.isSignedIn && session.isAdminVerified && SupabaseConfig.isConfigured) {
                    upsertChapterPagesRemote(chapter, pages, session.accessToken)
                }
                return@withContext Result.success(pages)
            } else {
                lastFailedAtHomeMs[resolvedExtId] = System.currentTimeMillis()
                if (!forceRefresh && remotePages.isNotEmpty()) {
                    chapterDao.deletePagesForChapter(chapter.id)
                    chapterDao.upsertPages(remotePages)
                    chapterDao.updatePagesMeta(chapter.id, remotePages.size, now)
                    return@withContext Result.success(remotePages)
                }
                if (!forceRefresh && cached.isNotEmpty()) {
                    return@withContext Result.success(cached)
                }
                val err = urlsResult.exceptionOrNull()
                val detail = err?.message?.takeIf { it.isNotBlank() } ?: "فشل جلب صور الفصل من خادم MangaDex @Home."
                return@withContext Result.failure(
                    ChapterPagesLoadException(
                        diagnosticMessageAr = detail,
                        externalUrl = chapter.externalUrl,
                        cause = err
                    )
                )
            }
        }

        if (cached.isNotEmpty()) return@withContext Result.success(cached)
        if (remotePages.isNotEmpty()) return@withContext Result.success(remotePages)

        val reason = when {
            chapter.externalUrl.isNotBlank() ->
                "هذا الفصل مرتبط برابط خارجي رسمي فقط ولا يحتوي على صور مستضافة داخل التطبيق."
            remotePagesRes.isFailure ->
                "تعذر جلب الصفحات من Supabase (chapter_pages): ${remotePagesRes.exceptionOrNull()?.message.orEmpty()}"
            sourceId.isBlank() && resolvedExtId.isBlank() ->
                "لا توجد صفوف في جدول chapter_pages لهذا الفصل، كما يفتقر الفصل إلى source_id وexternal_id لجلب الصور تلقائياً من MangaDex."
            resolvedExtId.isBlank() ->
                "لا توجد صور محفوظة لهذا الفصل، وحقل external_id فارغ (source_id='$sourceId')."
            else ->
                "لا توجد صور محفوظة في جدول chapter_pages ولا يتعرف النظام على المصدر '$sourceId' كمصدر MangaDex (external_id='$resolvedExtId')."
        }
        Result.failure(ChapterPagesLoadException(reason, externalUrl = chapter.externalUrl))
    }

    suspend fun loadChapterPages(
        chapterId: String,
        forceRefresh: Boolean = false
    ): Result<List<ChapterPageEntity>> = ensureChapterPagesLoaded(chapterId, forceRefresh)

    suspend fun prefetchChapterPages(chapterId: String): Result<List<ChapterPageEntity>> =
        ensureChapterPagesLoaded(chapterId, forceRefresh = false)

    suspend fun cacheChapterPagesWithProgress(
        chapterId: String,
        originalQuality: Boolean = false,
        onProgress: (Float) -> Unit
    ): Result<Int> = withContext(Dispatchers.IO) {
        onProgress(0.05f)
        val pages = ensureChapterPagesLoaded(chapterId, forceRefresh = false).getOrElse { err ->
            return@withContext Result.failure(err)
        }
        if (pages.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("لا توجد صور متاحة لتحميل هذا الفصل."))
        }
        val loader = context.imageLoader
        var cachedCount = 0
        pages.forEachIndexed { idx, page ->
            val request = ImageRequest.Builder(context)
                .data(page.imageUrl)
                .diskCachePolicy(CachePolicy.ENABLED)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .allowRgb565(!originalQuality)
                .build()
            val result = runCatching { loader.execute(request) }.getOrNull()
            if (result is SuccessResult) {
                cachedCount++
            }
            onProgress(((idx + 1).toFloat() / pages.size.toFloat()).coerceIn(0.05f, 1f))
        }
        if (cachedCount > 0) {
            preferences.markChapterDownloaded(chapterId)
            Result.success(cachedCount)
        } else {
            Result.failure(IllegalStateException("تعذر تنزيل صور الفصل. تحقق من الاتصال."))
        }
    }

    private suspend fun isMangaDexSource(sourceId: String): Boolean {
        if (sourceId.isBlank()) return false
        if (sourceId == SourceImporterEngine.MANGADEX_SOURCE_ID) return true
        return adminDao.getSourceById(sourceId)?.adapterType == "mangadex"
    }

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
            runCatching {
                syncChaptersForManga(
                    manga = manga,
                    arabicOnly = arabicOnly,
                    allowEnglishFallback = !arabicOnly,
                    backfillMissing = !arabicOnly
                )
            }
        } else if (pageUrls.isNotEmpty() || item.bodyText.isNotBlank()) {
            val chapter = ChapterEntity(
                id = "${mangaId}_ch1",
                mangaId = mangaId,
                chapterNumber = 1.0,
                title = if (item.contentType == "novel") "Chapter 1" else "Ch. 1",
                language = "ar",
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
            }
        }
        return System.currentTimeMillis()
    }

    companion object {
        const val CATALOG_PAGE_SIZE = 24
        const val CHAPTERS_PAGE_SIZE = 30
        const val HOME_LATEST_CHAPTERS_LIMIT = 30

        const val CATEGORY_SELECT = "id,slug,name_ar,name_en,name_fr,description,sort_order"
        const val MANGA_LIST_SELECT =
            "id,title,title_alt,description,cover_url,banner_url,author,artist,status,content_type," +
                "origin_country,original_language,approval_status,is_featured,rating_avg,rating_count," +
                "views_count,chapters_count,source_id,external_id,license_note,last_chapter_at,updated_at,created_at"
        const val CHAPTER_LIST_SELECT =
            "id,manga_id,chapter_number,title,language,pages_count,views_count,approval_status," +
                "source_id,external_id,external_url,published_at"
        const val FAVORITE_SELECT = "manga_id,is_following,created_at"
        const val NOTIFICATION_SELECT = "id,manga_id,chapter_id,title,body,is_read,created_at"
        const val SOURCE_SELECT =
            "id,name,base_url,adapter_type,api_endpoint,auth_header_name,schedule_hours,terms_confirmed,enabled,last_status,last_latency_ms,last_error"
        const val PENDING_SELECT =
            "id,source_id,job_id,external_id,content_type,title,description,cover_url,author,artist,categories_text,license_note,page_urls,status,rejection_reason,published_manga_id,created_at"
        const val IMPORT_JOB_SELECT =
            "id,source_id,status,items_fetched,items_queued,duplicates_skipped,error_message,started_at,finished_at"
        const val PROFILE_ADMIN_SELECT =
            "id,username,display_name,avatar_url,bio,preferred_language,reading_direction"

        const val MANGADEX_AT_HOME_TTL_MS = 12 * 60_000L
        const val AT_HOME_RETRY_COOLDOWN_MS = 30_000L

        fun formatChapterNumber(num: Double): String = ChapterOrdering.formatNumber(num)
    }
}
