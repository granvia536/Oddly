package com.granvia536.oddly.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ArticleEntity::class,
        SwipeHistoryEntity::class,
        PreferenceWeightEntity::class,
        FeedSourceEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class OddlyDatabase : RoomDatabase() {
    abstract fun articleDao(): ArticleDao
    abstract fun swipeHistoryDao(): SwipeHistoryDao
    abstract fun preferenceWeightDao(): PreferenceWeightDao
    abstract fun feedSourceDao(): FeedSourceDao

    companion object {
        private const val DB_NAME = "oddly_local.db"

        fun build(context: Context): OddlyDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                OddlyDatabase::class.java,
                DB_NAME
            )
                .fallbackToDestructiveMigration(dropAllTables = false)
                .build()
    }
}
