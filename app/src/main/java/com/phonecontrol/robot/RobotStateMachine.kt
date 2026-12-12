package com.phonecontrol.robot

import android.content.Context
import org.json.JSONObject

/** Reads animation_manifest.json at runtime (never hard-coded) and enforces the allowed transitions via BFS through `next`. */
class RobotStateMachine(ctx: Context) {
    data class Anim(val id: String, val category: String, val loop: Boolean, val next: List<String>)

    val anims: Map<String, Anim>

    init {
        val txt = ctx.assets.open("robot/animation_manifest.json").bufferedReader().use { it.readText() }
        val arr = JSONObject(txt).getJSONArray("animations")
        val m = LinkedHashMap<String, Anim>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val nx = o.optJSONArray("next")
            val next = if (nx == null) emptyList() else (0 until nx.length()).map { nx.getString(it) }
            m[o.getString("id")] = Anim(o.getString("id"), o.optString("category"), o.optBoolean("loop"), next)
        }
        anims = m
    }

    fun isLoop(id: String) = anims[id]?.loop ?: true
    fun has(id: String) = anims.containsKey(id)

    /** Shortest allowed path from [from] to [to] (excluding [from]); replays non-looping clips if from == to. */
    fun route(from: String, to: String): List<String> {
        if (!has(to)) return emptyList()
        if (from == to) return if (isLoop(to)) emptyList() else listOf(to)
        if (!has(from)) return listOf(to)
        val prev = HashMap<String, String>()
        val q = ArrayDeque<String>()
        q.add(from); prev[from] = ""
        while (q.isNotEmpty()) {
            val cur = q.removeFirst()
            if (cur == to) break
            for (n in anims[cur]?.next.orEmpty()) {
                if (!prev.containsKey(n) && anims[n]?.category in CHARACTER_CATS) { prev[n] = cur; q.add(n) }
            }
        }
        if (!prev.containsKey(to)) return listOf("idle", to).filter { has(it) }
        val path = ArrayList<String>()
        var c = to
        while (c != from && c.isNotEmpty()) { path.add(0, c); c = prev[c] ?: break }
        return path
    }

    companion object { val CHARACTER_CATS = setOf("Character", "Movement", "Actions", "Expressions") }
}
