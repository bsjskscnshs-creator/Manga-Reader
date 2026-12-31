package com.example.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.AppLanguage
import com.example.core.GoogleAuthConfig
import com.example.core.GoogleSignInHelper
import com.example.core.ReaderMode
import com.example.core.ReaderSettings
import com.example.core.StoredSession
import com.example.core.SupabaseConfig
import com.example.data.local.CategoryEntity
import com.example.data.local.ChapterEntity
import com.example.data.local.ChapterPageEntity
import com.example.data.local.CommentEntity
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
import com.example.data.repository.MangaRepository
import com.example.data.repository.SyncState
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
    val sort: LibrarySort = LibrarySort.LATEST,
    val pageLimit: Int = 20
)

class MainViewModel(val repository: MangaRepository) : ViewModel() {

    val language: StateFlow<AppLanguage> = repository.preferences.language
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppLanguage.AR)

    val readerSettings: StateFlow<ReaderSettings> = repository.preferences.readerSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ReaderSettings())

    val session: StateFlow<StoredSession> = repository.preferences.session
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StoredSession())

    val syncState: StateFlow<SyncState> = repository.syncState

    val approvedManga: StateFlow<List<MangaEntity>> = repository.approvedManga
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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

    private val _isSessionLoaded = MutableStateFlow(false)
    val isSessionLoaded: StateFlow<Boolean> = _isSessionLoaded.asStateFlow()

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

    init {
        viewModelScope.launch {
            // Wait for DataStore to emit the persisted session before rendering guest vs signed-in UI
            repository.preferences.session.first()
            _isSessionLoaded.value = true
            repository.ensureDefaultCategories()
            repository.checkSupabaseAndSync()
            // Periodic background sync check every 15 minutes while app is alive
            while (isActive) {
                delay(15 * 60_000L)
                repository.checkSupabaseAndSync()
                repository.syncEnabledSources(respectSchedule = true)
            }
        }
    }

    fun consumeMessage() {
        _uiMessage.value = null
    }

    fun clearAuthError() {
        _authError.value = null
    }

    fun showMessage(msg: String) {
        _uiMessage.value = msg
    }

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    fun checkConnection() {
        viewModelScope.launch {
            _isBusy.value = true
            val ping = repository.checkSupabaseAndSync()
            _isBusy.value = false
            _uiMessage.value = ping.message
        }
    }

    fun pullToRefreshSync(doneMessage: String) {
        viewModelScope.launch {
            _isRefreshing.value = true
            repository.checkSupabaseAndSync()
            val queued = repository.syncEnabledSources(respectSchedule = false)
            _isRefreshing.value = false
            _uiMessage.value = if (queued > 0) "✓ $queued" else doneMessage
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

    fun updateSearchQuery(query: String) {
        _libraryFilter.value = _libraryFilter.value.copy(query = query, pageLimit = 20)
    }

    fun selectCategoryFilter(slug: String?) {
        _libraryFilter.value = _libraryFilter.value.copy(categorySlug = slug, pageLimit = 20)
    }

    fun selectStatusFilter(status: String?) {
        _libraryFilter.value = _libraryFilter.value.copy(status = status, pageLimit = 20)
    }

    fun selectContentTypeFilter(type: String?) {
        _libraryFilter.value = _libraryFilter.value.copy(contentType = type, pageLimit = 20)
    }

    fun selectSort(sort: LibrarySort) {
        _libraryFilter.value = _libraryFilter.value.copy(sort = sort)
    }

    fun loadMoreLibrary() {
        _libraryFilter.value = _libraryFilter.value.copy(pageLimit = _libraryFilter.value.pageLimit + 20)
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

    fun postComment(mangaId: String, body: String) {
        viewModelScope.launch {
            val author = session.value.displayName.ifBlank { session.value.email.substringBefore("@").ifBlank { "Reader" } }
            repository.addComment(currentUserId(), author, mangaId, body)
        }
    }

    fun deleteComment(commentId: String) {
        viewModelScope.launch { repository.deleteComment(commentId) }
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

    // AUTH — sends requests directly to Supabase, prevents double-taps, and surfaces Arabic error messages
    fun signIn(email: String, password: String) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            repository.signIn(email, password)
                .onSuccess {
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

    fun signInWithGoogle(activity: Activity) {
        if (_isBusy.value) return
        _authError.value = null
        if (GoogleAuthConfig.isConfigured) {
            viewModelScope.launch {
                _isBusy.value = true
                GoogleSignInHelper.requestGoogleIdToken(activity)
                    .onSuccess { outcome ->
                        repository.signInWithGoogle(outcome.idToken, outcome.rawNonce)
                            .onSuccess {
                                val roleNote = if (it.isDeveloperAuthorized) " · وضع المطور" else ""
                                _uiMessage.value = "✓ تم تسجيل الدخول عبر Google: ${it.email}$roleNote"
                            }
                            .onFailure {
                                val msg = it.message ?: "تعذر إتمام الدخول عبر Google في Supabase."
                                _authError.value = msg
                                _uiMessage.value = msg
                            }
                    }
                    .onFailure {
                        val msg = it.message ?: "تعذر اختيار حساب Google."
                        _authError.value = msg
                        _uiMessage.value = msg
                    }
                _isBusy.value = false
            }
        } else {
            val now = System.currentTimeMillis()
            if (now - lastOAuthLaunchMs < 1500L) return
            lastOAuthLaunchMs = now
            // Optional GOOGLE_WEB_CLIENT_ID not set — launch Supabase Google OAuth browser flow with deep-link callback
            try {
                val oauthIntent = Intent(Intent.ACTION_VIEW, Uri.parse(SupabaseConfig.buildGoogleOAuthUrl()))
                activity.startActivity(oauthIntent)
            } catch (t: Throwable) {
                val msg = t.message ?: "تعذر فتح متصفح تسجيل الدخول عبر Google."
                _authError.value = msg
                _uiMessage.value = msg
            }
        }
    }

    fun handleOAuthCallbackUri(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            repository.handleOAuthCallback(uri)
                .onSuccess {
                    val roleNote = if (it.isDeveloperAuthorized) " · وضع المطور" else ""
                    _uiMessage.value = "✓ تم تسجيل الدخول عبر Google: ${it.email}$roleNote"
                }
                .onFailure {
                    val msg = it.message ?: "فشل إتمام الدخول عبر Google."
                    _authError.value = msg
                    _uiMessage.value = msg
                }
            _isBusy.value = false
        }
    }

    fun signUp(email: String, password: String, displayName: String, confirmEmailHint: String) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            repository.signUp(email, password, displayName)
                .onSuccess { immediate ->
                    _uiMessage.value = if (immediate) "✓ تم إنشاء الحساب والدخول: $email" else confirmEmailHint
                }
                .onFailure {
                    val msg = it.message ?: "تعذر إنشاء الحساب."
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
            repository.signOut()
            _isBusy.value = false
            _uiMessage.value = "تم تسجيل الخروج بنجاح."
        }
    }

    fun updateProfileWithAvatar(displayName: String, bio: String, avatarUri: Uri?, existingUrl: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val finalUrl = if (avatarUri != null) {
                repository.uploadAvatar(avatarUri).getOrDefault(existingUrl)
            } else {
                existingUrl
            }
            repository.updateProfile(displayName, bio, finalUrl)
            _isBusy.value = false
            _uiMessage.value = "✓"
        }
    }

    // ADMIN
    fun saveManga(item: MangaEntity, coverUri: Uri?) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.upsertManga(item, coverUri)
            _isBusy.value = false
            _uiMessage.value = "✓ ${item.title}"
        }
    }

    fun deleteManga(id: String) {
        viewModelScope.launch { repository.deleteManga(id) }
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
            _isBusy.value = false
            _uiMessage.value = "✓ ${item.title}"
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
