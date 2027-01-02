package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class MangaChapterCount(
    val mangaId: String,
    val count: Int
)

@Dao
interface MangaDao {
    @Query("SELECT * FROM manga WHERE approvalStatus = 'approved' ORDER BY updatedAt DESC")
    fun observeApprovedManga(): Flow<List<MangaEntity>>

    @Query("SELECT * FROM manga ORDER BY updatedAt DESC")
    fun observeAllManga(): Flow<List<MangaEntity>>

    @Query("SELECT * FROM manga WHERE id = :id LIMIT 1")
    fun observeMangaById(id: String): Flow<MangaEntity?>

    @Query("SELECT * FROM manga WHERE id = :id LIMIT 1")
    suspend fun getMangaById(id: String): MangaEntity?

    @Query("SELECT id FROM manga")
    suspend fun getAllIds(): List<String>

    @Query("SELECT * FROM manga WHERE sourceId = :sourceId AND externalId = :externalId LIMIT 1")
    suspend fun findBySourceExternal(sourceId: String, externalId: String): MangaEntity?

    @Query("SELECT COUNT(*) FROM manga WHERE approvalStatus = 'approved'")
    fun observeApprovedCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MangaEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: MangaEntity)

    @Query("UPDATE manga SET viewsCount = viewsCount + 1 WHERE id = :id")
    suspend fun incrementViews(id: String)

    @Query("UPDATE manga SET chaptersCount = :count, lastChapterAt = :lastAt, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateChapterStats(id: String, count: Int, lastAt: Long, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE manga SET ratingAvg = :avg, ratingCount = :count WHERE id = :id")
    suspend fun updateRating(id: String, avg: Float, count: Int)

    @Query("DELETE FROM manga WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM manga WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)
}

@Dao
interface ChapterDao {
    @Query("SELECT * FROM chapters WHERE mangaId = :mangaId AND approvalStatus = 'approved' ORDER BY chapterNumber DESC")
    fun observeApprovedForManga(mangaId: String): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapters WHERE mangaId = :mangaId ORDER BY chapterNumber DESC")
    fun observeAllForManga(mangaId: String): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapters WHERE approvalStatus = 'approved' ORDER BY publishedAt DESC LIMIT 20")
    fun observeLatestChapters(): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapters WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ChapterEntity?

    @Query("SELECT * FROM chapters WHERE mangaId = :mangaId ORDER BY chapterNumber ASC")
    suspend fun getAllForManga(mangaId: String): List<ChapterEntity>

    @Query("SELECT * FROM chapters WHERE sourceId = :sourceId AND externalId = :externalId LIMIT 1")
    suspend fun findBySourceExternal(sourceId: String, externalId: String): ChapterEntity?

    @Query("SELECT COUNT(DISTINCT chapterNumber) FROM chapters WHERE mangaId = :mangaId")
    suspend fun countForManga(mangaId: String): Int

    @Query("SELECT mangaId, COUNT(DISTINCT chapterNumber) AS count FROM chapters WHERE approvalStatus = 'approved' GROUP BY mangaId")
    fun observeApprovedChapterCountsByManga(): Flow<List<MangaChapterCount>>

    @Query("SELECT MAX(publishedAt) FROM chapters WHERE mangaId = :mangaId")
    suspend fun latestPublishedAtForManga(mangaId: String): Long?

