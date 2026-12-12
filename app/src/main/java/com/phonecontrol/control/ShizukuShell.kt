package com.phonecontrol.control

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.phonecontrol.BuildConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import rikka.shizuku.Shizuku

enum class ShizukuState { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, READY }

object ShizukuShell : ShellRunner {
    override val name = "Shizuku"
    const val PKG = "moe.shizuku.privileged.api"
    val state = MutableStateFlow(ShizukuState.NOT_INSTALLED)
    @Volatile private var service: IShellService? = null
    @Volatile private var pending: CompletableDeferred<IShellService?>? = null
    private var appCtx: Context? = null
    private var inited = false

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(BuildConfig.APPLICATION_ID, ShellUserService::class.java.name))
            .daemon(false).processNameSuffix("shell").debuggable(BuildConfig.DEBUG).version(1)
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = if (binder != null && binder.pingBinder()) IShellService.Stub.asInterface(binder) else null
            pending?.complete(service)
        }
        override fun onServiceDisconnected(name: ComponentName?) { service = null }
    }

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        if (inited) { refresh(); return }
        inited = true
        Shizuku.addBinderReceivedListenerSticky { refresh() }
        Shizuku.addBinderDeadListener { service = null; refresh() }
        Shizuku.addRequestPermissionResultListener { _, _ -> refresh() }
        refresh()
    }

    private fun installed(ctx: Context) = try { ctx.packageManager.getPackageInfo(PKG, 0); true } catch (_: Exception) { false }

    fun refresh() {
        val ctx = appCtx ?: return
        state.value = when {
            !installed(ctx) -> ShizukuState.NOT_INSTALLED
            !Shizuku.pingBinder() -> ShizukuState.NOT_RUNNING
            Shizuku.isPreV11() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> ShizukuState.NO_PERMISSION
            else -> ShizukuState.READY
        }
    }

    fun requestPermission() {
        refresh()
        if (state.value == ShizukuState.NO_PERMISSION && !Shizuku.isPreV11()) Shizuku.requestPermission(1001)
    }

    private suspend fun bind(): IShellService? {
        service?.let { if (it.asBinder().pingBinder()) return it }
        refresh()
        if (state.value != ShizukuState.READY) return null
        val d = CompletableDeferred<IShellService?>()
        pending = d
        withContext(Dispatchers.Main) { try { Shizuku.bindUserService(args, conn) } catch (e: Throwable) { d.complete(null) } }
        return withTimeoutOrNull(8000) { d.await() }
    }

    override suspend fun ready(): Boolean = bind() != null

    override suspend fun execBytes(cmd: String, timeoutMs: Long): ByteArray {
        val s = bind() ?: throw ControlException("Shizuku is not ready (not running or permission missing).")
        val pfd: ParcelFileDescriptor = withContext(Dispatchers.IO) { s.execStream(cmd) } ?: throw ControlException("Shizuku returned no stream.")
        return coroutineScope {
            val job = async(Dispatchers.IO) { ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() } }
            val r = withTimeoutOrNull(timeoutMs) { job.await() }
            if (r == null) { runCatching { pfd.close() }; job.cancel(); throw ControlException("Shell command timed out: ${cmd.take(60)}") }
            r
        }
    }
}
