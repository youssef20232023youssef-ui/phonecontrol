package com.phonecontrol.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import com.phonecontrol.Graph
import com.phonecontrol.robot.RobotController
import com.phonecontrol.robot.RobotStateMachine
import com.phonecontrol.robot.RobotWebView
import org.json.JSONObject
import kotlin.math.abs

/**
 * Touchable robot window. Window = robot canvas (+ bubble area while a bubble is visible).
 * Geometry is computed natively in dp and pushed to the WebView stage.
 */
class RobotOverlay(private val ctx: Context, private val wm: WindowManager, private val onMenu: () -> Unit, private val onHistory: () -> Unit) {
    private var web: RobotWebView? = null
    private var holder: FrameLayout? = null
    private var lp: WindowManager.LayoutParams? = null
    var controller: RobotController? = null; private set
    private val density = ctx.resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())

    private var sizeDp = 200f
    private var rx = 0   // robot top-left, screen px
    private var ry = 0
    private var bubbleOn = false
    private var side = "right"
    private var hiddenSide: String? = null
    private var dragging = false

    private var cfgHead = floatArrayOf(316f, 134f)
    private var cfgTip = mapOf("right" to floatArrayOf(833f, 428f), "left" to floatArrayOf(138f, 427f))

    private fun screenW() = ctx.resources.displayMetrics.widthPixels
    private fun screenH() = ctx.resources.displayMetrics.heightPixels

    @SuppressLint("ClickableViewAccessibility")
    fun show(sizeDp: Float) {
        if (holder != null) return
        this.sizeDp = sizeDp
        runCatching {
            val j = JSONObject(ctx.assets.open("robot/bubble_config.json").bufferedReader().use { it.readText() })
            val h = j.getJSONArray("robot_head"); cfgHead = floatArrayOf(h.getDouble(0).toFloat(), h.getDouble(1).toFloat())
            cfgTip = mapOf(
                "right" to j.getJSONObject("right").getJSONArray("tail_tip").let { floatArrayOf(it.getDouble(0).toFloat(), it.getDouble(1).toFloat()) },
                "left" to j.getJSONObject("left").getJSONArray("tail_tip").let { floatArrayOf(it.getDouble(0).toFloat(), it.getDouble(1).toFloat()) })
        }
        val s = Graph.settings.state.value
        val w = RobotWebView(ctx, "robot")
        web = w
        val fl = FrameLayout(ctx)
        fl.addView(w.view, FrameLayout.LayoutParams(-1, -1))
        holder = fl
        rx = if (s.robotX >= 0) s.robotX else screenW() - (sizeDp * density).toInt() - (8 * density).toInt()
        ry = if (s.robotY >= 0) s.robotY else (screenH() * 0.55f).toInt()
        val params = WindowManager.LayoutParams(
            (sizeDp * density).toInt(), (sizeDp * density).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        lp = params
        wm.addView(fl, params)
        controller = RobotController(Graph.scope, w, RobotStateMachine(ctx), true, { side }) { on -> main.post { bubbleOn = on; relayout() } }
        w.onReady = { relayout() }
        setupTouch(w)
        relayout()
    }

    fun hide() {
        controller?.stop(); controller = null
        web?.destroy(); web = null
        holder?.let { runCatching { wm.removeView(it) } }
        holder = null; lp = null
    }

    fun setSizeDp(dp: Float) { sizeDp = dp; relayout() }
    fun setCaptureHidden(h: Boolean) { holder?.visibility = if (h) android.view.View.INVISIBLE else android.view.View.VISIBLE }
    fun setVisible(v: Boolean) { holder?.visibility = if (v) android.view.View.VISIBLE else android.view.View.GONE }
    fun robotCenter(): Pair<Float, Float> = Pair(rx + sizeDp * density / 2, ry + sizeDp * density / 2)

    private fun relayout() {
        val params = lp ?: return
        val holderV = holder ?: return
        val d = density
        val r = sizeDp                     // robot size, dp
        val s = r / 640f
        side = if (rx + r * d / 2 > screenW() / 2f) "right" else "left"
        // robot rect relative to its own origin = (0,0,r,r)
        var left = 0f; var top = 0f; var right = r; var bottom = r
        var bx = 0f; var by = 0f; val bs = s * 0.8f
        if (bubbleOn) {
            val tip = cfgTip[side]!!
            val tx = cfgHead[0] * s; val ty = cfgHead[1] * s - 6f
            bx = tx - tip[0] * bs; by = ty - tip[1] * bs
            left = minOf(0f, bx); top = minOf(0f, by); right = maxOf(r, bx + 960 * bs); bottom = maxOf(r, by + 480 * bs)
        }
        val wpx = ((right - left) * d).toInt(); val hpx = ((bottom - top) * d).toInt()
        var wx = rx + (left * d).toInt(); var wy = ry + (top * d).toInt()
        // keep the whole window on screen (robot moves with it only while the bubble is shown)
        val dx = (0 - wx).coerceAtLeast(0) + minOf(0, screenW() - (wx + wpx))
        val dy = (0 - wy).coerceAtLeast(0) + minOf(0, screenH() - (wy + hpx))
        wx += dx; wy += dy
        params.x = wx; params.y = wy; params.width = wpx; params.height = hpx
        runCatching { wm.updateViewLayout(holderV, params) }
        val j = JSONObject()
            .put("robot", JSONObject().put("x", -left).put("y", -top).put("size", r))
            .put("bubble", JSONObject().put("x", bx - left).put("y", by - top).put("scale", bs))
            .put("side", side)
        web?.layout(j)
        robotRect.set(((-left) * d).toInt(), ((-top) * d).toInt(), ((-left + r) * d).toInt(), ((-top + r) * d).toInt())
        windowOrigin = Pair(wx, wy)
    }

    private val robotRect = Rect()
    private var windowOrigin = Pair(0, 0)

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouch(w: RobotWebView) {
        val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        val longMs = ViewConfiguration.getLongPressTimeout().toLong()
        var downX = 0f; var downY = 0f; var startRx = 0; var startRy = 0
        var long = false; var moved = false; var onRobot = true
        val longRun = Runnable { long = true; if (!moved) onMenu() }
        w.view.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY; startRx = rx; startRy = ry
                    long = false; moved = false
                    onRobot = robotRect.contains(ev.x.toInt(), ev.y.toInt())
                    main.postDelayed(longRun, longMs)
                    controller?.touch()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX; val dy = ev.rawY - downY
                    if (!moved && onRobot && (abs(dx) > slop || abs(dy) > slop)) {
                        moved = true; main.removeCallbacks(longRun)
                        dragging = true
                        if (hiddenSide != null) hiddenSide = null
                        controller?.request("dragging", then = null, fx = "dragging_trail", fxMs = 60_000)
                    }
                    if (moved) {
                        rx = (startRx + dx).toInt().coerceIn(-(sizeDp * density * 0.3f).toInt(), screenW() - (sizeDp * density * 0.7f).toInt())
                        ry = (startRy + dy).toInt().coerceIn(0, screenH() - (sizeDp * density * 0.5f).toInt())
                        relayout()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(longRun)
                    if (moved) {
                        dragging = false
                        snapToEdge()
                        controller?.request("idle", then = null)
                    } else if (!long && ev.actionMasked == MotionEvent.ACTION_UP) {
                        if (hiddenSide != null) reveal()
                        else if (onRobot) controller?.replay() else onHistory()
                    }
                }
            }
            true
        }
    }

    /** Snap to nearest horizontal edge; if the user dragged mostly off-screen, hide on that edge. */
    private fun snapToEdge() {
        val r = (sizeDp * density).toInt()
        val margin = (6 * density).toInt()
        val center = rx + r / 2
        val toLeft = center < screenW() / 2
        val targetX = if (toLeft) margin else screenW() - r - margin
        val offscreen = rx < -r * 0.15f || rx > screenW() - r * 0.85f
        rx = targetX
        relayout()
        Graph.settings.setRobotPos(rx, ry)
        if (offscreen) hideOnEdge(toLeft)
    }

    private fun hideOnEdge(left: Boolean) {
        hiddenSide = if (left) "left" else "right"
        controller?.request(if (left) "hiding_left" else "hiding_right", then = null, fx = "reveal_burst", fxMs = 800)
    }

    private fun reveal() {
        val sd = hiddenSide ?: return
        hiddenSide = null
        controller?.request(if (sd == "left") "revealing_left" else "revealing_right", then = "idle", fx = "reveal_burst", fxMs = 1200)
    }
}
