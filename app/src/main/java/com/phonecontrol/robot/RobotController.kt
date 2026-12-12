package com.phonecontrol.robot

import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Drives one RobotWebView: a conflating request queue (newest request wins, older paths are aborted),
 * BFS routing through allowed transitions, auto-sleep and a bubble queue (max 3).
 */
class RobotController(
    private val scope: CoroutineScope,
    private val web: RobotWebView,
    private val sm: RobotStateMachine,
    private val autoSleep: Boolean = true,
    private val sideProvider: () -> String = { "right" },
    private val onBubbleChanged: (Boolean) -> Unit = {},
) {
    private data class Req(val target: String, val then: String?, val holdMs: Long, val fx: String?, val fxMs: Long)
    data class Msg(val text: String, val ttlMs: Long)

    val state = MutableStateFlow("idle")
    @Volatile private var epoch = 0
    @Volatile private var signal: CompletableDeferred<String>? = null
    private val reqs = Channel<Req>(Channel.CONFLATED)
    @Volatile private var lastActivity = SystemClock.elapsedRealtime()
    @Volatile var lastMessage: String = ""; private set

    private val queue = ArrayDeque<Msg>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var bubbleVisible = false
    @Volatile var paused = false

    private val jobs = ArrayList<Job>()

    init {
        web.onEnded = { id -> if (id == state.value) signal?.complete(id) }
        jobs += scope.launch { for (r in reqs) runCatching { process(r) } }
        jobs += scope.launch { bubbleLoop() }
        if (autoSleep) jobs += scope.launch {
            while (isActive) {
                delay(5000)
                if (!paused && state.value == "idle" && SystemClock.elapsedRealtime() - lastActivity > 60_000) {
                    request("sleeping", then = null)
                    web.fx("floating_particles", 60_000)
                }
            }
        }
    }

    fun stop() { jobs.forEach { it.cancel() } }

    /** Request a robot state. Non-looping targets return to [then] (default idle) after they end. */
    fun request(target: String, then: String? = "idle", holdMs: Long = 0, fx: String? = null, fxMs: Long = 1500) {
        lastActivity = SystemClock.elapsedRealtime()
        epoch++
        signal?.complete("")
        reqs.trySend(Req(target, then, holdMs, fx, fxMs))
    }

    fun touch() { lastActivity = SystemClock.elapsedRealtime() }

    fun effect(id: String, ms: Long) = web.fx(id, ms)

    private suspend fun waitOrAbort(ms: Long) {
        val d = CompletableDeferred<String>()
        signal = d
        withTimeoutOrNull(ms) { d.await() }
    }

    private suspend fun process(r: Req) {
        val my = epoch
        val steps = sm.route(state.value, r.target)
        for ((i, s) in steps.withIndex()) {
            if (epoch != my) return
            state.value = s
            web.play(s)
            if (i == steps.lastIndex && r.fx != null) web.fx(r.fx, r.fxMs)
            if (sm.isLoop(s)) { if (i != steps.lastIndex) waitOrAbort(350) }
            else waitOrAbort(4800)
        }
        if (epoch != my) return
        if (steps.isEmpty() && r.fx != null) web.fx(r.fx, r.fxMs)
        if (r.holdMs > 0) { waitOrAbort(r.holdMs); if (epoch != my) return }
        val then = r.then
        if (then != null && state.value != then && (!sm.isLoop(state.value) || r.holdMs > 0)) {
            for (s in sm.route(state.value, then)) {
                if (epoch != my) return
                state.value = s; web.play(s)
                if (!sm.isLoop(s)) waitOrAbort(4800)
            }
        }
    }

    // ---- bubbles ----
    fun say(text: String, ttlMs: Long = 6000) {
        if (text.isBlank()) return
        synchronized(queue) {
            while (queue.size >= 3) queue.removeFirst()
            queue.addLast(Msg(text, ttlMs))
        }
        lastMessage = text
        wake.trySend(Unit)
    }

    /** Show the last message again (user tapped the robot). */
    fun replay() { if (lastMessage.isNotBlank()) say(lastMessage, 4000) }

    private suspend fun bubbleLoop() {
        var prevLen = 0
        while (true) {
            val m = synchronized(queue) { if (queue.isEmpty()) null else queue.removeFirst() }
            if (m == null) {
                if (bubbleVisible) { web.bubbleHide(); delay(500); bubbleVisible = false; prevLen = 0; onBubbleChanged(false) }
                wake.receive(); continue
            }
            if (!bubbleVisible) {
                onBubbleChanged(true)
                delay(60)
                web.bubbleShow(m.text, sideProvider())
                bubbleVisible = true
                delay(450)
            } else {
                web.bubbleText(m.text, m.text.length > prevLen)
                delay(350)
            }
            prevLen = m.text.length
            val more = synchronized(queue) { queue.isNotEmpty() }
            val hold = if (more) minOf(m.ttlMs, 1800L) else m.ttlMs
            val d = CompletableDeferred<Unit>()
            withTimeoutOrNull(hold) { while (isActive) { delay(100); if (synchronized(queue) { queue.isNotEmpty() } && hold > 1800) break } }
            d.complete(Unit)
        }
    }
}
