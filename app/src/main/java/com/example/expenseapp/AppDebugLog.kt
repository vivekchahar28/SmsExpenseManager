package com.example.expenseapp

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DebugEntry(
    val time: String,
    val level: String,
    val tag: String,
    val message: String
)

object AppDebugLog {
    private const val MAX_ENTRIES = 500
    private val formatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val _entries = mutableStateListOf<DebugEntry>()
    val entries: List<DebugEntry> get() = _entries

    var enabled by mutableStateOf(false)

    fun clear() {
        _entries.clear()
    }

    fun d(tag: String, message: String) = log("D", tag, message)
    fun i(tag: String, message: String) = log("I", tag, message)
    fun w(tag: String, message: String) = log("W", tag, message)
    fun e(tag: String, message: String, tr: Throwable? = null) = log("E", tag, message, tr)

    private fun log(level: String, tag: String, message: String, tr: Throwable? = null) {
        val safeMessage = if (tr != null) "$message :: ${tr.message}" else message
        when (level) {
            "D" -> Log.d(tag, safeMessage)
            "I" -> Log.i(tag, safeMessage)
            "W" -> Log.w(tag, safeMessage)
            "E" -> Log.e(tag, safeMessage, tr)
        }

        if (!enabled) return
        if (_entries.size >= MAX_ENTRIES) {
            _entries.removeAt(0)
        }
        _entries.add(
            DebugEntry(
                time = formatter.format(Date()),
                level = level,
                tag = tag,
                message = safeMessage
            )
        )
    }
}
