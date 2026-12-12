package com.phonecontrol.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Policy { ALLOW, ASK, DENY }
enum class Category { READ, INPUT, FILES, SYSTEM, DISPLAY }

data class ClientRec(
    val key: String,
    val name: String,
    val version: String = "",
    val family: String = "unknown",
    val firstSeen: Long = System.currentTimeMillis(),
    val lastSeen: Long = System.currentTimeMillis(),
    val commands: Int = 0,
    val ip: String = "",
    val country: String = "",
    val approved: Boolean = false,
    val blocked: Boolean = false,
    val read: Policy = Policy.ASK,
    val input: Policy = Policy.ASK,
    val files: Policy = Policy.ASK,
    val online: Boolean = false,
    val activity: String = "",
) {
    fun policy(c: Category): Policy = when (c) {
        Category.READ -> read; Category.INPUT -> input; Category.FILES -> files
        Category.SYSTEM -> Policy.ASK; Category.DISPLAY -> Policy.ALLOW
    }
    val displayName: String get() = when (family) {
        "claude" -> "Claude"; "chatgpt" -> "ChatGPT"; "deepseek" -> "DeepSeek"; "cursor" -> "Cursor"; else -> name.ifBlank { "?" }
    }
}

fun familyOf(name: String): String {
    val n = name.lowercase()
    return when {
        "claude" in n || "anthropic" in n -> "claude"
        "chatgpt" in n || "openai" in n || "gpt" in n -> "chatgpt"
        "deepseek" in n -> "deepseek"
        "cursor" in n -> "cursor"
        else -> "unknown"
    }
}

/** Persisted per-client policies. `online`/`activity` are runtime-only. */
class ClientStore(ctx: Context) {
    private val file = File(ctx.filesDir, "clients.json")
    private val _clients = MutableStateFlow<Map<String, ClientRec>>(emptyMap())
    val clients: StateFlow<Map<String, ClientRec>> = _clients
    private val lock = Any()

    init { load() }

    private fun load() {
        try {
            if (!file.exists()) return
            val arr = JSONArray(file.readText())
            val m = LinkedHashMap<String, ClientRec>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val r = ClientRec(
                    key = o.getString("key"), name = o.optString("name"), version = o.optString("version"),
                    family = o.optString("family", "unknown"), firstSeen = o.optLong("firstSeen"), lastSeen = o.optLong("lastSeen"),
                    commands = o.optInt("commands"), ip = o.optString("ip"), country = o.optString("country"),
                    approved = o.optBoolean("approved"), blocked = o.optBoolean("blocked"),
                    read = pol(o.optString("read")), input = pol(o.optString("input")), files = pol(o.optString("files")),
                )
                m[r.key] = r
            }
            _clients.value = m
        } catch (_: Exception) {}
    }

    private fun pol(s: String) = runCatching { Policy.valueOf(s) }.getOrDefault(Policy.ASK)

    private fun save() {
        try {
            val arr = JSONArray()
            _clients.value.values.forEach { r ->
                arr.put(JSONObject().put("key", r.key).put("name", r.name).put("version", r.version).put("family", r.family)
                    .put("firstSeen", r.firstSeen).put("lastSeen", r.lastSeen).put("commands", r.commands).put("ip", r.ip)
                    .put("country", r.country).put("approved", r.approved).put("blocked", r.blocked)
                    .put("read", r.read.name).put("input", r.input.name).put("files", r.files.name))
            }
            file.writeText(arr.toString())
        } catch (_: Exception) {}
    }

    fun get(key: String): ClientRec? = _clients.value[key]

    fun update(key: String, persist: Boolean = true, f: (ClientRec) -> ClientRec) {
        synchronized(lock) {
            val cur = _clients.value[key] ?: return
            _clients.value = _clients.value + (key to f(cur))
            if (persist) save()
        }
    }

    fun upsertOnConnect(name: String, version: String, ip: String, country: String): ClientRec {
        synchronized(lock) {
            val key = familyOf(name) + ":" + name.lowercase()
            val cur = _clients.value[key]
            val rec = (cur ?: ClientRec(key = key, name = name, family = familyOf(name)))
                .copy(version = version, lastSeen = System.currentTimeMillis(), ip = ip.ifBlank { cur?.ip ?: "" },
                    country = country.ifBlank { cur?.country ?: "" }, online = true)
            _clients.value = _clients.value + (key to rec); save()
            return rec
        }
    }

    fun setOnline(key: String, online: Boolean) = update(key, false) { it.copy(online = online) }
    fun delete(key: String) { synchronized(lock) { _clients.value = _clients.value - key; save() } }
    fun resetAllOnline() { synchronized(lock) { _clients.value = _clients.value.mapValues { it.value.copy(online = false) } } }
}
