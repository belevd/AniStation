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
        AnimeDubbingPreferenceEntity::class,
        JikanAnimeCacheEntity::class,
    ],
    version = 6,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun watchHistoryDao(): WatchHistoryDao
    abstract fun libraryDao(): LibraryDao
    abstract fun jikanCacheDao(): JikanCacheDao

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

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `anime_dubbing_preference` (
                        `compositeKey` TEXT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `animeId` TEXT NOT NULL,
                        `groupId` TEXT NOT NULL,
                        `translationName` TEXT NOT NULL,
                        `playerName` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        `profileId` TEXT NOT NULL DEFAULT 'default',
                        PRIMARY KEY(`compositeKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_anime_dubbing_preference_profileId` ON `anime_dubbing_preference` (`profileId`)",
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE anime_watch_state ADD COLUMN isSeriesCompleted INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE anime_watch_state ADD COLUMN isDismissedFromContinueWatching INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    """
                    UPDATE anime_watch_state
                    SET isSeriesCompleted = 1
                    WHERE isCompleted = 1
                      AND knownEpisodesCount > 0
                      AND lastEpisodeSort >= knownEpisodesCount
                      AND newEpisodesCount = 0
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `jikan_anime_cache` (
                        `malId` INTEGER NOT NULL,
                        `trailerYoutubeId` TEXT,
                        `trailerUrl` TEXT,
                        `episodesJson` TEXT NOT NULL,
                        `hasAnimeInfo` INTEGER NOT NULL,
                        `hasEpisodesData` INTEGER NOT NULL,
                        `fetchedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`malId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        fun build(context: Context): AppDatabase = Room.databaseBuilder(
            context.applicationContext,
            AppDatabase::class.java,
            "anistation_tv.db",
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
            .build()
    }
}
