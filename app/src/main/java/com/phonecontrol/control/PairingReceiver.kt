package com.phonecontrol.control

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.phonecontrol.Graph
import com.phonecontrol.R
import com.phonecontrol.data.L
import kotlinx.coroutines.launch

object Notifs {
    const val CH_SERVICE = "svc"
    const val CH_PAIR = "pair"
    fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_SERVICE, L.s(ctx, R.string.ch_service), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_PAIR, L.s(ctx, R.string.ch_pair), NotificationManager.IMPORTANCE_HIGH))
    }
}

/** Pairing-code entry from a notification (RemoteInput) so the user never has to leave the Settings pairing dialog. */
object AdbPairingFlow {
    private var job: kotlinx.coroutines.Job? = null
    const val ID = 4711

    fun start(ctx: Context) {
        Notifs.channels(ctx)
        job?.cancel()
        job = Graph.scope.launch {
            val svc = AdbDiscovery.discover(ctx, "_adb-tls-pairing._tcp", 180_000) ?: return@launch
            notify(ctx, svc.first, svc.second)
        }
    }

    fun stop() { job?.cancel() }

    fun notify(ctx: Context, host: String, port: Int) {
        val ri = RemoteInput.Builder("code").setLabel(L.s(ctx, R.string.pair_code_hint)).build()
        val intent = Intent(ctx, PairingReceiver::class.java).putExtra("host", host).putExtra("port", port)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val pi = PendingIntent.getBroadcast(ctx, 1, intent, flags)
        val action = NotificationCompat.Action.Builder(R.drawable.ic_stat_robot, L.s(ctx, R.string.pair_enter_code), pi).addRemoteInput(ri).build()
        val n = NotificationCompat.Builder(ctx, Notifs.CH_PAIR).setSmallIcon(R.drawable.ic_stat_robot)
            .setContentTitle(L.s(ctx, R.string.pair_notif_title)).setContentText(L.s(ctx, R.string.pair_notif_text))
            .setPriority(NotificationCompat.PRIORITY_HIGH).addAction(action).setOnlyAlertOnce(true).build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(ID, n) }
    }

    fun result(ctx: Context, ok: Boolean) {
        val n = NotificationCompat.Builder(ctx, Notifs.CH_PAIR).setSmallIcon(R.drawable.ic_stat_robot)
            .setContentTitle(L.s(ctx, if (ok) R.string.pair_ok else R.string.pair_fail)).setAutoCancel(true).build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(ID, n) }
    }
}

class PairingReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence("code")?.toString()?.trim().orEmpty()
        val host = intent.getStringExtra("host") ?: return
        val port = intent.getIntExtra("port", 0)
        val pending = goAsync()
        Graph.scope.launch {
            try {
                val ok = AdbShell.pair(ctx, host, port, code) && AdbShell.autoConnect(ctx)
                if (ok) Graph.settings.setAccessMode("adb")
                AdbPairingFlow.result(ctx, ok)
            } finally { pending.finish() }
        }
    }
}