    @Query("SELECT COUNT(*) FROM chapters")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT DISTINCT mangaId FROM chapters WHERE language = :language AND approvalStatus = 'approved'")
    fun observeMangaIdsWithLanguage(language: String): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ChapterEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ChapterEntity)

    @Query("UPDATE chapters SET pagesCount = :pagesCount, pagesFetchedAt = :fetchedAt WHERE id = :chapterId")
    suspend fun updatePagesMeta(chapterId: String, pagesCount: Int, fetchedAt: Long)

    @Query("DELETE FROM chapters WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT id FROM chapters WHERE mangaId = :mangaId")
    suspend fun getIdsForManga(mangaId: String): List<String>

    @Query("DELETE FROM chapters WHERE mangaId = :mangaId")
    suspend fun deleteAllForManga(mangaId: String)

    @Query("DELETE FROM chapter_pages WHERE chapterId IN (SELECT id FROM chapters WHERE mangaId = :mangaId)")
    suspend fun deletePagesForManga(mangaId: String)

    @Query("SELECT * FROM chapter_pages WHERE chapterId = :chapterId ORDER BY pageNumber ASC")
    fun observePages(chapterId: String): Flow<List<ChapterPageEntity>>

    @Query("SELECT * FROM chapter_pages WHERE chapterId = :chapterId ORDER BY pageNumber ASC")
    suspend fun getPages(chapterId: String): List<ChapterPageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPages(pages: List<ChapterPageEntity>)

    @Query("DELETE FROM chapter_pages WHERE chapterId = :chapterId")
    suspend fun deletePagesForChapter(chapterId: String)
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, nameAr ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<CategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: CategoryEntity)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface UserActivityDao {
    @Query("SELECT * FROM favorites WHERE userId = :userId ORDER BY createdAt DESC")
    fun observeFavorites(userId: String): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites WHERE userId = :userId AND mangaId = :mangaId LIMIT 1")
    fun observeFavorite(userId: String, mangaId: String): Flow<FavoriteEntity?>

    @Query("SELECT * FROM favorites WHERE userId = :userId AND mangaId = :mangaId LIMIT 1")
    suspend fun getFavorite(userId: String, mangaId: String): FavoriteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavorite(item: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE userId = :userId AND mangaId = :mangaId")
    suspend fun deleteFavorite(userId: String, mangaId: String)

    @Query("SELECT * FROM reading_history WHERE userId = :userId ORDER BY updatedAt DESC")
    fun observeHistory(userId: String): Flow<List<ReadingHistoryEntity>>

    @Query("SELECT * FROM reading_history WHERE userId = :userId AND mangaId = :mangaId LIMIT 1")
    fun observeHistoryForManga(userId: String, mangaId: String): Flow<ReadingHistoryEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(item: ReadingHistoryEntity)

    @Query("DELETE FROM reading_history WHERE userId = :userId")
    suspend fun clearHistory(userId: String)

    @Query("SELECT * FROM ratings WHERE mangaId = :mangaId")
    suspend fun getRatingsForManga(mangaId: String): List<RatingEntity>

    @Query("SELECT * FROM ratings WHERE userId = :userId AND mangaId = :mangaId LIMIT 1")
    fun observeUserRating(userId: String, mangaId: String): Flow<RatingEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRating(item: RatingEntity)

    @Query("SELECT * FROM comments WHERE mangaId = :mangaId AND isHidden = 0 ORDER BY createdAt DESC")
    fun observeComments(mangaId: String): Flow<List<CommentEntity>>

    @Query("SELECT * FROM comments ORDER BY createdAt DESC LIMIT 100")
    fun observeAllComments(): Flow<List<CommentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertComment(item: CommentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertComments(items: List<CommentEntity>)

    @Query("UPDATE comments SET isHidden = :hidden WHERE id = :id")
    suspend fun setCommentHidden(id: String, hidden: Boolean)

    @Query("DELETE FROM comments WHERE id = :id")
    suspend fun deleteCommentById(id: String)

    @Query("DELETE FROM comments WHERE parentId = :parentId")
    suspend fun deleteRepliesForComment(parentId: String)

    @Query("SELECT * FROM comment_reactions WHERE commentId IN (SELECT id FROM comments WHERE mangaId = :mangaId)")
    fun observeCommentReactionsForManga(mangaId: String): Flow<List<CommentReactionEntity>>

    @Query("SELECT * FROM comment_reactions WHERE commentId = :commentId AND userId = :userId LIMIT 1")
    suspend fun getCommentReaction(commentId: String, userId: String): CommentReactionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCommentReaction(item: CommentReactionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCommentReactions(items: List<CommentReactionEntity>)

    @Query("DELETE FROM comment_reactions WHERE commentId = :commentId AND userId = :userId")
    suspend fun deleteCommentReaction(commentId: String, userId: String)

    @Query("DELETE FROM comment_reactions WHERE commentId = :commentId")
    suspend fun deleteReactionsForComment(commentId: String)

    @Query("SELECT * FROM notifications WHERE userId = :userId ORDER BY createdAt DESC")
    fun observeNotifications(userId: String): Flow<List<NotificationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotification(item: NotificationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotifications(items: List<NotificationEntity>)

    @Query("UPDATE notifications SET isRead = 1 WHERE id = :id")
    suspend fun markNotificationRead(id: String)

    @Query("UPDATE notifications SET isRead = 1 WHERE userId = :userId")
    suspend fun markAllNotificationsRead(userId: String)
}

@Dao
interface AdminPipelineDao {
    @Query("SELECT * FROM sources ORDER BY updatedAt DESC")
    fun observeSources(): Flow<List<SourceEntity>>

    @Query("SELECT * FROM sources WHERE id = :id LIMIT 1")
    suspend fun getSourceById(id: String): SourceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSource(item: SourceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSources(items: List<SourceEntity>)

    @Query("DELETE FROM sources WHERE id = :id")
    suspend fun deleteSourceById(id: String)

    @Query("SELECT * FROM import_jobs ORDER BY startedAt DESC LIMIT 100")
    fun observeImportJobs(): Flow<List<ImportJobEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertImportJob(item: ImportJobEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertImportJobs(items: List<ImportJobEntity>)

    @Query("SELECT * FROM pending_content ORDER BY createdAt DESC")
    fun observeAllPending(): Flow<List<PendingContentEntity>>

    @Query("SELECT * FROM pending_content WHERE id = :id LIMIT 1")
    suspend fun getPendingById(id: String): PendingContentEntity?

    @Query("SELECT COUNT(*) FROM pending_content WHERE sourceId = :sourceId AND externalId = :externalId")
    suspend fun countPendingDuplicate(sourceId: String, externalId: String): Int

    @Query("SELECT COUNT(*) FROM pending_content WHERE status = 'pending'")
    fun observePendingCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPending(item: PendingContentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingAll(items: List<PendingContentEntity>)

    @Query("DELETE FROM pending_content WHERE id = :id")
    suspend fun deletePendingById(id: String)

    @Query("SELECT * FROM reports ORDER BY createdAt DESC")
    fun observeReports(): Flow<List<ReportEntity>>

    @Query("SELECT COUNT(*) FROM reports WHERE status = 'open'")
    fun observeOpenReportsCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReport(item: ReportEntity)

    @Update
    suspend fun updateReport(item: ReportEntity)

    @Query("DELETE FROM reports WHERE id = :id")
    suspend fun deleteReportById(id: String)

    @Query("SELECT * FROM profiles ORDER BY updatedAt DESC")
    fun observeProfiles(): Flow<List<ProfileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(item: ProfileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfiles(items: List<ProfileEntity>)

    @Query("SELECT COUNT(*) FROM profiles")
    fun observeProfilesCount(): Flow<Int>
}
