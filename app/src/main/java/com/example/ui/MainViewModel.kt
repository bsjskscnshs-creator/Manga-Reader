package com.example.ui

import android.app.Activity
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.AppLanguage
import com.example.core.CrashReporter
import com.example.core.GoogleAuthConfig
import com.example.core.GoogleCredentialResult
import com.example.core.GoogleSignInHelper
import com.example.core.ReaderMode
import com.example.core.ReaderSettings
import com.example.core.StoredSession
import com.example.data.local.CategoryEntity
import com.example.data.local.ChapterEntity
import com.example.data.local.ChapterPageEntity
import com.example.data.local.CommentEntity
import com.example.data.local.CommentReactionEntity
import com.example.data.local.FavoriteEntity
import com.example.data.local.ImportJobEntity
import com.example.data.local.MangaEntity
import com.example.data.local.NotificationEntity
import com.example.data.local.PendingContentEntity
import com.example.data.local.ProfileEntity
import com.example.data.local.RatingEntity
import com.example.data.local.ReadingHistoryEntity
import com.example.data.local.ReportEntity
import com.example.data.local.SourceEntity
import com.example.data.importer.MangaDexTag
import com.example.data.remote.AuthSettingsStatus
import com.example.data.repository.MangaRepository
import com.example.data.repository.SyncState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class LibrarySort { LATEST, MOST_READ, TOP_RATED }

data class LibraryFilter(
    val query: String = "",
    val categorySlug: String? = null,
    val status: String? = null,
    val contentType: String? = null, // null | manga | novel
    val originCountry: String? = null, // null | JP | KR | CN
    val arabicOnly: Boolean = true,
    val sort: LibrarySort = LibrarySort.LATEST,
    val pageLimit: Int = 24
)

class MainViewModel(val repository: MangaRepository) : ViewModel() {

