package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProfileEntity::class,
        AdminRoleEntity::class,
        CategoryEntity::class,
        SourceEntity::class,
        MangaEntity::class,
        ChapterEntity::class,
        ChapterPageEntity::class,
        FavoriteEntity::class,
        ReadingHistoryEntity::class,
        RatingEntity::class,
        CommentEntity::class,
        CommentReactionEntity::class,
        NotificationEntity::class,
        ImportJobEntity::class,
        PendingContentEntity::class,
        ReportEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class MyMangaDatabase : RoomDatabase() {
    abstract fun mangaDao(): MangaDao
    abstract fun chapterDao(): ChapterDao
    abstract fun categoryDao(): CategoryDao
    abstract fun userActivityDao(): UserActivityDao
    abstract fun adminPipelineDao(): AdminPipelineDao

    companion object {
        @Volatile
        private var INSTANCE: MyMangaDatabase? = null

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE comments ADD COLUMN parentId TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_comments_parentId ON comments(parentId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_comments_chapterId ON comments(chapterId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS comment_reactions (
                        commentId TEXT NOT NULL,
                        userId TEXT NOT NULL,
                        reaction TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY(commentId, userId)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_comment_reactions_commentId ON comment_reactions(commentId)")
            }
        }

        fun getInstance(context: Context): MyMangaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MyMangaDatabase::class.java,
                    "my_manga.db"
                )
                    .addMigrations(MIGRATION_3_4)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
