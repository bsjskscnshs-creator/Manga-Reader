package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
        NotificationEntity::class,
        ImportJobEntity::class,
        PendingContentEntity::class,
        ReportEntity::class
    ],
    version = 3,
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

        fun getInstance(context: Context): MyMangaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MyMangaDatabase::class.java,
                    "my_manga.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