    val language: StateFlow<AppLanguage> = repository.preferences.language
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppLanguage.AR)

    val readerSettings: StateFlow<ReaderSettings> = repository.preferences.readerSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ReaderSettings())

    val session: StateFlow<StoredSession> = repository.preferences.session
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StoredSession())

    val syncState: StateFlow<SyncState> = repository.syncState

    val authSettingsStatus: StateFlow<AuthSettingsStatus> = repository.authSettingsStatus

    val catalogHasMore: StateFlow<Boolean> = repository.catalogHasMore
    val isLoadingCatalogPage: StateFlow<Boolean> = repository.isLoadingCatalogPage

    private val _chaptersHasMoreMap = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val chaptersHasMoreMap: StateFlow<Map<String, Boolean>> = _chaptersHasMoreMap.asStateFlow()

    private val _isLoadingMoreChapters = MutableStateFlow(false)
    val isLoadingMoreChapters: StateFlow<Boolean> = _isLoadingMoreChapters.asStateFlow()

    val approvedManga: StateFlow<List<MangaEntity>> = repository.approvedManga
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mangaIdsWithArabicChapters: StateFlow<Set<String>> = repository.observeMangaIdsWithLanguage("ar")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val chapterCountsByManga: StateFlow<Map<String, Int>> = repository.observeChapterCountsByManga()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val chapterSortAscending: StateFlow<Boolean> = repository.preferences.chapterSortAscending
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val arabicOnlyPreference: StateFlow<Boolean> = repository.preferences.arabicOnlyFilter
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val downloadedChapterIds: StateFlow<Set<String>> = repository.observeDownloadedChapterIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val allManga: StateFlow<List<MangaEntity>> = repository.allManga
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val latestChapters: StateFlow<List<ChapterEntity>> = repository.latestChapters
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val categories: StateFlow<List<CategoryEntity>> = repository.categories
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sources: StateFlow<List<SourceEntity>> = repository.sources
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val importJobs: StateFlow<List<ImportJobEntity>> = repository.importJobs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingItems: StateFlow<List<PendingContentEntity>> = repository.pendingItems
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reports: StateFlow<List<ReportEntity>> = repository.reports
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val profiles: StateFlow<List<ProfileEntity>> = repository.profiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allComments: StateFlow<List<CommentEntity>> = repository.allComments
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingCount: StateFlow<Int> = repository.pendingCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val openReportsCount: StateFlow<Int> = repository.openReportsCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val totalChaptersCount: StateFlow<Int> = repository.totalChaptersCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val profilesCount: StateFlow<Int> = repository.profilesCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _libraryFilter = MutableStateFlow(LibraryFilter())
    val libraryFilter: StateFlow<LibraryFilter> = _libraryFilter.asStateFlow()

    private val _uiMessage = MutableStateFlow<String?>(null)
    val uiMessage: StateFlow<String?> = _uiMessage.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _authInfoMessage = MutableStateFlow<String?>(null)
    val authInfoMessage: StateFlow<String?> = _authInfoMessage.asStateFlow()

    private val _pendingVerificationEmail = MutableStateFlow<String?>(null)
    val pendingVerificationEmail: StateFlow<String?> = _pendingVerificationEmail.asStateFlow()

    private val _pendingVerificationDisplayName = MutableStateFlow("")
    val pendingVerificationDisplayName: StateFlow<String> = _pendingVerificationDisplayName.asStateFlow()

    /** Volatile in-memory copy strictly used for the "Already confirmed via email link?" check; never persisted or logged. */
    private var pendingVerificationPassword: String = ""

    private val lastOtpSentAtByEmail = mutableMapOf<String, Long>()

    private val _otpCooldownSeconds = MutableStateFlow(0)
    val otpCooldownSeconds: StateFlow<Int> = _otpCooldownSeconds.asStateFlow()
    private var otpCooldownJob: kotlinx.coroutines.Job? = null

    private val _profileSaveError = MutableStateFlow<String?>(null)
    val profileSaveError: StateFlow<String?> = _profileSaveError.asStateFlow()

    private val _profileSavedToken = MutableStateFlow(0)
    val profileSavedToken: StateFlow<Int> = _profileSavedToken.asStateFlow()

    private val _isSessionLoaded = MutableStateFlow(false)
    val isSessionLoaded: StateFlow<Boolean> = _isSessionLoaded.asStateFlow()

    private val _mangaDexTags = MutableStateFlow<List<MangaDexTag>>(emptyList())
    val mangaDexTags: StateFlow<List<MangaDexTag>> = _mangaDexTags.asStateFlow()

    private val _isLoadingPages = MutableStateFlow(false)
    val isLoadingPages: StateFlow<Boolean> = _isLoadingPages.asStateFlow()

    private val _pagesError = MutableStateFlow<String?>(null)
    val pagesError: StateFlow<String?> = _pagesError.asStateFlow()

    private val _isSyncingChapters = MutableStateFlow(false)
    val isSyncingChapters: StateFlow<Boolean> = _isSyncingChapters.asStateFlow()

    private val _isBulkSyncingChapters = MutableStateFlow(false)
    val isBulkSyncingChapters: StateFlow<Boolean> = _isBulkSyncingChapters.asStateFlow()

    private val _bulkSyncProgress = MutableStateFlow<String?>(null)
    val bulkSyncProgress: StateFlow<String?> = _bulkSyncProgress.asStateFlow()

    private val _chapterDownloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val chapterDownloadProgress: StateFlow<Map<String, Float>> = _chapterDownloadProgress.asStateFlow()

    private val _isBatchDownloading = MutableStateFlow(false)
    val isBatchDownloading: StateFlow<Boolean> = _isBatchDownloading.asStateFlow()

    private var lastOAuthLaunchMs: Long = 0L

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeUserId: Flow<String> = session.map { it.userId.ifBlank { "local" } }

    @OptIn(ExperimentalCoroutinesApi::class)
    val favorites: StateFlow<List<FavoriteEntity>> = activeUserId
        .flatMapLatest { repository.observeFavorites(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val readingHistory: StateFlow<List<ReadingHistoryEntity>> = activeUserId
        .flatMapLatest { repository.observeHistory(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val notifications: StateFlow<List<NotificationEntity>> = activeUserId
        .flatMapLatest { repository.observeNotifications(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val readChapterIds: StateFlow<Set<String>> = activeUserId
        .flatMapLatest { repository.observeReadChapterIds(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private val syncExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("MainViewModel", "Caught coroutine error safely: ${throwable.message}", throwable)
        _isSessionLoaded.value = true
        _isBusy.value = false
        _isRefreshing.value = false
        CrashReporter.record(throwable, source = "viewmodel_coroutine", isFatal = false, persist = false)
    }

    init {
        viewModelScope.launch(syncExceptionHandler) {
            try {
                repository.preferences.session.first()
                val savedArabicOnly = repository.preferences.arabicOnlyFilter.first()
                _libraryFilter.value = _libraryFilter.value.copy(arabicOnly = savedArabicOnly)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w("MainViewModel", "Preferences read warning: ${t.message}")
            } finally {
                _isSessionLoaded.value = true
            }
            runCatching { repository.ensureDefaultCategories() }
            runCatching { repository.checkSupabaseAndSync() }
            while (isActive) {
                delay(15 * 60_000L)
                runCatching { repository.checkSupabaseAndSync() }
                runCatching { repository.syncEnabledSources(respectSchedule = true) }
            }
        }
    }

    fun consumeMessage() {
        _uiMessage.value = null
    }

    fun clearAuthError() {
        _authError.value = null
    }

    fun clearAuthInfoMessage() {
        _authInfoMessage.value = null
    }

    private fun remainingCooldownForEmail(email: String, cooldownSeconds: Int = 60): Int {
        val lastSentAt = lastOtpSentAtByEmail[email.trim().lowercase()] ?: return 0
        val elapsedSec = ((System.currentTimeMillis() - lastSentAt) / 1000L).toInt()
        return (cooldownSeconds - elapsedSec).coerceAtLeast(0)
    }

    private fun recordOtpSent(email: String, cooldownSeconds: Int = 60) {
        val key = email.trim().lowercase()
        if (key.isNotEmpty()) {
            lastOtpSentAtByEmail[key] = System.currentTimeMillis()
        }
        startOtpCooldown(cooldownSeconds)
    }

    private fun startOtpCooldown(seconds: Int = 60) {
        otpCooldownJob?.cancel()
        _otpCooldownSeconds.value = seconds.coerceAtLeast(0)
        if (_otpCooldownSeconds.value <= 0) return
        otpCooldownJob = viewModelScope.launch {
            while (_otpCooldownSeconds.value > 0) {
                delay(1000L)
                _otpCooldownSeconds.value = (_otpCooldownSeconds.value - 1).coerceAtLeast(0)
            }
        }
    }

    fun clearPendingVerification(clearMessages: Boolean = true) {
        otpCooldownJob?.cancel()
        otpCooldownJob = null
        _otpCooldownSeconds.value = 0
        _pendingVerificationEmail.value = null
        _pendingVerificationDisplayName.value = ""
        pendingVerificationPassword = ""
        if (clearMessages) {
            _authError.value = null
            _authInfoMessage.value = null
        }
    }

    override fun onCleared() {
        otpCooldownJob?.cancel()
        pendingVerificationPassword = ""
        super.onCleared()
    }

    fun clearProfileSaveError() {
        _profileSaveError.value = null
    }

    fun showMessage(msg: String) {
        _uiMessage.value = msg
    }

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    fun checkConnection() {
        if (_isBusy.value) return
        viewModelScope.launch(syncExceptionHandler) {
            _isBusy.value = true
            try {
                val ping = repository.checkSupabaseAndSync()
                val settings = repository.authSettingsStatus.value
                if (ping.ok || ping.isPermissionDenied) {
                    val err = _authError.value.orEmpty()
                    if (err.contains("SUPABASE_ANON_KEY") || err.contains("غير مضاف")) {
                        _authError.value = null
                    }
                }
                if (settings.checked && settings.reachable && settings.googleEnabled) {
                    val info = _authInfoMessage.value.orEmpty()
                    if (info.contains("غير مفعّل")) {
                        _authInfoMessage.value = null
                    }
                }
                _uiMessage.value = when {
                    ping.ok && settings.googleEnabled -> "✓ ${ping.message} · البريد وGoogle مفعّلان"
                    ping.ok && settings.checked && settings.reachable && !settings.googleEnabled ->
                        "✓ ${ping.message} · البريد مفعّل (مزوّد Google غير مفعّل بعد)"
                    ping.isPermissionDenied -> ping.message
                    !ping.ok -> ping.message
                    else -> ping.message
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun pullToRefreshSync(doneMessage: String) {
        viewModelScope.launch(syncExceptionHandler) {
            _isRefreshing.value = true
            try {
                repository.checkSupabaseAndSync()
                val queued = if (session.value.isDeveloperAuthorized) {
                    repository.syncEnabledSources(respectSchedule = true)
                } else {
                    0
                }
                _uiMessage.value = if (queued > 0) "✓ $queued" else doneMessage
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun setLanguage(lang: AppLanguage) {
        viewModelScope.launch { repository.preferences.setLanguage(lang) }
    }

    fun setReaderMode(mode: ReaderMode) {
        viewModelScope.launch { repository.preferences.setReaderMode(mode) }
    }

    fun setBrightness(value: Float) {
        viewModelScope.launch { repository.preferences.setBrightness(value) }
    }

    fun setAutoScrollSpeed(speed: Float) {
        viewModelScope.launch { repository.preferences.setAutoScrollSpeed(speed) }
    }

    fun setOriginalImageQuality(original: Boolean) {
        viewModelScope.launch { repository.preferences.setOriginalImageQuality(original) }
    }

    fun updateSearchQuery(query: String) {
        _libraryFilter.value = _libraryFilter.value.copy(query = query, pageLimit = 24)
    }

    fun selectCategoryFilter(slug: String?) {
        _libraryFilter.value = _libraryFilter.value.copy(categorySlug = slug, pageLimit = 24)
    }

    fun selectStatusFilter(status: String?) {
        _libraryFilter.value = _libraryFilter.value.copy(status = status, pageLimit = 24)
    }

    fun selectContentTypeFilter(type: String?) {
        _libraryFilter.value = _libraryFilter.value.copy(contentType = type, pageLimit = 24)
    }

    fun selectOriginCountryFilter(origin: String?) {
        _libraryFilter.value = _libraryFilter.value.copy(originCountry = origin, pageLimit = 24)
    }

    fun selectArabicOnlyFilter(enabled: Boolean) {
        _libraryFilter.value = _libraryFilter.value.copy(arabicOnly = enabled, pageLimit = 24)
        viewModelScope.launch { repository.preferences.setArabicOnlyFilter(enabled) }
    }

    fun setChapterSortAscending(ascending: Boolean) {
        viewModelScope.launch { repository.preferences.setChapterSortAscending(ascending) }
    }

    fun markChapterRead(chapterId: String) {
        viewModelScope.launch { repository.markChapterRead(currentUserId(), chapterId) }
    }

    fun toggleChapterRead(chapterId: String) {
        viewModelScope.launch { repository.toggleChapterRead(currentUserId(), chapterId) }
    }

    fun selectSort(sort: LibrarySort) {
        _libraryFilter.value = _libraryFilter.value.copy(sort = sort)
    }

    fun loadMoreLibrary() {
        _libraryFilter.value = _libraryFilter.value.copy(pageLimit = _libraryFilter.value.pageLimit + 24)
        viewModelScope.launch(syncExceptionHandler) {
            repository.loadNextCatalogPage(limit = 24)
        }
    }

    fun currentUserId(): String = session.value.userId.ifBlank { "local" }

    fun observeManga(id: String): Flow<MangaEntity?> = repository.observeManga(id)
    fun observeChapters(mangaId: String): Flow<List<ChapterEntity>> = repository.observeChapters(mangaId)
    fun observePages(chapterId: String): Flow<List<ChapterPageEntity>> = repository.observePages(chapterId)
    fun observeFavorite(mangaId: String): Flow<FavoriteEntity?> = repository.observeFavorite(currentUserId(), mangaId)
    fun observeHistoryForManga(mangaId: String): Flow<ReadingHistoryEntity?> =
        repository.observeHistoryForManga(currentUserId(), mangaId)
    fun observeUserRating(mangaId: String): Flow<RatingEntity?> = repository.observeUserRating(currentUserId(), mangaId)
    fun observeComments(mangaId: String): Flow<List<CommentEntity>> = repository.observeComments(mangaId)
    fun observeCommentReactions(mangaId: String): Flow<List<CommentReactionEntity>> =
        repository.observeCommentReactionsForManga(mangaId)

    fun recordView(mangaId: String) {
        viewModelScope.launch { repository.recordMangaView(mangaId) }
    }

    fun toggleFavorite(mangaId: String) {
        viewModelScope.launch { repository.toggleFavorite(currentUserId(), mangaId) }
    }

    fun toggleFollow(mangaId: String) {
        viewModelScope.launch { repository.toggleFollow(currentUserId(), mangaId) }
    }

    fun saveProgress(
        mangaId: String,
        chapterId: String,
        chapterNumber: Double,
        chapterTitle: String,
        page: Int,
        totalPages: Int
    ) {
        viewModelScope.launch {
            repository.saveReadingProgress(
                userId = currentUserId(),
                mangaId = mangaId,
                chapterId = chapterId,
                chapterNumber = chapterNumber,
                chapterTitle = chapterTitle,
                lastPage = page,
                totalPages = totalPages
            )
        }
    }

    fun clearHistory() {
        viewModelScope.launch { repository.clearReadingHistory(currentUserId()) }
    }

    fun rateManga(mangaId: String, score: Int) {
        viewModelScope.launch { repository.submitRating(currentUserId(), mangaId, score) }
    }

    fun refreshCommentsFromSupabase(mangaId: String) {
        if (mangaId.isBlank()) return
        viewModelScope.launch(syncExceptionHandler) {
            repository.syncCommentsForManga(mangaId)
        }
    }

    fun postComment(mangaId: String, body: String, chapterId: String? = null, parentId: String? = null) {
        viewModelScope.launch(syncExceptionHandler) {
            val author = session.value.displayName.ifBlank { session.value.email.substringBefore("@").ifBlank { "قارئ" } }
            repository.addComment(
                userId = currentUserId(),
                authorName = author,
                mangaId = mangaId,
                body = body,
                chapterId = chapterId,
                parentId = parentId
            )
        }
    }

    fun toggleCommentReaction(commentId: String, reaction: String) {
        viewModelScope.launch(syncExceptionHandler) {
            repository.toggleCommentReaction(currentUserId(), commentId, reaction)
        }
    }

    fun deleteComment(commentId: String) {
        viewModelScope.launch(syncExceptionHandler) { repository.deleteComment(commentId) }
    }

    fun reportComment(mangaId: String, mangaTitle: String, comment: CommentEntity, reason: String) {
        viewModelScope.launch(syncExceptionHandler) {
            repository.submitReport(
                userId = currentUserId(),
                mangaId = mangaId,
                mangaTitle = mangaTitle,
                chapterId = comment.chapterId,
                chapterNumber = null,
                reportType = "comment_abuse",
                description = "بلاغ على تعليق (${comment.authorName}): ${comment.body.take(120)} | السبب: $reason"
            )
            _uiMessage.value = "تم إرسال البلاغ على التعليق للمراجعة."
        }
    }

    fun submitReport(
        mangaId: String?,
        mangaTitle: String,
        chapterId: String?,
        chapterNumber: Double?,
        reportType: String,
        description: String,
        successMsg: String
    ) {
        viewModelScope.launch {
            repository.submitReport(currentUserId(), mangaId, mangaTitle, chapterId, chapterNumber, reportType, description)
            _uiMessage.value = successMsg
        }
    }

    fun markNotificationRead(id: String) {
        viewModelScope.launch { repository.markNotificationRead(id) }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch { repository.markAllNotificationsRead(currentUserId()) }
    }

    fun signIn(email: String, password: String) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            _authInfoMessage.value = null
            repository.signIn(email, password)
                .onSuccess {
                    clearPendingVerification()
                    val roleNote = if (it.isDeveloperAuthorized) " · وضع المطور" else ""
                    _uiMessage.value = "✓ تم تسجيل الدخول: ${it.email}$roleNote"
                }
                .onFailure {
                    val msg = it.message ?: "فشل تسجيل الدخول."
                    _authError.value = msg
                    _uiMessage.value = msg
                }
            _isBusy.value = false
        }
    }

    private suspend fun ensureGoogleProviderEnabled(): AuthSettingsStatus {
        val current = authSettingsStatus.value
        return if (current.checked && current.reachable) current else repository.refreshAuthSettings()
    }

    private fun googleDisabledGuidance(): String =
        "مزوّد Google غير مفعّل حالياً في خادم Supabase (Authentication → Providers → Google). " +
            "فعّله مع Web Client ID/Secret وأضف mymanga://auth-callback في Redirect URLs، ثم اضغط «إعادة الفحص»."

    fun signInWithGoogle(activity: Activity) {
        if (_isBusy.value) return
        _authError.value = null
        _authInfoMessage.value = null
        if (!GoogleAuthConfig.isConfigured) {
            signInWithGoogleBrowser(activity)
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            val settings = authSettingsStatus.value
            if (settings.checked && settings.reachable && !settings.googleEnabled) {
                val info = googleDisabledGuidance()
                _authInfoMessage.value = info
                _uiMessage.value = "مزوّد Google غير مفعّل في Supabase Auth — اضغط إعادة الفحص بعد التفعيل."
                _isBusy.value = false
                return@launch
            }

            when (val credResult = GoogleSignInHelper.requestGoogleIdToken(activity)) {
                is GoogleCredentialResult.Success -> {
                    repository.signInWithGoogle(credResult.idToken, credResult.rawNonce)
                        .onSuccess {
                            clearPendingVerification()
                            val roleNote = if (it.isDeveloperAuthorized) " · وضع المطور" else ""
                            _uiMessage.value = "✓ تم تسجيل الدخول عبر Google: ${it.email}$roleNote"
                        }
                        .onFailure { err ->
                            val msg = err.message ?: "تعذر إتمام الدخول عبر Google في Supabase."
                            Log.e(GoogleSignInHelper.LOG_TAG, "Supabase signInWithGoogle failed: $msg", err)
                            if (msg.contains("غير مفعّل")) {
                                _authInfoMessage.value = googleDisabledGuidance()
                            } else {
                                _authError.value = msg
                            }
                            _uiMessage.value = msg
                        }
                    _isBusy.value = false
                }
                is GoogleCredentialResult.Cancelled -> {
                    Log.i(GoogleSignInHelper.LOG_TAG, "User cancelled Google picker | detail=${credResult.detail}")
                    _uiMessage.value = "تم إلغاء اختيار حساب Google."
                    _isBusy.value = false
                }
                is GoogleCredentialResult.NoCredentials -> {
                    Log.w(GoogleSignInHelper.LOG_TAG, "No Google credentials available in Credential Manager | detail=${credResult.detail}")
                    val liveSettings = ensureGoogleProviderEnabled()
                    if (liveSettings.reachable && !liveSettings.googleEnabled) {
                        val info = "لم يعثر Credential Manager على حساب Google محفوظ على الجهاز، كما أن مزوّد Google غير مفعّل بعد في Supabase Auth.\n" +
                            "فعّل Google من لوحة تحكم Supabase (Authentication → Providers → Google) وأضف mymanga://auth-callback في Redirect URLs، ثم اضغط «إعادة الفحص»."
                        _authInfoMessage.value = info
                        _uiMessage.value = "مزوّد Google غير مفعّل في Supabase Auth."
                        _isBusy.value = false
                    } else {
                        val info = "لا توجد بيانات Google محفوظة في Credential Manager — جارٍ المتابعة عبر المتصفح (Chrome OAuth)..."
                        _authInfoMessage.value = info
                        _uiMessage.value = info
                        _isBusy.value = false
                        launchGoogleOAuthCustomTab(activity)
                    }
                }
                is GoogleCredentialResult.TechnicalFailure -> {
                    Log.e(
                        GoogleSignInHelper.LOG_TAG,
                        "Credential Manager TechnicalFailure | ${credResult.exceptionType} | ${credResult.errorType} | ${credResult.rawMessage}"
                    )
                    if (credResult.shouldFallbackToOAuth) {
                        val liveSettings = ensureGoogleProviderEnabled()
                        if (liveSettings.reachable && !liveSettings.googleEnabled) {
                            _authInfoMessage.value = googleDisabledGuidance()
                            _uiMessage.value = "مزوّد Google غير مفعّل في Supabase Auth."
                            _isBusy.value = false
                        } else {
                            _authInfoMessage.value = credResult.arabicMessage
                            _uiMessage.value = credResult.arabicMessage
                            _isBusy.value = false
                            launchGoogleOAuthCustomTab(activity)
                        }
                    } else {
                        _authError.value = credResult.arabicMessage
                        _uiMessage.value = credResult.arabicMessage
                        _isBusy.value = false
                    }
                }
            }
        }
    }

    fun signInWithGoogleBrowser(activity: Activity) {
        if (_isBusy.value) return
        _authError.value = null
        _authInfoMessage.value = null
        viewModelScope.launch {
            _isBusy.value = true
            val liveSettings = ensureGoogleProviderEnabled()
            if (liveSettings.reachable && !liveSettings.googleEnabled) {
                _authInfoMessage.value = googleDisabledGuidance()
                _uiMessage.value = "مزوّد Google غير مفعّل في Supabase Auth — اضغط إعادة الفحص بعد التفعيل."
                _isBusy.value = false
                return@launch
            }
            _isBusy.value = false
            launchGoogleOAuthCustomTab(activity)
        }
    }

    private fun launchGoogleOAuthCustomTab(activity: Activity) {
        val now = System.currentTimeMillis()
        if (now - lastOAuthLaunchMs < 1500L) return
        lastOAuthLaunchMs = now
        viewModelScope.launch {
            val oauthUrl = repository.prepareGoogleOAuthUrl()
            GoogleSignInHelper.launchCustomTabOAuth(activity, oauthUrl)
                .onFailure { err ->
                    val msg = "تعذر فتح المتصفح لتسجيل الدخول عبر Google: ${err.message.orEmpty()}"
                    _authError.value = msg
                    _uiMessage.value = msg
                }
        }
    }

    fun handleOAuthCallbackUri(uri: Uri) {
        val parsed = com.example.data.remote.AuthCallbackParser.parse(uri.toString())
        val isSignupLink = parsed is com.example.data.remote.AuthCallbackParseResult.Valid &&
            parsed.callback.isSignupVerification
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            _authInfoMessage.value = null
            repository.handleOAuthCallback(uri)
                .onSuccess {
                    clearPendingVerification()
                    val roleNote = if (it.isDeveloperAuthorized) " · وضع المطور" else ""
                    _uiMessage.value = if (isSignupLink) {
                        "✓ تم تأكيد البريد الإلكتروني وتفعيل الحساب: ${it.email}$roleNote"
                    } else {
                        "✓ تم تسجيل الدخول عبر Google: ${it.email}$roleNote"
                    }
                }
                .onFailure {
                    val msg = it.message ?: if (isSignupLink) {
                        "تعذر إتمام تأكيد البريد الإلكتروني من الرابط."
                    } else {
                        "فشل إتمام الدخول عبر Google."
                    }
                    if (msg.contains("غير مفعّل")) {
                        _authInfoMessage.value = googleDisabledGuidance()
                    } else {
                        _authError.value = msg
                    }
                    _uiMessage.value = msg
                }
            _isBusy.value = false
        }
    }

    fun signUp(email: String, password: String, displayName: String, confirmEmailHint: String) {
        if (_isBusy.value) return
        val normalizedEmail = email.trim()
        val normalizedName = displayName.trim()
        val remaining = remainingCooldownForEmail(normalizedEmail)
        if (remaining > 0) {
            _pendingVerificationEmail.value = normalizedEmail
            _pendingVerificationDisplayName.value = normalizedName
            pendingVerificationPassword = password
            startOtpCooldown(remaining)
            val msg = "تم إرسال رمز تحقق إلى $normalizedEmail منذ لحظات. يرجى الانتظار ${remaining} ثانية قبل إعادة الإرسال."
            _authInfoMessage.value = msg
            _uiMessage.value = msg
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            _authInfoMessage.value = null
            repository.signUp(normalizedEmail, password, normalizedName)
                .onSuccess { immediate ->
                    if (immediate) {
                        clearPendingVerification()
                        _uiMessage.value = "✓ تم إنشاء الحساب والدخول: $normalizedEmail"
                    } else {
                        _pendingVerificationEmail.value = normalizedEmail
                        _pendingVerificationDisplayName.value = normalizedName
                        pendingVerificationPassword = password
                        _authInfoMessage.value = "تم طلب رسالة التفعيل إلى $normalizedEmail. تحقق من البريد الوارد والرسائل غير المرغوب فيها (Spam/Promotions)."
                        _uiMessage.value = confirmEmailHint
                        recordOtpSent(normalizedEmail, 60)
                    }
                }
                .onFailure {
                    val msg = it.message ?: "تعذر إنشاء الحساب."
                    _authError.value = msg
                    _uiMessage.value = msg
                }
            _isBusy.value = false
        }
    }

    fun verifySignupOtp(codeOrLink: String) {
        if (_isBusy.value) return
        val raw = codeOrLink.trim()
        if (com.example.data.remote.AuthCallbackParser.looksLikeUrl(raw)) {
            verifyConfirmationLink(raw)
            return
        }
        val email = _pendingVerificationEmail.value.orEmpty().trim()
        val cleanCode = com.example.data.remote.AuthCallbackParser.normalizeOtpToken(raw)
        if (email.isBlank()) {
            val msg = "لا يوجد بريد قيد الانتظار. أنشئ حساباً أولاً."
            _authError.value = msg
            _uiMessage.value = msg
            return
        }
        if (cleanCode.length < 4) {
            val msg = "يرجى إدخال رمز التحقق المكوّن من 6 إلى 8 أرقام (أو لصق رابط التأكيد كاملاً)."
            _authError.value = msg
            _uiMessage.value = msg
            return
        }
        val displayName = _pendingVerificationDisplayName.value
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            _authInfoMessage.value = null
            repository.verifySignupOtp(email, cleanCode, displayName)
                .onSuccess { sessionData ->
                    clearPendingVerification()
                    val roleNote = if (sessionData.isDeveloperAuthorized) " · وضع المطور" else ""
                    _uiMessage.value = "✓ تم تأكيد البريد وتفعيل الحساب: ${sessionData.email}$roleNote"
                }
                .onFailure { err ->
                    val msg = err.message ?: "رمز التحقق غير صحيح أو منتهي الصلاحية."
                    _authError.value = msg
                    _uiMessage.value = msg
                }
            _isBusy.value = false
        }
    }

    fun verifyConfirmationLink(rawLink: String) {
        if (_isBusy.value) return
        val cleanLink = rawLink.trim()
        if (cleanLink.isBlank()) {
            val msg = "يرجى لصق رابط التأكيد من رسالة البريد الإلكتروني أولاً."
            _authError.value = msg
            _uiMessage.value = msg
            return
        }
        val displayName = _pendingVerificationDisplayName.value
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            _authInfoMessage.value = null
            repository.verifyConfirmationLink(cleanLink, displayName)
                .onSuccess { sessionData ->
                    clearPendingVerification()
                    val roleNote = if (sessionData.isDeveloperAuthorized) " · وضع المطور" else ""
                    _uiMessage.value = "✓ تم تأكيد البريد وتفعيل الحساب: ${sessionData.email}$roleNote"
                }
                .onFailure { err ->
                    val msg = err.message ?: "تعذر التحقق من رابط التأكيد."
                    _authError.value = msg
                    _uiMessage.value = msg
                }
            _isBusy.value = false
        }
    }

    fun checkConfirmedViaEmailLink() {
        if (_isBusy.value) return
        val email = _pendingVerificationEmail.value.orEmpty().trim()
        val password = pendingVerificationPassword
        if (email.isBlank() || password.isBlank()) {
            clearPendingVerification(clearMessages = false)
            _authError.value = null
            val msg = "إذا ضغطت على رابط التفعيل في بريدك الإلكتروني، يمكنك الآن تسجيل الدخول بالبريد وكلمة المرور."
            _authInfoMessage.value = msg
            _uiMessage.value = msg
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            _authInfoMessage.value = null
            repository.signIn(email, password)
                .onSuccess { sessionData ->
                    clearPendingVerification()
                    val roleNote = if (sessionData.isDeveloperAuthorized) " · وضع المطور" else ""
                    _uiMessage.value = "✓ تم تأكيد البريد وتسجيل الدخول: ${sessionData.email}$roleNote"
                }
                .onFailure { err ->
                    val raw = err.message.orEmpty()
                    val msg = if (raw.contains("غير مؤكد")) {
                        "لم يتم تأكيد البريد بعد في الخادم. افتح رسالة التفعيل (وتحقق من Spam/Promotions) واضغط الرابط أو أدخل الرمز الرقمي."
                    } else {
                        raw.ifBlank { "تعذر التحقق من حالة التفعيل حالياً." }
                    }
                    _authError.value = msg
                    _uiMessage.value = msg
                }
            _isBusy.value = false
        }
    }

    fun resendSignupOtp() {
        if (_isBusy.value) return
        val email = _pendingVerificationEmail.value.orEmpty().trim()
        if (email.isBlank()) return
        val remaining = maxOf(_otpCooldownSeconds.value, remainingCooldownForEmail(email))
        if (remaining > 0) {
            startOtpCooldown(remaining)
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            repository.resendSignupOtp(email)
                .onSuccess {
                    recordOtpSent(email, 60)
                    val msg = "✓ تم إعادة إرسال رسالة التحقق إلى $email. تحقق من الوارد وSpam/Promotions."
                    _authInfoMessage.value = msg
                    _uiMessage.value = msg
                }
                .onFailure { err ->
                    val msg = err.message ?: "تعذر إعادة إرسال رمز التحقق."
                    _authError.value = msg
                    _uiMessage.value = msg
                }
            _isBusy.value = false
        }
    }

    fun resetPassword(email: String, sentMsg: String) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            _authInfoMessage.value = null
            repository.resetPassword(email)
                .onSuccess { _uiMessage.value = sentMsg }
                .onFailure {
                    val msg = it.message ?: "تعذر إرسال رابط استعادة كلمة المرور."
                    _authError.value = msg
                    _uiMessage.value = msg
                }
            _isBusy.value = false
        }
    }

    fun signOut() {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            clearPendingVerification()
            repository.signOut()
            _isBusy.value = false
            _uiMessage.value = "تم تسجيل الخروج بنجاح."
        }
    }

    fun updateProfileWithAvatar(displayName: String, bio: String, avatarUri: Uri?, existingUrl: String) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _profileSaveError.value = null

            val finalUrl = if (avatarUri != null) {
                val uploadResult = repository.uploadAvatar(avatarUri)
                if (uploadResult.isFailure) {
                    val errMsg = "فشل رفع الصورة الرمزية: ${uploadResult.exceptionOrNull()?.message ?: "خطأ غير معروف"}"
                    _profileSaveError.value = errMsg
                    _uiMessage.value = errMsg
                    _isBusy.value = false
                    return@launch
                }
                uploadResult.getOrThrow()
            } else {
                existingUrl
            }

            repository.updateProfile(displayName, bio, finalUrl)
                .onSuccess {
                    _profileSavedToken.value = _profileSavedToken.value + 1
                    _uiMessage.value = "✓ تم حفظ الملف الشخصي بنجاح."
                }
                .onFailure { err ->
                    val errMsg = "فشل حفظ الملف الشخصي: ${err.message ?: "تحقق من سياسات RLS والاتصال."}"
                    _profileSaveError.value = errMsg
                    _uiMessage.value = errMsg
                }
            _isBusy.value = false
        }
    }

    // ADMIN
    fun saveManga(item: MangaEntity, coverUri: Uri?) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.upsertManga(item, coverUri)
                .onSuccess { _uiMessage.value = "✓ ${item.title}" }
                .onFailure { err ->
                    _uiMessage.value = "⚠ ${item.title} — تعذرت المزامنة مع Supabase: ${err.message.orEmpty()}"
                }
            _isBusy.value = false
        }
    }

    fun deleteManga(id: String) {
        if (!session.value.isDeveloperAuthorized) {
            _uiMessage.value = "الحذف متاح للمشرفين فقط."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            repository.deleteManga(id)
                .onSuccess {
                    _uiMessage.value = "✓ تم حذف العمل وجميع الفصول والصفحات المرتبطة به."
                }
                .onFailure { err ->
                    _uiMessage.value = "✗ فشل الحذف من Supabase: ${err.message.orEmpty()}"
                }
            _isBusy.value = false
        }
    }

    fun deleteMangaCascade(ids: List<String>, onFinished: () -> Unit = {}) {
        if (!session.value.isDeveloperAuthorized) {
            _uiMessage.value = "الحذف الجماعي متاح للمشرفين فقط."
            return
        }
        if (ids.isEmpty() || _isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            val report = repository.deleteMangaCascade(ids)
            _isBusy.value = false
            _uiMessage.value = when {
                report.failedCount == 0 -> "✓ تم حذف ${report.deletedCount} عمل وجميع فصولها وصفحاتها نهائياً."
                report.deletedCount > 0 -> "✓ حُذف ${report.deletedCount} · ✗ فشل ${report.failedCount}: ${report.errorMessage.orEmpty()}"
                else -> "✗ تعذر الحذف من Supabase: ${report.errorMessage.orEmpty()}"
            }
            onFinished()
        }
    }

    fun saveChapter(chapter: ChapterEntity, urlsText: String, imageUris: List<Uri>) {
        viewModelScope.launch {
            _isBusy.value = true
            val urls = urlsText.lines().map { it.trim() }.filter { it.isNotBlank() }
            repository.upsertChapterWithPages(chapter, urls, imageUris)
            _isBusy.value = false
            _uiMessage.value = "✓ Ch. ${MangaRepository.formatChapterNumber(chapter.chapterNumber)}"
        }
    }

    fun deleteChapter(chapter: ChapterEntity) {
        viewModelScope.launch { repository.deleteChapter(chapter) }
    }

    fun saveCategory(cat: CategoryEntity) {
        viewModelScope.launch { repository.upsertCategory(cat) }
    }

    fun deleteCategory(id: String) {
        viewModelScope.launch { repository.deleteCategory(id) }
    }

    fun resolveReport(report: ReportEntity, status: String) {
        viewModelScope.launch { repository.updateReportStatus(report, status) }
    }

    fun addSource(source: SourceEntity) {
        viewModelScope.launch { repository.upsertSource(source) }
    }

    fun deleteSource(id: String) {
        viewModelScope.launch { repository.deleteSource(id) }
    }

    fun addInternetArchivePreset() {
        viewModelScope.launch {
            val preset = repository.addInternetArchivePreset()
            _uiMessage.value = "✓ ${preset.name}"
        }
    }

    fun addGutendexNovelsPreset() {
        viewModelScope.launch {
            val preset = repository.addGutendexNovelsPreset()
            _uiMessage.value = "✓ ${preset.name}"
        }
    }

    fun addMangaDexPreset() {
        viewModelScope.launch {
            val preset = repository.addMangaDexPreset()
            _uiMessage.value = "✓ ${preset.name}"
        }
    }

    fun addJikanPreset() {
        viewModelScope.launch {
            val preset = repository.addJikanPreset()
            _uiMessage.value = "✓ ${preset.name}"
        }
    }

    fun addAniListPreset() {
        viewModelScope.launch {
            val preset = repository.addAniListPreset()
            _uiMessage.value = "✓ ${preset.name}"
        }
    }

    fun loadMangaDexTags() {
        if (_mangaDexTags.value.isNotEmpty()) return
        viewModelScope.launch {
            repository.fetchMangaDexTags().onSuccess { tags ->
                _mangaDexTags.value = tags
            }
        }
    }

    fun bulkImportFromSource(
        adapterType: String,
        query: String,
        originalLanguages: List<String>,
        tagIds: List<String>,
        statuses: List<String>,
        sort: String,
        limit: Int,
        offset: Int,
        publishImmediately: Boolean,
        arabicOnly: Boolean = true
    ) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            val job = repository.bulkImportFromSource(
                adapterType = adapterType,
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
            _isBusy.value = false
            val sourceLabel = when (adapterType.lowercase()) {
                "jikan" -> "Jikan (MAL)"
                "anilist" -> "AniList"
                else -> "MangaDex"
            }
            _uiMessage.value = when (job.status) {
                "completed" -> if (publishImmediately) {
                    "✓ $sourceLabel: ${job.itemsQueued} عمل · ${job.duplicatesSkipped} مكرر"
                } else {
                    "✓ $sourceLabel: ${job.itemsQueued} بانتظار الموافقة · ${job.duplicatesSkipped} مكرر"
                }
                "partial" -> "$sourceLabel: ${job.itemsQueued} · ${job.errorMessage.orEmpty()}"
                else -> "✗ ${job.errorMessage ?: "$sourceLabel import failed"}"
            }
        }
    }

    fun bulkImportFromMangaDex(
        query: String,
        originalLanguages: List<String>,
        tagIds: List<String>,
        statuses: List<String>,
        sort: String,
        limit: Int,
        offset: Int,
        publishImmediately: Boolean,
        arabicOnly: Boolean = true
    ) = bulkImportFromSource(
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

    fun refreshChaptersFromSupabase(mangaId: String) {
        if (mangaId.isBlank()) return
        viewModelScope.launch(syncExceptionHandler) {
            repository.fetchChaptersPageFromSupabase(
                mangaId = mangaId,
                offset = 0,
                limit = MangaRepository.CHAPTERS_PAGE_SIZE,
                ascending = true
            ).onSuccess { (_, hasMore) ->
                _chaptersHasMoreMap.value = _chaptersHasMoreMap.value + (mangaId to hasMore)
            }
        }
    }

    fun loadMoreChaptersFromSupabase(mangaId: String, currentLoadedCount: Int) {
        if (mangaId.isBlank() || _isLoadingMoreChapters.value) return
        viewModelScope.launch(syncExceptionHandler) {
            _isLoadingMoreChapters.value = true
            try {
                repository.fetchChaptersPageFromSupabase(
                    mangaId = mangaId,
                    offset = currentLoadedCount,
                    limit = MangaRepository.CHAPTERS_PAGE_SIZE,
                    ascending = true
                ).onSuccess { (_, hasMore) ->
                    _chaptersHasMoreMap.value = _chaptersHasMoreMap.value + (mangaId to hasMore)
                }
            } finally {
                _isLoadingMoreChapters.value = false
            }
        }
    }

    fun backfillChaptersForManga(manga: MangaEntity) {
        if (!session.value.isDeveloperAuthorized) {
            _uiMessage.value = "إكمال الفصول الناقصة متاح للمشرفين فقط."
            return
        }
        if (_isSyncingChapters.value) return
        viewModelScope.launch(syncExceptionHandler) {
            _isSyncingChapters.value = true
            repository.syncChaptersForMangaDetailed(
                manga = manga,
                arabicOnly = false,
                allowEnglishFallback = true,
                backfillMissing = true
            ).onSuccess { report ->
                val rangeNote = if (report.firstChapterNumber != null && report.lastChapterNumber != null) {
                    val f = com.example.core.ChapterOrdering.formatNumber(report.firstChapterNumber)
                    val l = com.example.core.ChapterOrdering.formatNumber(report.lastChapterNumber)
                    " · النطاق: $f → $l"
                } else ""
                val langNote = if (report.fallbackAddedCount > 0 || report.arabicAddedCount > 0) {
                    " (${report.arabicAddedCount} عربي + ${report.fallbackAddedCount} إنجليزي)"
                } else ""
                val gapNote = if (report.missingRanges.isNotEmpty()) {
                    " · فجوات متبقية: ${report.missingRanges.take(4).joinToString("، ")}"
                } else ""
                val warnNote = if (!report.partialWarning.isNullOrBlank()) " · تنبيه: ${report.partialWarning}" else ""
                _uiMessage.value = if (report.addedCount > 0) {
                    "✓ اكتمل إكمال الفصول الناقصة: +${report.addedCount} فصل$langNote$rangeNote (${report.skippedDuplicates} مكرر)$gapNote$warnNote"
                } else if (report.missingRanges.isNotEmpty()) {
                    "تم الفحص الكامل$rangeNote · ما زالت توجد فجوات غير متاحة بالمصدر: ${report.missingRanges.take(4).joinToString("، ")}$warnNote"
                } else {
                    "✓ الفصول مكتملة من البداية للنهاية$rangeNote (${report.skippedDuplicates} محفوظ)$warnNote"
                }
            }.onFailure { err ->
                _uiMessage.value = "✗ ${err.message ?: "فشل إكمال الفصول الناقصة"}"
            }
            _isSyncingChapters.value = false
        }
    }

    fun syncChaptersForManga(
        manga: MangaEntity,
        arabicOnly: Boolean = true,
        allowEnglishFallback: Boolean = false,
        silentIfNone: Boolean = false
    ) {
        if (!session.value.isDeveloperAuthorized) {
            if (!silentIfNone) {
                _uiMessage.value = "مزامنة المصادر الخارجية متاحة للمشرفين فقط — يتم التحديث تلقائياً من قاعدة البيانات."
            }
            return
        }
        if (_isSyncingChapters.value) return
        viewModelScope.launch(syncExceptionHandler) {
            _isSyncingChapters.value = true
            repository.syncChaptersForMangaDetailed(
                manga = manga,
                arabicOnly = arabicOnly,
                allowEnglishFallback = allowEnglishFallback
            )
                .onSuccess { report ->
                    if (!silentIfNone || report.addedCount > 0) {
                        val fallbackNote = if (report.usedLanguageFallback) " (تم الجلب بالإنجليزية لعدم توفر عربية)" else ""
                        val externalNote = if (report.externalOnlySkipped > 0) " · ${report.externalOnlySkipped} رابط خارجي" else ""
                        _uiMessage.value = when {
                            report.addedCount > 0 -> "✓ تم إضافة ${report.addedCount} فصل جديد (${report.skippedDuplicates} مكرر تم تجاهله)$fallbackNote$externalNote"
                            report.usedLanguageFallback -> "لا توجد فصول عربية أو إنجليزية جديدة$externalNote"
                            arabicOnly -> "لا تتوفر فصول عربية لهذا العمل على MangaDex حالياً$externalNote."
                            report.externalOnlySkipped > 0 -> "لا توجد فصول مستضافة جديدة (${report.externalOnlySkipped} فصل برابط خارجي فقط)."
                            else -> "لا توجد فصول جديدة متاحة حالياً (${report.skippedDuplicates} محفوظ مسبقاً)."
                        }
                    }
                }
                .onFailure { err ->
                    if (!silentIfNone) {
                        _uiMessage.value = "✗ ${err.message ?: "فشلت مزامنة الفصول"}"
                    }
                }
            _isSyncingChapters.value = false
        }
    }

    fun syncNewChaptersForAllManga(
        arabicOnly: Boolean = true,
        allowEnglishFallback: Boolean = true,
        backfillMissing: Boolean = false
    ) {
        if (!session.value.isDeveloperAuthorized) {
            _uiMessage.value = "مزامنة الفصول متاحة للمشرفين فقط."
            return
        }
        if (_isBulkSyncingChapters.value || _isBusy.value) return
        viewModelScope.launch(syncExceptionHandler) {
            _isBulkSyncingChapters.value = true
            _bulkSyncProgress.value = if (backfillMissing) {
                "جارٍ إكمال الفصول الناقصة (1 → الأخير)..."
            } else {
                "جارٍ تجهيز قائمة الأعمال..."
            }
            val report = repository.syncNewChaptersForAllManga(
                arabicOnly = arabicOnly,
                allowEnglishFallback = allowEnglishFallback,
                backfillMissing = backfillMissing,
                onProgress = { current, total, title ->
                    _bulkSyncProgress.value = "($current/$total) $title"
                }
            )
            _bulkSyncProgress.value = null
            _isBulkSyncingChapters.value = false
            val prefix = if (backfillMissing) "✓ اكتمل إكمال الفصول الناقصة" else "✓ تم فحص"
            _uiMessage.value = if (report.errors.isEmpty()) {
                "$prefix ${report.mangaChecked} عمل · +${report.totalChaptersAdded} فصل جديد (${report.totalSkippedDuplicates} مكرر تم تجاهله)"
            } else {
                "✓ +${report.totalChaptersAdded} فصل جديد · ${report.errors.size} تنبيه: ${report.errors.first()}"
            }
        }
    }

    fun backfillAllApprovedManga() = syncNewChaptersForAllManga(
        arabicOnly = false,
        allowEnglishFallback = true,
        backfillMissing = true
    )

    fun loadChapterPagesIfNeeded(chapterId: String, forceRefresh: Boolean = false) {
        viewModelScope.launch {
            _isLoadingPages.value = true
            _pagesError.value = null
            repository.ensureChapterPagesLoaded(chapterId, forceRefresh)
                .onFailure { err ->
                    _pagesError.value = err.message ?: "Failed to load chapter pages"
                }
            _isLoadingPages.value = false
        }
    }

    suspend fun fetchChapterPagesForReader(
        chapterId: String,
        forceRefresh: Boolean = false
    ): Result<List<ChapterPageEntity>> = repository.loadChapterPages(chapterId, forceRefresh)

    fun prefetchChapterPages(chapterId: String) {
        if (chapterId.isBlank()) return
        viewModelScope.launch {
            repository.prefetchChapterPages(chapterId)
        }
    }

    fun downloadChapterPages(chapterId: String) {
        if (chapterId.isBlank() || chapterId in _chapterDownloadProgress.value) return
        viewModelScope.launch(syncExceptionHandler) {
            _chapterDownloadProgress.value = _chapterDownloadProgress.value + (chapterId to 0.05f)
            val result = repository.cacheChapterPagesWithProgress(
                chapterId = chapterId,
                originalQuality = readerSettings.value.originalImageQuality,
                onProgress = { pct ->
                    _chapterDownloadProgress.value = _chapterDownloadProgress.value + (chapterId to pct)
                }
            )
            _chapterDownloadProgress.value = _chapterDownloadProgress.value - chapterId
            result.onSuccess { count ->
                _uiMessage.value = "✓ تم حفظ $count صفحة للفصل للقراءة السريعة."
            }.onFailure { err ->
                _uiMessage.value = "✗ ${err.message ?: "تعذر تحميل الفصل"}"
            }
        }
    }

    fun downloadChaptersBatch(chapterIds: List<String>) {
        val pending = chapterIds.filter { it.isNotBlank() && it !in downloadedChapterIds.value && it !in _chapterDownloadProgress.value }
        if (pending.isEmpty() || _isBatchDownloading.value) {
            if (pending.isEmpty() && chapterIds.isNotEmpty()) {
                _uiMessage.value = "✓ الفصول المحددة محمّلة مسبقاً."
            }
            return
        }
        viewModelScope.launch(syncExceptionHandler) {
            _isBatchDownloading.value = true
            var ok = 0
            var fail = 0
            for (chId in pending) {
                _chapterDownloadProgress.value = _chapterDownloadProgress.value + (chId to 0.05f)
                val res = repository.cacheChapterPagesWithProgress(
                    chapterId = chId,
                    originalQuality = readerSettings.value.originalImageQuality,
                    onProgress = { pct ->
                        _chapterDownloadProgress.value = _chapterDownloadProgress.value + (chId to pct)
                    }
                )
                _chapterDownloadProgress.value = _chapterDownloadProgress.value - chId
                if (res.isSuccess) ok++ else fail++
            }
            _isBatchDownloading.value = false
            _uiMessage.value = if (fail == 0) {
                "✓ اكتمل تحميل $ok فصل بنجاح."
            } else {
                "تم تحميل $ok فصل · تعذر $fail فصل."
            }
        }
    }

    fun testSource(source: SourceEntity) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = repository.testSourceConnection(source)
            _isBusy.value = false
            _uiMessage.value = "${source.name}: ${res.message}"
        }
    }

    fun runImport(source: SourceEntity) {
        viewModelScope.launch {
            _isBusy.value = true
            val job = repository.runImportJob(source, limit = 8)
            _isBusy.value = false
            _uiMessage.value = when (job.status) {
                "completed" -> "✓ ${job.itemsQueued} pending · ${job.duplicatesSkipped} skipped"
                "partial" -> "${job.itemsQueued} pending · ${job.errorMessage.orEmpty()}"
                else -> "✗ ${job.errorMessage ?: "Import failed"}"
            }
        }
    }

    fun updatePending(item: PendingContentEntity) {
        viewModelScope.launch { repository.updatePending(item) }
    }

    fun approvePending(item: PendingContentEntity) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.approvePending(item)
                .onSuccess { _uiMessage.value = "✓ ${item.title}" }
                .onFailure { err ->
                    _uiMessage.value = "⚠ ${item.title} — تعذرت المزامنة مع Supabase: ${err.message.orEmpty()}"
                }
            _isBusy.value = false
        }
    }

    fun rejectPending(item: PendingContentEntity, reason: String) {
        viewModelScope.launch { repository.rejectPending(item, reason) }
    }

    fun deletePending(id: String) {
        viewModelScope.launch { repository.deletePending(id) }
    }

    class Factory(private val repository: MangaRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(repository) as T
        }
    }
}
