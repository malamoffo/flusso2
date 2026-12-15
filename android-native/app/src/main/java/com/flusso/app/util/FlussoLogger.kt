package com.flusso.app.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LogLevel {
    LOG, INFO, WARN, ERROR
}

data class ConsoleLogEntry(
    val timestamp: Long = System.currentTimeMillis(),
    val level: LogLevel,
    val tag: String,
    val message: String
)

object FlussoLogger {
    private const val MAX_ENTRIES = 1000
    private val _logs = MutableStateFlow<List<ConsoleLogEntry>>(emptyList())
    val logs: StateFlow<List<ConsoleLogEntry>> = _logs.asStateFlow()

    fun log(tag: String, message: String) = append(LogLevel.LOG, tag, message)
    fun info(tag: String, message: String) = append(LogLevel.INFO, tag, message)
    fun warn(tag: String, message: String) = append(LogLevel.WARN, tag, message)
    fun error(tag: String, message: String) = append(LogLevel.ERROR, tag, message)

    private fun append(level: LogLevel, tag: String, message: String) {
        val entry = ConsoleLogEntry(
            timestamp = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = message
        )
        _logs.value = (_logs.value + entry).takeLast(MAX_ENTRIES)
    }

    fun clear() {
        _logs.value = emptyList()
    }

    fun formatAsText(entries: List<ConsoleLogEntry> = _logs.value): String {
        val df = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        return entries.joinToString("\n") { entry ->
            "[${df.format(Date(entry.timestamp))}] [${entry.level.name}] [${entry.tag}] ${entry.message}"
        }
    }
}
