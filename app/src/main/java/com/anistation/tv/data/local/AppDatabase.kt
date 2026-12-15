package com.anistation.tv.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AnimeWatchStateEntity::class,
        EpisodeProgressEntity::class,
        LibraryAnimeEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun watchHistoryDao(): WatchHistoryDao
    abstract fun libraryDao(): LibraryDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE anime_watch_state ADD COLUMN knownEpisodesCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE anime_watch_state ADD COLUMN newEpisodesCount INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE anime_watch_state ADD COLUMN profileId TEXT NOT NULL DEFAULT 'default'")
                db.execSQL("ALTER TABLE episode_progress ADD COLUMN profileId TEXT NOT NULL DEFAULT 'default'")
                db.execSQL("ALTER TABLE library_anime ADD COLUMN profileId TEXT NOT NULL DEFAULT 'default'")
            }
        }

        fun build(context: Context): AppDatabase = Room.databaseBuilder(
            context.applicationContext,
            AppDatabase::class.java,
            "anistation_tv.db",
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .fallbackToDestructiveMigration()
            .build()
    }
}
