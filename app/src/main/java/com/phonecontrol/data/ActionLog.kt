package com.phonecontrol.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

data class LogEntry(val ts: Long, val client: String, val tool: String, val summary: String, val ok: Boolean, val detail: String = "")

/** Local operations log (JSON lines in app-private storage; replaces Room, see DECISIONS.md). */
class ActionLog(ctx: Context, private val scope: CoroutineScope) {
    private val file = File(ctx.filesDir, "actions.jsonl")
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries
    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count
    private val lock = Any()

    init {
        scope.launch(Dispatchers.IO) {
            try {
                if (file.exists()) {
                    val lines = file.readLines().takeLast(500)
                    val list = lines.mapNotNull { runCatching { parse(it) }.getOrNull() }
                    synchronized(lock) { _entries.value = list.takeLast(200) }
                    file.writeText(lines.joinToString("\n") + "\n")
                }
            } catch (_: Exception) {}
        }
    }

    private fun parse(s: String): LogEntry {
        val o = JSONObject(s)
        return LogEntry(o.getLong("ts"), o.optString("client"), o.optString("tool"), o.optString("summary"), o.optBoolean("ok"), o.optString("detail"))
    }

    fun add(e: LogEntry) {
        synchronized(lock) { _entries.value = (_entries.value + e).takeLast(200); _count.value = _count.value + 1 }
        scope.launch(Dispatchers.IO) {
            try {
                val o = JSONObject().put("ts", e.ts).put("client", e.client).put("tool", e.tool)
                    .put("summary", e.summary).put("ok", e.ok).put("detail", e.detail)
                file.appendText(o.toString() + "\n")
            } catch (_: Exception) {}
        }
    }

    fun clear() {
        synchronized(lock) { _entries.value = emptyList(); _count.value = 0 }
        scope.launch(Dispatchers.IO) { runCatching { file.delete() } }
    }
}
