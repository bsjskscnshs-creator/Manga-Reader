package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey val id: String,
    val username: String = "",
    val displayName: String = "",
    val avatarUrl: String = "",
    val bio: String = "",
    val preferredLanguage: String = "ar",
    val readingDirection: String = "vertical",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "admin_roles")
data class AdminRoleEntity(
    @PrimaryKey val userId: String,
    val role: String = "moderator",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "categories", indices = [Index(value = ["slug"], unique = true)])
data class CategoryEntity(
    @PrimaryKey val id: String,
    val slug: String,
    val nameAr: String,
    val nameEn: String,
    val nameFr: String,
    val description: String = "",
    val sortOrder: Int = 0
)

@Entity(
    tableName = "sources",
    indices = [Index(value = ["name"])]
)
data class SourceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val baseUrl: String,
    val adapterType: String = "custom_json", // internet_archive | custom_json | opds_json
    val apiEndpoint: String,
    val authHeaderName: String = "",
    val scheduleHours: Int = 24,
    val termsConfirmed: Boolean = false,
    val enabled: Boolean = true,
    val lastCheckedAt: Long? = null,
    val lastStatus: String = "idle", // idle | ok | error | disabled
    val lastLatencyMs: Int? = null,
    val lastError: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "manga",
    indices = [
        Index(value = ["approvalStatus"]),
        Index(value = ["status"]),
        Index(value = ["originCountry"]),
        Index(value = ["contentType"]),
        Index(value = ["viewsCount"]),
        Index(value = ["ratingAvg"]),
        Index(value = ["sourceId", "externalId"], unique = true)
    ]
)
data class MangaEntity(
    @PrimaryKey val id: String,
    val title: String,
    val titleAlt: String = "",
    val description: String = "",
    val coverUrl: String = "",
    val bannerUrl: String = "",
    val author: String = "",
    val artist: String = "",
    val categoriesCsv: String = "",
    val status: String = "ongoing", // ongoing | completed | hiatus | cancelled
    val contentType: String = "manga", // manga | novel
    val originCountry: String = "", // JP | KR | CN | ""
    val originalLanguage: String = "", // ja | ko | zh | zh-hk | ""
    val approvalStatus: String = "approved", // pending | approved | rejected | failed
    val isFeatured: Boolean = false,
    val ratingAvg: Float = 0f,
    val ratingCount: Int = 0,
    val viewsCount: Long = 0L,
    val chaptersCount: Int = 0,
    val sourceId: String? = null,
    val externalId: String? = null,
    val licenseNote: String = "",
    val lastChapterAt: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "chapters",
    foreignKeys = [
        ForeignKey(
            entity = MangaEntity::class,
            parentColumns = ["id"],
            childColumns = ["mangaId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["mangaId", "chapterNumber"]),
        Index(value = ["sourceId", "externalId"])
    ]
)
data class ChapterEntity(
    @PrimaryKey val id: String,
    val mangaId: String,
    val chapterNumber: Double,
    val title: String = "",
    val language: String = "ar",
    val bodyText: String = "",
    val pagesCount: Int = 0,
    val viewsCount: Long = 0L,
    val approvalStatus: String = "approved",
    val sourceId: String? = null,
    val externalId: String? = null,
    val externalUrl: String = "",
    val pagesFetchedAt: Long = 0L,
    val publishedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "chapter_pages",
    foreignKeys = [
        ForeignKey(
            entity = ChapterEntity::class,
            parentColumns = ["id"],
            childColumns = ["chapterId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["chapterId", "pageNumber"], unique = true)]
)
data class ChapterPageEntity(
    @PrimaryKey val id: String,
    val chapterId: String,
    val pageNumber: Int,
    val imageUrl: String,
    val width: Int = 0,
    val height: Int = 0
)

@Entity(tableName = "favorites", primaryKeys = ["userId", "mangaId"])
data class FavoriteEntity(
    val userId: String,
    val mangaId: String,
    val isFavorite: Boolean = true,
    val isFollowing: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "reading_history", primaryKeys = ["userId", "mangaId"])
data class ReadingHistoryEntity(
    val userId: String,
    val mangaId: String,
    val chapterId: String,
    val chapterNumber: Double,
    val chapterTitle: String = "",
    val lastPage: Int = 1,
    val totalPages: Int = 1,
    val progressPercent: Float = 0f,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "ratings", primaryKeys = ["userId", "mangaId"])
data class RatingEntity(
    val userId: String,
    val mangaId: String,
    val score: Int,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "comments",
    indices = [
        Index(value = ["mangaId", "createdAt"]),
        Index(value = ["parentId"]),
        Index(value = ["chapterId"])
    ]
)
data class CommentEntity(
    @PrimaryKey val id: String,
    val mangaId: String,
    val chapterId: String? = null,
    val parentId: String? = null,
    val userId: String,
    val authorName: String,
    val body: String,
    val isHidden: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "comment_reactions",
    primaryKeys = ["commentId", "userId"],
    indices = [Index(value = ["commentId"])]
)
data class CommentReactionEntity(
    val commentId: String,
    val userId: String,
    val reaction: String, // "heart" | "angry"
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "notifications", indices = [Index(value = ["userId", "isRead", "createdAt"])])
data class NotificationEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val mangaId: String? = null,
    val chapterId: String? = null,
    val title: String,
    val body: String,
    val isRead: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "import_jobs", indices = [Index(value = ["startedAt"])])
data class ImportJobEntity(
    @PrimaryKey val id: String,
    val sourceId: String? = null,
    val sourceName: String = "",
    val status: String = "running", // running | completed | failed | partial
    val itemsFetched: Int = 0,
    val itemsQueued: Int = 0,
    val duplicatesSkipped: Int = 0,
    val errorMessage: String? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null
)

@Entity(
    tableName = "pending_content",
    indices = [
        Index(value = ["status"]),
        Index(value = ["sourceId", "externalId"], unique = true)
    ]
)
data class PendingContentEntity(
    @PrimaryKey val id: String,
    val sourceId: String? = null,
    val sourceName: String = "",
    val jobId: String? = null,
    val externalId: String,
    val contentType: String = "manga",
    val title: String,
    val titleAlt: String = "",
    val description: String = "",
    val coverUrl: String = "",
    val author: String = "",
    val artist: String = "",
    val categoriesText: String = "",
    val originCountry: String = "", // JP | KR | CN | ""
    val originalLanguage: String = "", // ja | ko | zh | zh-hk | ""
    val workStatus: String = "ongoing", // ongoing | completed | hiatus | cancelled
    val licenseNote: String = "",
    val pageUrlsCsv: String = "", // newline-separated HTTPS URLs
    val bodyText: String = "", // optional text content for novels
    val status: String = "pending", // pending | approved | rejected | failed
    val rejectionReason: String? = null,
    val publishedMangaId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val reviewedAt: Long? = null
)

@Entity(tableName = "reports", indices = [Index(value = ["status", "createdAt"])])
data class ReportEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val mangaId: String? = null,
    val mangaTitle: String = "",
    val chapterId: String? = null,
    val chapterNumber: Double? = null,
    val reportType: String, // broken_chapter | missing_images | wrong_info | other
    val description: String = "",
    val status: String = "open", // open | resolved | dismissed
    val createdAt: Long = System.currentTimeMillis(),
    val resolvedAt: Long? = null
)
