package com.example.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "my_manga_prefs")

enum class ReaderMode(val key: String) {
    VERTICAL("vertical"),
    RTL_PAGED("rtl"),
    LTR_PAGED("ltr");

    companion object {
        fun fromKey(key: String?): ReaderMode = entries.firstOrNull { it.key == key } ?: VERTICAL
    }
}

data class ReaderSettings(
    val mode: ReaderMode = ReaderMode.VERTICAL,
    val brightness: Float = -1f, // -1f = follow system brightness
    val fullscreenDefault: Boolean = true,
    val autoCachePages: Boolean = true,
    val autoScrollSpeed: Float = 2.2f, // 0.8f..5.0f
    val originalImageQuality: Boolean = false // false = data saver / balanced, true = original crisp
)

data class StoredSession(
    val accessToken: String = "",
    val refreshToken: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val bio: String = "",
    val avatarUrl: String = "",
    val isAdminVerified: Boolean = false
) {
    val isSignedIn: Boolean get() = accessToken.isNotBlank() && userId.isNotBlank()
    val isDeveloperEmail: Boolean
        get() = isSignedIn && email.trim().equals(AppConstants.DEVELOPER_EMAIL, ignoreCase = true)
    val isDeveloperAuthorized: Boolean
        get() = isDeveloperEmail && isAdminVerified
}

class PreferencesManager(private val context: Context) {
    private object Keys {
        val LANGUAGE = stringPreferencesKey("app_language")
        val READER_MODE = stringPreferencesKey("reader_mode")
        val READER_BRIGHTNESS = floatPreferencesKey("reader_brightness")
        val FULLSCREEN_DEFAULT = booleanPreferencesKey("fullscreen_default")
        val AUTO_CACHE = booleanPreferencesKey("auto_cache_pages")
        val AUTO_SCROLL_SPEED = floatPreferencesKey("reader_auto_scroll_speed")
        val ORIGINAL_QUALITY = booleanPreferencesKey("reader_original_quality")
        val ACCESS_TOKEN = stringPreferencesKey("sb_access_token")
        val REFRESH_TOKEN = stringPreferencesKey("sb_refresh_token")
        val USER_ID = stringPreferencesKey("sb_user_id")
        val USER_EMAIL = stringPreferencesKey("sb_user_email")
        val DISPLAY_NAME = stringPreferencesKey("sb_display_name")
        val USER_BIO = stringPreferencesKey("sb_user_bio")
        val AVATAR_URL = stringPreferencesKey("sb_avatar_url")
        val IS_ADMIN = booleanPreferencesKey("sb_is_admin")
        val PKCE_VERIFIER = stringPreferencesKey("sb_pkce_verifier")
        val ARABIC_ONLY_FILTER = booleanPreferencesKey("arabic_only_filter")
        val CHAPTER_SORT_ASC = booleanPreferencesKey("chapter_sort_ascending")
        val DOWNLOADED_CHAPTERS = stringSetPreferencesKey("downloaded_chapter_ids")

        fun readChaptersKey(userId: String) =
            stringSetPreferencesKey("read_chapters_${userId.ifBlank { "local" }}")
    }

    val language: Flow<AppLanguage> = context.dataStore.data.map { prefs ->
        AppLanguage.fromCode(prefs[Keys.LANGUAGE])
    }

