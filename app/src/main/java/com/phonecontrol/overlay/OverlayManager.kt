package com.phonecontrol.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import com.phonecontrol.Graph
import com.phonecontrol.R
import com.phonecontrol.data.L
import com.phonecontrol.robot.RobotController
import kotlinx.coroutines.*

enum class Choice { ALLOW_ONCE, ALLOW_ALWAYS, DENY, DENY_ALWAYS, TIMEOUT }

class OverlayManager(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mouse = MouseOverlay(ctx, wm)
    private val robotOverlay = RobotOverlay(ctx, wm, { showRobotMenu() }, { showHistory() })
    @Volatile var active = false; private set
    val robot: RobotController? get() = robotOverlay.controller

    private fun dp(v: Float) = (v * ctx.resources.displayMetrics.density).toInt()

    fun start() {
        main.post {
            if (active) return@post
            active = true
            val s = Graph.settings.state.value
            mouse.speed = s.mouseSpeed
            mouse.show(); mouse.setSizeDp(s.mouseSizeDp)
            robotOverlay.show(s.robotSizeDp)
            robotOverlay.setVisible(s.robotVisible)
        }
    }

    fun stop() {
        main.post {
            active = false
            dialogRoot?.let { runCatching { wm.removeView(it) } }; dialogRoot = null
            mouse.hide(); robotOverlay.hide()
        }
    }

    fun applySettings() {
        main.post {
            if (!active) return@post
            val s = Graph.settings.state.value
            mouse.speed = s.mouseSpeed
            mouse.setSizeDp(s.mouseSizeDp); robotOverlay.setSizeDp(s.robotSizeDp); robotOverlay.setVisible(s.robotVisible)
        }
    }

    /** Hide the robot + mouse while a screenshot is taken, so the AI never sees its own overlay. */
    suspend fun <T> withCaptureHidden(block: suspend () -> T): T {
        withContext(Dispatchers.Main) { mouse.setCaptureHidden(true); robotOverlay.setCaptureHidden(true); dialogRoot?.visibility = View.INVISIBLE }
        delay(90)
        try { return block() } finally {
            withContext(Dispatchers.Main) {
                mouse.setCaptureHidden(false); robotOverlay.setCaptureHidden(!Graph.settings.state.value.robotVisible); dialogRoot?.visibility = View.VISIBLE
            }
        }
    }

    suspend fun moveMouse(x: Float, y: Float, kind: CursorKind = CursorKind.MOUSE) {
        if (!active) return
        val d = withContext(Dispatchers.Main) { mouse.moveTo(x, y, kind) }
        withTimeoutOrNull(2000) { d.await() }
    }
    fun setCursor(k: CursorKind) { main.post { mouse.setKind(k) } }
    fun press(x: Float, y: Float) { main.post { mouse.press(x, y) } }
    fun flash() { main.post { mouse.flash() } }

    // ---------- permission / info dialogs ----------
    private var dialogRoot: View? = null

    private fun card(rtl: Boolean): LinearLayout {
        val c = LinearLayout(ctx)
        c.orientation = LinearLayout.VERTICAL
        c.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        c.background = GradientDrawable().apply { setColor(Color.parseColor("#2C2F3E")); cornerRadius = dp(18f).toFloat(); setStroke(dp(2f), Color.parseColor("#2FD5FD")) }
        c.setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        return c
    }

    private fun btn(text: String, color: String, onClick: () -> Unit): Button = Button(ctx).apply {
        this.text = text; isAllCaps = false; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        background = GradientDrawable().apply { setColor(Color.parseColor(color)); cornerRadius = dp(12f).toFloat() }
        setOnClickListener { onClick() }
    }

    private fun tv(text: String, sp: Float, color: String, bold: Boolean = false): TextView = TextView(ctx).apply {
        this.text = text; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(Color.parseColor(color))
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun addDialog(v: View) {
        dialogRoot?.let { runCatching { wm.removeView(it) } }
        val lp = WindowManager.LayoutParams(
            (ctx.resources.displayMetrics.widthPixels * 0.94f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        lp.y = dp(28f)
        wm.addView(v, lp)
        dialogRoot = v
    }

    private fun closeDialog(v: View) { main.post { runCatching { wm.removeView(v) }; if (dialogRoot === v) dialogRoot = null } }

    /** 4-button permission dialog above everything; auto-denies after [timeoutSec]. */
    suspend fun ask(title: String, body: String, from: String, timeoutSec: Int = 30, firstContact: Boolean = false): Choice {
        val result = CompletableDeferred<Choice>()
        withContext(Dispatchers.Main) {
            val rtl = L.isRtl(ctx)
            val c = card(rtl)
            c.addView(tv(title, 16f, "#FFFFFF", true))
            if (from.isNotBlank()) c.addView(tv(from, 12f, "#9AA3B2"))
            c.addView(tv(body, 14f, "#E6F7FF").apply { setPadding(0, dp(8f), 0, dp(8f)); maxLines = 6; ellipsize = TextUtils.TruncateAt.END })
            val timer = tv("", 11f, "#9AA3B2")
            c.addView(timer)
            fun done(ch: Choice) { if (result.complete(ch)) closeDialog(c) }
            val grid = GridLayout(ctx).apply { columnCount = 2 }
            fun add(b: Button) {
                grid.addView(b, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                    width = 0; setMargins(dp(3f), dp(3f), dp(3f), dp(3f))
                })
            }
            add(btn(L.s(ctx, R.string.dlg_allow_once), "#0F8FB0") { done(Choice.ALLOW_ONCE) })
            add(btn(L.s(ctx, if (firstContact) R.string.dlg_allow_always_client else R.string.dlg_allow_always), "#1F9D55") { done(Choice.ALLOW_ALWAYS) })
            add(btn(L.s(ctx, R.string.dlg_deny), "#8A4B00") { done(Choice.DENY) })
            add(btn(L.s(ctx, R.string.dlg_deny_always), "#A12A2A") { done(Choice.DENY_ALWAYS) })
            c.addView(grid)
            addDialog(c)
            var left = timeoutSec
            val tick = object : Runnable {
                override fun run() {
                    if (result.isCompleted) return
                    timer.text = L.s(ctx, R.string.dlg_timeout, left)
                    if (left-- <= 0) done(Choice.TIMEOUT) else main.postDelayed(this, 1000)
                }
            }
            main.post(tick)
        }
        robot?.request("thinking", then = null, fx = "cyan_glow", fxMs = 2500)
        return result.await()
    }

    fun showText(title: String, text: String) {
        main.post {
            val rtl = L.isRtl(ctx)
            val c = card(rtl)
            c.addView(tv(title, 16f, "#FFFFFF", true))
            val sv = ScrollView(ctx)
            sv.addView(tv(text, 12f, "#E6F7FF").apply { setPadding(0, dp(8f), 0, dp(8f)); setTextIsSelectable(false) })
            c.addView(sv, LinearLayout.LayoutParams(-1, (ctx.resources.displayMetrics.heightPixels * 0.45f).toInt()))
            c.addView(btn(L.s(ctx, R.string.close), "#0F8FB0") { closeDialog(c) })
            addDialog(c)
        }
    }

    fun showHistory() {
        val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
        val lines = Graph.log.entries.value.takeLast(50).reversed().joinToString("\n") {
            (if (it.ok) "✔ " else "✖ ") + fmt.format(java.util.Date(it.ts)) + "  " + it.client + " · " + it.summary
        }
        showText(L.s(ctx, R.string.history_title), lines.ifBlank { "—" })
    }

    private fun showRobotMenu() {
        main.post {
            val rtl = L.isRtl(ctx)
            val c = card(rtl)
            c.addView(tv(L.s(ctx, R.string.app_name), 16f, "#FFFFFF", true))
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8f), 0, 0) }
            fun item(t: String, color: String, f: () -> Unit) = row.addView(btn(t, color) { closeDialog(c); f() }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(3f), 0, dp(3f)) })
            item(L.s(ctx, R.string.menu_stop), "#A12A2A") { com.phonecontrol.service.McpForegroundService.stop(ctx) }
            item(L.s(ctx, R.string.menu_hide), "#0F8FB0") { Graph.settings.setRobotVisible(false); robotOverlay.setVisible(false) }
            item(L.s(ctx, R.string.menu_open_app), "#2C6B7A") {
                ctx.startActivity(android.content.Intent(ctx, com.phonecontrol.ui.MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            item(L.s(ctx, R.string.close), "#444A5E") { }
            c.addView(row)
            addDialog(c)
        }
    }
}
