package com.phonecontrol.control

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import kotlinx.coroutines.CompletableDeferred

/** Transparent, momentary activity: Android 10+ only lets the focused app read the clipboard. */
class ClipboardActivity : Activity() {
    companion object { @Volatile var pending: CompletableDeferred<String?>? = null }
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); overridePendingTransition(0, 0) }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !done) {
            done = true
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val t = try { cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString() } catch (_: Exception) { null }
            pending?.complete(t)
            finish(); overridePendingTransition(0, 0)
        }
    }
}