    val arabicOnlyFilter: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.ARABIC_ONLY_FILTER] ?: true
    }

    val chapterSortAscending: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.CHAPTER_SORT_ASC] ?: false
    }

    val downloadedChapterIds: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        prefs[Keys.DOWNLOADED_CHAPTERS].orEmpty()
    }

    fun observeReadChapterIds(userId: String): Flow<Set<String>> = context.dataStore.data.map { prefs ->
        prefs[Keys.readChaptersKey(userId)].orEmpty()
    }

    val readerSettings: Flow<ReaderSettings> = context.dataStore.data.map { prefs ->
        ReaderSettings(
            mode = ReaderMode.fromKey(prefs[Keys.READER_MODE]),
            brightness = prefs[Keys.READER_BRIGHTNESS] ?: -1f,
            fullscreenDefault = prefs[Keys.FULLSCREEN_DEFAULT] ?: true,
            autoCachePages = prefs[Keys.AUTO_CACHE] ?: true,
            autoScrollSpeed = (prefs[Keys.AUTO_SCROLL_SPEED] ?: 2.2f).coerceIn(0.8f, 5.0f),
            originalImageQuality = prefs[Keys.ORIGINAL_QUALITY] ?: false
        )
    }

    val session: Flow<StoredSession> = context.dataStore.data.map { prefs ->
        StoredSession(
            accessToken = prefs[Keys.ACCESS_TOKEN].orEmpty(),
            refreshToken = prefs[Keys.REFRESH_TOKEN].orEmpty(),
            userId = prefs[Keys.USER_ID].orEmpty(),
            email = prefs[Keys.USER_EMAIL].orEmpty(),
            displayName = prefs[Keys.DISPLAY_NAME].orEmpty(),
            bio = prefs[Keys.USER_BIO].orEmpty(),
            avatarUrl = prefs[Keys.AVATAR_URL].orEmpty(),
            isAdminVerified = prefs[Keys.IS_ADMIN] ?: false
        )
    }

    suspend fun getSessionSnapshot(): StoredSession = session.first()

    suspend fun setLanguage(lang: AppLanguage) {
        context.dataStore.edit { it[Keys.LANGUAGE] = lang.code }
    }

    suspend fun setArabicOnlyFilter(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ARABIC_ONLY_FILTER] = enabled }
    }

    suspend fun setChapterSortAscending(ascending: Boolean) {
        context.dataStore.edit { it[Keys.CHAPTER_SORT_ASC] = ascending }
    }

    suspend fun markChapterRead(userId: String, chapterId: String) {
        if (chapterId.isBlank()) return
        val key = Keys.readChaptersKey(userId)
        context.dataStore.edit { prefs ->
            val current = prefs[key].orEmpty()
            if (chapterId !in current) {
                prefs[key] = (current + chapterId).toList().takeLast(2000).toSet()
            }
        }
    }

    suspend fun toggleChapterRead(userId: String, chapterId: String): Boolean {
        if (chapterId.isBlank()) return false
        val key = Keys.readChaptersKey(userId)
        var nowRead = false
        context.dataStore.edit { prefs ->
            val current = prefs[key].orEmpty()
            if (chapterId in current) {
                prefs[key] = current - chapterId
                nowRead = false
            } else {
                prefs[key] = (current + chapterId).toList().takeLast(2000).toSet()
                nowRead = true
            }
        }
        return nowRead
    }

    suspend fun markChapterDownloaded(chapterId: String) {
        if (chapterId.isBlank()) return
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.DOWNLOADED_CHAPTERS].orEmpty()
            prefs[Keys.DOWNLOADED_CHAPTERS] = (current + chapterId).toList().takeLast(1000).toSet()
        }
    }

    suspend fun setReaderMode(mode: ReaderMode) {
        context.dataStore.edit { it[Keys.READER_MODE] = mode.key }
    }

    suspend fun setBrightness(brightness: Float) {
        context.dataStore.edit { it[Keys.READER_BRIGHTNESS] = brightness }
    }

    suspend fun setFullscreenDefault(enabled: Boolean) {
        context.dataStore.edit { it[Keys.FULLSCREEN_DEFAULT] = enabled }
    }

    suspend fun setAutoCache(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_CACHE] = enabled }
    }

    suspend fun setAutoScrollSpeed(speed: Float) {
        context.dataStore.edit { it[Keys.AUTO_SCROLL_SPEED] = speed.coerceIn(0.8f, 5.0f) }
    }

    suspend fun setOriginalImageQuality(original: Boolean) {
        context.dataStore.edit { it[Keys.ORIGINAL_QUALITY] = original }
    }

    suspend fun saveSession(session: StoredSession) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN] = session.accessToken
            prefs[Keys.REFRESH_TOKEN] = session.refreshToken
            prefs[Keys.USER_ID] = session.userId
            prefs[Keys.USER_EMAIL] = session.email
            prefs[Keys.DISPLAY_NAME] = session.displayName
            prefs[Keys.USER_BIO] = session.bio
            prefs[Keys.AVATAR_URL] = session.avatarUrl
            prefs[Keys.IS_ADMIN] = session.isAdminVerified
        }
    }

    suspend fun updateAdminVerified(isAdmin: Boolean) {
        context.dataStore.edit { it[Keys.IS_ADMIN] = isAdmin }
    }

    suspend fun clearSession() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.ACCESS_TOKEN)
            prefs.remove(Keys.REFRESH_TOKEN)
            prefs.remove(Keys.USER_ID)
            prefs.remove(Keys.USER_EMAIL)
            prefs.remove(Keys.DISPLAY_NAME)
            prefs.remove(Keys.USER_BIO)
            prefs.remove(Keys.AVATAR_URL)
            prefs.remove(Keys.IS_ADMIN)
            prefs.remove(Keys.PKCE_VERIFIER)
        }
    }

    suspend fun savePendingPkceVerifier(verifier: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.PKCE_VERIFIER] = verifier
        }
    }

    suspend fun consumePendingPkceVerifier(): String {
        val verifier = context.dataStore.data.first()[Keys.PKCE_VERIFIER].orEmpty()
        if (verifier.isNotEmpty()) {
            context.dataStore.edit { prefs ->
                prefs.remove(Keys.PKCE_VERIFIER)
            }
        }
        return verifier
    }
}
