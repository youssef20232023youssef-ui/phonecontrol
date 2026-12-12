package com.phonecontrol.control

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.conscrypt.Conscrypt
import java.security.PrivateKey
import java.security.Security
import java.security.cert.Certificate

class PcAdbManager(ctx: Context) : AbsAdbConnectionManager() {
    private val pair = KeyVault(ctx).load()
    override fun getPrivateKey(): PrivateKey = pair.first
    override fun getCertificate(): Certificate = pair.second
    override fun getDeviceName(): String = "phonecontrol"
}

/** Built-in ADB client (Wireless Debugging: pairing + TLS). Commands use the raw `exec:` service so binary output is not mangled. */
object AdbShell : ShellRunner {
    override val name = "ADB"
    val connected = MutableStateFlow(false)
    val message = MutableStateFlow("")
    private var mgr: PcAdbManager? = null
    private var provider = false

    private fun manager(ctx: Context): PcAdbManager {
        if (!provider) { runCatching { Security.insertProviderAt(Conscrypt.newProvider(), 1) }; provider = true }
        return mgr ?: PcAdbManager(ctx.applicationContext).also { mgr = it }
    }

    suspend fun pair(ctx: Context, host: String, port: Int, code: String): Boolean = withContext(Dispatchers.IO) {
        try { val ok = manager(ctx).pair(host, port, code); message.value = if (ok) "paired" else "pair failed"; ok }
        catch (e: Throwable) { message.value = "pair error: ${e.message}"; false }
    }

    suspend fun connect(ctx: Context, host: String, port: Int): Boolean = withContext(Dispatchers.IO) {
        try { val ok = manager(ctx).connect(host, port); connected.value = ok; ok }
        catch (e: Throwable) { message.value = "connect error: ${e.message}"; connected.value = false; false }
    }

    /** Finds the current wireless-debugging connect port through mDNS and connects. */
    suspend fun autoConnect(ctx: Context): Boolean {
        if (connected.value && ready()) return true
        val svc = AdbDiscovery.discover(ctx, "_adb-tls-connect._tcp", 6000) ?: run { message.value = "no wireless-debugging service found (is it enabled and on Wi-Fi?)"; return false }
        return connect(ctx, svc.first, svc.second)
    }

    override suspend fun ready(): Boolean = withContext(Dispatchers.IO) {
        val ok = try { mgr?.isConnected == true } catch (_: Throwable) { false }
        connected.value = ok; ok
    }

    override suspend fun execBytes(cmd: String, timeoutMs: Long): ByteArray {
        val m = mgr ?: throw ControlException("ADB is not connected.")
        if (!ready()) {
            // try to recover (port changed / connection dropped)
            val appCtx = com.phonecontrol.Graph.app
            if (!autoConnect(appCtx)) throw ControlException("ADB connection lost. Re-enable Wireless debugging and reconnect from the app.")
        }
        return withContext(Dispatchers.IO) {
            val job = async {
                val stream = m.openStream("exec:$cmd")
                try { stream.openInputStream().readBytes() } finally { runCatching { stream.close() } }
            }
            val r = withTimeoutOrNull(timeoutMs) { job.await() }
            if (r == null) { job.cancel(); throw ControlException("Shell command timed out: ${cmd.take(60)}") }
            r
        }
    }

    fun disconnect() { runCatching { mgr?.disconnect() }; connected.value = false }
}

object AdbDiscovery {
    /** Returns host to port of the first service of [type], or null on timeout. */
    suspend fun discover(ctx: Context, type: String, timeoutMs: Long): Pair<String, Int>? {
        val nsd = ctx.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
        val result = CompletableDeferred<Pair<String, Int>?>()
        val resolveListener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(s: NsdServiceInfo, code: Int) {}
            override fun onServiceResolved(s: NsdServiceInfo) {
                val h = s.host?.hostAddress
                if (h != null) result.complete(h to s.port)
            }
        }
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(t: String, e: Int) { result.complete(null) }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onServiceFound(s: NsdServiceInfo) { runCatching { @Suppress("DEPRECATION") nsd.resolveService(s, resolveListener) } }
            override fun onServiceLost(s: NsdServiceInfo) {}
        }
        return try {
            nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, discovery)
            withTimeoutOrNull(timeoutMs) { result.await() }
        } finally { runCatching { nsd.stopServiceDiscovery(discovery) } }
    }
}
