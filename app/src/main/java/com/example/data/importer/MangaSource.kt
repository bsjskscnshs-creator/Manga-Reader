package com.example.data.importer

data class RemoteMangaItem(
    val id: String,
    val title: String,
    val sourceId: String,
    val coverUrl: String? = null,
    val description: String? = null,
    val languages: List<String> = emptyList()
)

data class RemoteChapterItem(
    val id: String,
    val mangaId: String,
    val sourceId: String,
    val number: String,
    val title: String? = null,
    val language: String,
    val url: String? = null
)

interface MangaSource {
    val id: String
    val name: String
    val supportedLanguages: Set<String>
    val enabledByDefault: Boolean

    suspend fun searchManga(query: String, limit: Int = 20): List<RemoteMangaItem>
    suspend fun fetchMangaDetails(remoteId: String): RemoteMangaItem?
    suspend fun fetchChapters(remoteId: String, languages: List<String>): List<RemoteChapterItem>
    suspend fun fetchPageUrls(chapterId: String): List<String>
}
