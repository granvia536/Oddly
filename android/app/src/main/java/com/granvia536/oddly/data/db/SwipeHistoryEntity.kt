package com.granvia536.oddly.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "swipe_history",
    indices = [
        Index(value = ["articleId"]),
        Index(value = ["timestampEpochMs"])
    ]
)
data class SwipeHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val articleId: String,
    val articleTitle: String,
    val subject: String,
    val subcategoriesCsv: String,
    val tone: String,
    val humourType: String,
    val action: Int,
    val previousSwipeState: Int,
    val timestampEpochMs: Long,
    @ColumnInfo(defaultValue = "''") val keywordsCsv: String = ""
)
