package com.granvia536.oddly.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ArticleEntity::class,
        SwipeHistoryEntity::class,
        PreferenceWeightEntity::class,
        FeedSourceEntity::class
    ],
    version = 6,
    exportSchema = true
)
abstract class OddlyDatabase : RoomDatabase() {
    abstract fun articleDao(): ArticleDao
    abstract fun swipeHistoryDao(): SwipeHistoryDao
    abstract fun preferenceWeightDao(): PreferenceWeightDao
    abstract fun feedSourceDao(): FeedSourceDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE articles ADD COLUMN imageSearchTerms TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE articles ADD COLUMN imageCredit TEXT")
                db.execSQL("ALTER TABLE articles ADD COLUMN imageLicense TEXT")
                db.execSQL("ALTER TABLE articles ADD COLUMN imagePageUrl TEXT")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE articles ADD COLUMN keywordsCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE swipe_history ADD COLUMN keywordsCsv TEXT NOT NULL DEFAULT ''")
                // Re-run existing stories once so their keywords are populated by the new extractor.
                db.execSQL("UPDATE articles SET aiProcessed = 0, aiExcluded = 0, aiExclusionReason = NULL")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE articles ADD COLUMN aiAttemptCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE articles ADD COLUMN aiNextAttemptAtEpochMs INTEGER")
                db.execSQL("ALTER TABLE articles ADD COLUMN aiLastError TEXT")
                db.execSQL("ALTER TABLE articles ADD COLUMN aiArticleTextLength INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE articles ADD COLUMN aiChunkCount INTEGER NOT NULL DEFAULT 0")
                // Earlier headline-only classifications are not valid full-article assessments.
                db.execSQL("UPDATE articles SET aiProcessed = 0, aiProcessedAtEpochMs = NULL, aiExcluded = 0, aiExclusionReason = NULL, aiSimilaritySummary = NULL, aiConfidence = 0.0")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE articles ADD COLUMN feedViewCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE articles ADD COLUMN readAtEpochMs INTEGER")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE articles ADD COLUMN firstFeedSeenAtEpochMs INTEGER")
            }
        }

        private const val DB_NAME = "oddly_local.db"

        fun build(context: Context): OddlyDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                OddlyDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build()
    }
}
