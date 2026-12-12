package com.phonecontrol.tunnel

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

class TunnelException(msg: String) : Exception(msg)

/** Runs the cloudflared binary (built from source in CI, packaged as libcloudflared.so) as a Quick Tunnel to the local MCP port. */
class CloudflaredTunnel(private val ctx: Context, private val scope: CoroutineScope) {
    val url = MutableStateFlow<String?>(null)
    val log = MutableStateFlow("")
    @Volatile private var proc: Process? = null
    @Volatile private var stopping = false
    var onDown: (() -> Unit)? = null
    private var reader: Job? = null

    private val urlRe = Regex("https://[a-z0-9-]+\\.trycloudflare\\.com")

    fun binary(): File = File(ctx.applicationInfo.nativeLibraryDir, "libcloudflared.so")

    suspend fun start(port: Int): String {
        stop(); stopping = false; url.value = null
        val bin = binary()
        if (!bin.exists()) throw TunnelException("cloudflared binary is missing from this build (libcloudflared.so). Build the APK with GitHub Actions (see README).")
        val pb = ProcessBuilder(bin.absolutePath, "tunnel", "--url", "http://127.0.0.1:$port", "--no-autoupdate", "--protocol", "http2", "--metrics", "127.0.0.1:0")
        pb.environment()["HOME"] = ctx.filesDir.absolutePath
        pb.environment()["TMPDIR"] = ctx.cacheDir.absolutePath
        pb.environment()["SSL_CERT_DIR"] = "/system/etc/security/cacerts"
        pb.redirectErrorStream(true)
        val p = try { pb.start() } catch (e: Exception) { throw TunnelException("Could not execute cloudflared: ${e.message}") }
        proc = p
        val found = CompletableDeferred<String?>()
        val sb = StringBuilder()
        var foundUrl: String? = null
        var registered = false
        reader = scope.launch(Dispatchers.IO) {
            try {
                p.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        sb.appendLine(line); if (sb.length > 6000) sb.delete(0, 2000); log.value = sb.toString()
                        if (foundUrl == null) urlRe.find(line)?.let { foundUrl = it.value }
                        if (!registered && (line.contains("Registered tunnel connection") || line.contains("Connection ") && line.contains("registered"))) registered = true
                        if (foundUrl != null && registered && !found.isCompleted) found.complete(foundUrl)
                    }
                }
            } catch (_: Exception) {}
            if (!found.isCompleted) found.complete(null)
            if (!stopping) onDown?.invoke()
        }
        val r = withTimeoutOrNull(60_000) { found.await() }
        if (r == null) {
            val l = sb.toString()
            stop()
            val hint = when {
                l.contains("no such host", true) || l.contains("lookup", true) -> "DNS problem (the phone could not resolve Cloudflare). Check internet / Private DNS."
                l.contains("i/o timeout", true) || l.contains("dial", true) -> "Network blocked or no internet."
                else -> "Tunnel did not become ready in 60 s."
            }
            throw TunnelException("$hint\n${l.takeLast(300)}")
        }
        url.value = r
        return r
    }

    fun stop() {
        stopping = true
        runCatching { proc?.destroy() }
        runCatching { if (proc?.isAlive == true) proc?.destroyForcibly() }
        proc = null; reader?.cancel(); reader = null; url.value = null
    }
}
