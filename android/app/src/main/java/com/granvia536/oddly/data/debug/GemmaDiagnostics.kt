package com.granvia536.oddly.data.debug

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Persistent, Gemma-only diagnostics. Never store article titles, article text, or raw prompts. */
class GemmaDiagnostics(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("oddly_gemma_diagnostics", Context.MODE_PRIVATE)
    private val lock = Any()
    private val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)
    private val _report = MutableStateFlow(readReport())
    val report: StateFlow<String> = _report.asStateFlow()

    fun event(name: String, detail: String = "") = synchronized(lock) {
        val line = "${formatter.format(Date())} | $name" + if (detail.isBlank()) "" else " | $detail"
        val old = prefs.getString("events", "").orEmpty().lines().filter { it.isNotBlank() }
        val updated = (old + line).takeLast(160).joinToString("\n")
        prefs.edit().putString("events", updated).commit()
        _report.value = buildReport(updated)
    }

    fun exception(name: String, error: Throwable) {
        val stack = error.stackTraceToString().replace("\\r", "").replace("\\n", " <- ").take(12000)
        event(name, "type=${error.javaClass.name}; message=${error.message ?: "(no message)"}; stack=$stack")
    }

    fun clear() = synchronized(lock) {
        prefs.edit().remove("events").commit()
        _report.value = buildReport("")
    }

    private fun readReport(): String = buildReport(prefs.getString("events", "").orEmpty())

    private fun buildReport(events: String): String =
        "ODDLY — GEMMA MODEL DIAGNOSTICS\n" +
            "Persistent log · article titles and article text are never recorded\n" +
            (events.ifBlank { "No Gemma diagnostic events recorded yet." })
}
