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
        AnimeIdentityLinkEntity::class,
        RecommendationFeedbackEntity::class,
        RecommendationCacheEntity::class,
        AnimeOpeningSeenEntity::class,
        PendingYummySyncEntity::class,
        YummySyncSnapshotEntity::class,
    ],
    version = 11,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun watchHistoryDao(): WatchHistoryDao
    abstract fun libraryDao(): LibraryDao
    abstract fun jikanCacheDao(): JikanCacheDao
    abstract fun animeIdentityDao(): AnimeIdentityDao
    abstract fun recommendationDao(): RecommendationDao
    abstract fun yummySyncDao(): YummySyncDao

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

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `anime_identity_link` (
                        `providerId` TEXT NOT NULL,
                        `animeId` TEXT NOT NULL,
                        `canonicalId` TEXT NOT NULL,
                        `shikimoriId` INTEGER,
                        `anilibriaAlias` TEXT,
                        `normalizedTitle` TEXT NOT NULL,
                        `year` INTEGER,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`providerId`, `animeId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_anime_identity_link_canonicalId` ON `anime_identity_link` (`canonicalId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_anime_identity_link_shikimoriId` ON `anime_identity_link` (`shikimoriId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_anime_identity_link_anilibriaAlias` ON `anime_identity_link` (`anilibriaAlias`)",
                )
                // Backfill existing Shikimori records into canonical shiki:<id> links safely.
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `anime_identity_link` (
                        `providerId`, `animeId`, `canonicalId`, `shikimoriId`,
                        `anilibriaAlias`, `normalizedTitle`, `year`, `updatedAtMs`
                    )
                    SELECT `providerId`, `animeId`, 'shiki:' || `animeId`, CAST(`animeId` AS INTEGER),
                           NULL, lower(`title`), NULL, `updatedAtMs`
                    FROM `anime_watch_state`
                    WHERE `providerId` = 'shikimori' AND CAST(`animeId` AS INTEGER) > 0
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `anime_identity_link` (
                        `providerId`, `animeId`, `canonicalId`, `shikimoriId`,
                        `anilibriaAlias`, `normalizedTitle`, `year`, `updatedAtMs`
                    )
                    SELECT `providerId`, `animeId`, 'shiki:' || `animeId`, CAST(`animeId` AS INTEGER),
                           NULL, lower(`title`), `year`, `updatedAtMs`
                    FROM `library_anime`
                    WHERE `providerId` = 'shikimori' AND CAST(`animeId` AS INTEGER) > 0
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recommendation_feedback` (
                        `profileId` TEXT NOT NULL,
                        `canonicalId` TEXT NOT NULL,
                        `action` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `canonicalId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recommendation_feedback_profileId` ON `recommendation_feedback` (`profileId`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recommendation_cache` (
                        `profileId` TEXT NOT NULL,
                        `canonicalId` TEXT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `animeId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `originalTitle` TEXT,
                        `posterUrl` TEXT NOT NULL,
                        `backdropUrl` TEXT,
                        `year` INTEGER,
                        `rating` REAL,
                        `status` TEXT,
                        `shikimoriId` INTEGER,
                        `anilibriaAlias` TEXT,
                        `score` REAL NOT NULL,
                        `reasonType` TEXT NOT NULL,
                        `reasonArg` TEXT NOT NULL,
                        `rankOrder` INTEGER NOT NULL,
                        `computedAtMs` INTEGER NOT NULL,
                        `modelVersion` TEXT NOT NULL,
                        PRIMARY KEY(`profileId`, `canonicalId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recommendation_cache_profileId_rankOrder` ON `recommendation_cache` (`profileId`, `rankOrder`)",
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `anime_opening_seen` (
                        `profileId` TEXT NOT NULL,
                        `canonicalId` TEXT NOT NULL,
                        `firstEpisodeKey` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `canonicalId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_anime_opening_seen_profileId` ON `anime_opening_seen` (`profileId`)",
                )
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_yummy_sync` (
                        `operationKey` TEXT NOT NULL,
                        `profileId` TEXT NOT NULL,
                        `operationType` TEXT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `animeId` TEXT NOT NULL,
                        `yummyAnimeId` TEXT,
                        `listType` TEXT,
                        `isFavorite` INTEGER,
                        `remoteVideoId` INTEGER,
                        `episodeNumber` TEXT,
                        `translationName` TEXT,
                        `playerName` TEXT,
                        `positionSec` INTEGER NOT NULL,
                        `durationSec` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        `attemptCount` INTEGER NOT NULL,
                        `lastError` TEXT,
                        PRIMARY KEY(`operationKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_yummy_sync_profileId_updatedAtMs` ON `pending_yummy_sync` (`profileId`, `updatedAtMs`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `yummy_sync_snapshot` (
                        `profileId` TEXT NOT NULL,
                        `yummyAnimeId` TEXT NOT NULL,
                        `lastSyncedListType` TEXT,
                        `lastSyncedFavorite` INTEGER NOT NULL,
                        `syncedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `yummyAnimeId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_yummy_sync_snapshot_profileId` ON `yummy_sync_snapshot` (`profileId`)",
                )
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_anime_watch_state_profileId_updatedAtMs` ON `anime_watch_state` (`profileId`, `updatedAtMs`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_episode_progress_profileId` ON `episode_progress` (`profileId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_library_anime_profileId_updatedAtMs` ON `library_anime` (`profileId`, `updatedAtMs`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_library_anime_profileId_listType` ON `library_anime` (`profileId`, `listType`)",
                )
            }
        }

        fun build(context: Context): AppDatabase = Room.databaseBuilder(
            context.applicationContext,
            AppDatabase::class.java,
            "anistation_tv.db",
        )
            .addMigrations(
                MIGRATION_1_2,
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_5,
                MIGRATION_5_6,
                MIGRATION_6_7,
                MIGRATION_7_8,
                MIGRATION_8_9,
                MIGRATION_9_10,
                MIGRATION_10_11,
            )
            .build()
    }
}
