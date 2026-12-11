package com.granvia536.oddly.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "feed_sources")
data class FeedSourceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val publisher: String,
    val feedUrl: String,
    val language: String,
    val categoryHint: String,
    val enabled: Boolean = true,
    val isCustom: Boolean = false,
    val lastFetchedEpochMs: Long? = null,
    val lastStatus: String? = null,
    val lastError: String? = null,
    val articleCount: Int = 0
)
