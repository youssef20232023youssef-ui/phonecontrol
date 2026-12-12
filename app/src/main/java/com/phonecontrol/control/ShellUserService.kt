package com.phonecontrol.control

import android.os.ParcelFileDescriptor
import kotlin.system.exitProcess

/** Runs inside the Shizuku server process with shell privileges. Output is streamed through a pipe (Binder is limited to ~1MB). */
class ShellUserService : IShellService.Stub() {
    override fun destroy() { exitProcess(0) }

    override fun execStream(cmd: String): ParcelFileDescriptor {
        val pipe = ParcelFileDescriptor.createPipe()
        val readSide = pipe[0]
        val writeSide = pipe[1]
        Thread {
            try {
                val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start()
                ParcelFileDescriptor.AutoCloseOutputStream(writeSide).use { out -> p.inputStream.copyTo(out, 64 * 1024) }
                p.waitFor()
            } catch (e: Throwable) {
                try { ParcelFileDescriptor.AutoCloseOutputStream(writeSide).use { it.write(("ERR: " + e.message).toByteArray()) } } catch (_: Throwable) {}
            }
        }.start()
        return readSide
    }
}
