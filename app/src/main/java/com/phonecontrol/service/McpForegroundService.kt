package com.phonecontrol.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.phonecontrol.Graph
import com.phonecontrol.R
import com.phonecontrol.RunStatus
import com.phonecontrol.control.Notifs
import com.phonecontrol.data.L
import com.phonecontrol.mcp.McpServer
import com.phonecontrol.tunnel.CloudflaredTunnel
import com.phonecontrol.tunnel.TunnelException
import com.phonecontrol.ui.MainActivity
import kotlinx.coroutines.*

class StopReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { McpForegroundService.stop(c) } }

class McpForegroundService : Service() {
    companion object {
        const val ACTION_START = "start"; const val ACTION_STOP = "stop"
        @Volatile var server: McpServer? = null
        fun start(ctx: Context) { androidx.core.content.ContextCompat.startForegroundService(ctx, Intent(ctx, McpForegroundService::class.java).setAction(ACTION_START)) }
        fun stop(ctx: Context) { ctx.startService(Intent(ctx, McpForegroundService::class.java).setAction(ACTION_STOP)) }
        fun rotateToken() { Graph.scope.launch { val s = server ?: return@launch; s.rotateToken(); val u = Graph.runtime.value.url; if (u != null) Graph.updateRuntime { it.copy(url = u.substringBeforeLast("/") + "/" + s.currentToken) } } }
        fun dropClient(key: String) { server?.dropClient(key) }
    }

    private var job: Job? = null
    private var tunnel: CloudflaredTunnel? = null
    private var wake: PowerManager.WakeLock? = null
    private var baseUrl: String? = null

    override fun onBind(i: Intent?): IBinder? = null

    private fun notification(text: String): Notification {
        Notifs.channels(this)
        val stopPi = PendingIntent.getBroadcast(this, 0, Intent(this, StopReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, Notifs.CH_SERVICE).setSmallIcon(R.drawable.ic_stat_robot)
            .setContentTitle(L.s(this, R.string.app_name)).setContentText(text).setOngoing(true).setContentIntent(open)
            .addAction(0, L.s(this, R.string.notif_stop), stopPi).setPriority(NotificationCompat.PRIORITY_LOW).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { shutdown(); return START_NOT_STICKY }
        if (job?.isActive == true) return START_NOT_STICKY
        val n = notification(L.s(this, R.string.notif_starting))
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
        job = Graph.scope.launch { runAll() }
        return START_NOT_STICKY
    }

    private suspend fun runAll() {
        Graph.updateRuntime { it.copy(status = RunStatus.STARTING, error = null, url = null) }
        try {
            wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "phonecontrol:mcp").apply { acquire(6 * 60 * 60 * 1000L) }
            Graph.overlay.start()
            val srv = McpServer(Graph.scope); server = srv
            val port = srv.start()
            Graph.updateRuntime { it.copy(serverUp = true) }
            val t = CloudflaredTunnel(this, Graph.scope); tunnel = t
            t.onDown = { Graph.scope.launch { recoverTunnel(port) } }
            val base = t.start(port); baseUrl = base
            Graph.updateRuntime { it.copy(status = RunStatus.RUNNING, tunnelUp = true, url = "$base/mcp/${srv.currentToken}") }
            getSystemService(android.app.NotificationManager::class.java).notify(1, notification(L.s(this, R.string.notif_running)))
            val r = Graph.overlay.robot
            r?.request("hiding_right", then = null); delay(200)
            r?.request("revealing_right", then = "idle", fx = "activation_pulse", fxMs = 3000)
            r?.say("✨ " + L.s(this, R.string.bubble_ready), 7000)
            watchLimits()
        } catch (e: CancellationException) { throw e }
        catch (e: Throwable) {
            Graph.updateRuntime { it.copy(status = RunStatus.ERROR, error = (e as? TunnelException)?.message ?: e.message ?: e.javaClass.simpleName) }
            teardown(keepState = true); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        }
    }

    private suspend fun recoverTunnel(port: Int) {
        if (Graph.runtime.value.status != RunStatus.RUNNING) return
        Graph.updateRuntime { it.copy(tunnelUp = false) }
        Graph.overlay.robot?.say("⚠️ " + L.s(this, R.string.bubble_tunnel_lost), 5000)
        var wait = 2000L
        repeat(3) {
            delay(wait); wait *= 2
            try {
                val t = tunnel ?: return
                val base = t.start(port); baseUrl = base
                val tok = server?.currentToken ?: return
                Graph.updateRuntime { it.copy(tunnelUp = true, url = "$base/mcp/$tok") }
                Graph.overlay.robot?.say("🔗 " + L.s(this, R.string.bubble_tunnel_new), 8000)
                return
            } catch (_: Exception) {}
        }
        Graph.updateRuntime { it.copy(status = RunStatus.ERROR, error = L.s(this, R.string.err_tunnel_lost)) }
        shutdown(keepError = true)   // auto-stop when the tunnel cannot be restored
    }

    private suspend fun watchLimits() = coroutineScope {
        launch { Graph.settings.state.collect { Graph.overlay.applySettings() } }
        launch {
            val m = Graph.settings.state.value.maxSessionMin
            if (m > 0) {
                delay((m - 2).coerceAtLeast(0) * 60_000L)
                Graph.overlay.robot?.say("⏳ " + L.s(this@McpForegroundService, R.string.bubble_session_ending), 10_000)
                delay(minOf(m, 2) * 60_000L)
                shutdown()
            }
        }
    }

    private fun teardown(keepState: Boolean = false) {
        runCatching { tunnel?.onDown = null; tunnel?.stop() }; tunnel = null
        runCatching { server?.stop() }; server = null
        runCatching { Graph.overlay.stop() }
        runCatching { if (wake?.isHeld == true) wake?.release() }; wake = null
        if (!keepState) Graph.updateRuntime { it.copy(status = RunStatus.IDLE, url = null, tunnelUp = false, serverUp = false, connected = 0) }
        else Graph.updateRuntime { it.copy(url = null, tunnelUp = false, serverUp = false, connected = 0) }
    }

    private fun shutdown(keepError: Boolean = false) {
        job?.cancel(); job = null
        teardown(keepState = keepError)
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    override fun onDestroy() { job?.cancel(); teardown(Graph.runtime.value.status == RunStatus.ERROR); super.onDestroy() }
}
