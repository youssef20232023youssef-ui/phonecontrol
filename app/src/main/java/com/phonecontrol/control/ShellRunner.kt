package com.phonecontrol.control

class ControlException(msg: String) : Exception(msg)

/** A shell with uid=shell reached either through Shizuku or through the built-in Wireless-Debugging ADB client. */
interface ShellRunner {
    val name: String
    suspend fun ready(): Boolean
    /** Runs [cmd] (merged stdout/stderr) and returns the raw bytes. */
    suspend fun execBytes(cmd: String, timeoutMs: Long = 20_000): ByteArray
}

suspend fun ShellRunner.exec(cmd: String, timeoutMs: Long = 20_000): String =
    String(execBytes(cmd, timeoutMs), Charsets.UTF_8).trim()
