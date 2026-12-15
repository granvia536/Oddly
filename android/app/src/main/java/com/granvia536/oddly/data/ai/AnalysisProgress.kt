package com.granvia536.oddly.data.ai

/** UI state for background rule-based feed processing. */
data class AnalysisProgress(
    val isRunning: Boolean = false,
    val processedInBatch: Int = 0,
    val totalInBatch: Int = 0,
    val currentTitle: String = ""
)
