package com.phonecontrol.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import com.phonecontrol.robot.RobotWebView
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONObject
import kotlin.math.hypot

enum class CursorKind { MOUSE, HAND, KEYBOARD }

/** Draws the supplied cursor PNGs; hotspot (arrow tip / fingertip) lands exactly on the target coordinate. */
class CursorView(ctx: Context) : View(ctx) {
    private class Cur(val bmp: Bitmap, val hx: Float, val hy: Float)
    private val cur = HashMap<CursorKind, Cur>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    var px = -1000f; var py = -1000f
    var kind = CursorKind.MOUSE
    var sizePx = 160f
    var pressScale = 1f
    var glow = 0f
    var shown = 0f

    init {
        val cfg = JSONObject(ctx.assets.open("cursors/cursor_config.json").bufferedReader().use { it.readText() })
        for ((k, key) in listOf(CursorKind.MOUSE to "mouse", CursorKind.HAND to "hand", CursorKind.KEYBOARD to "keyboard")) {
            val o = cfg.getJSONObject(key)
            val b = ctx.assets.open("cursors/" + o.getString("file")).use { BitmapFactory.decodeStream(it) }
            cur[k] = Cur(b, o.getDouble("hotspot_x").toFloat(), o.getDouble("hotspot_y").toFloat())
        }
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    override fun onDraw(c: Canvas) {
        if (shown <= 0.01f) return
        val cu = cur[kind] ?: return
        val scale = sizePx / maxOf(cu.bmp.width, cu.bmp.height) * pressScale
        val w = cu.bmp.width * scale; val h = cu.bmp.height * scale
        val left = px - cu.hx * w; val top = py - cu.hy * h
        if (glow > 0.01f) {
            val r = maxOf(w, h) * 0.8f   // glow ≈ 1.6x the cursor
            val cx = left + w / 2; val cy = top + h / 2
            glowPaint.shader = RadialGradient(cx, cy, r, intArrayOf(Color.argb((150 * glow * shown).toInt(), 255, 255, 255), Color.argb(0, 255, 255, 255)), null, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r, glowPaint)
        }
        paint.alpha = (255 * shown).toInt()
        c.drawBitmap(cu.bmp, null, RectF(left, top, left + w, top + h), paint)
    }
}

class MouseOverlay(private val ctx: Context, private val wm: WindowManager) {
    private var root: FrameLayout? = null
    private var cursor: CursorView? = null
    private var fxWeb: RobotWebView? = null
    private var fxReady = false
    private var mover: ValueAnimator? = null
    private var hideRunnable: Runnable? = null
    private val density = ctx.resources.displayMetrics.density
    var speed = 1f

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (root != null) return
        val fl = FrameLayout(ctx)
        val cv = CursorView(ctx)
        fl.addView(cv, FrameLayout.LayoutParams(-1, -1))
        val fx = RobotWebView(ctx, "fx")
        fx.onReady = { fxReady = true }
        val sz = (220 * density).toInt()
        fl.addView(fx.view, FrameLayout.LayoutParams(sz, sz).also { it.leftMargin = -10000 })
        val lp = WindowManager.LayoutParams(
            -1, -1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        wm.addView(fl, lp)
        root = fl; cursor = cv; fxWeb = fx
        val dm = ctx.resources.displayMetrics
        cv.px = dm.widthPixels / 2f; cv.py = dm.heightPixels / 2f
    }

    fun hide() {
        mover?.cancel()
        fxWeb?.destroy(); fxWeb = null; fxReady = false
        root?.let { runCatching { wm.removeView(it) } }
        root = null; cursor = null
    }

    fun setSizeDp(dp: Float) { cursor?.let { it.sizePx = dp * density; it.invalidate() } }
    fun setKind(k: CursorKind) { cursor?.let { it.kind = k; it.invalidate() } }
    fun setCaptureHidden(h: Boolean) { root?.visibility = if (h) View.INVISIBLE else View.VISIBLE }

    private fun fadeIn() {
        val c = cursor ?: return
        hideRunnable?.let { c.removeCallbacks(it) }
        if (c.shown < 1f) ValueAnimator.ofFloat(c.shown, 1f).apply { duration = 160; addUpdateListener { c.shown = it.animatedValue as Float; c.invalidate() }; start() }
        val r = Runnable {
            ValueAnimator.ofFloat(c.shown, 0f).apply { duration = 500; addUpdateListener { c.shown = it.animatedValue as Float; c.invalidate() }; start() }
        }
        hideRunnable = r
        c.postDelayed(r, 6000)   // auto-hide after idle
    }

    /** Smoothly glide the hotspot to (x,y). Completes when it arrives. */
    fun moveTo(x: Float, y: Float, kind: CursorKind = CursorKind.MOUSE): CompletableDeferred<Unit> {
        val done = CompletableDeferred<Unit>()
        val c = cursor
        if (c == null) { done.complete(Unit); return done }
        c.kind = kind; fadeIn()
        mover?.cancel()
        val sx = c.px; val sy = c.py
        val dist = hypot(x - sx, y - sy)
        val dur = ((140 + dist / density * 1.6f) / speed.coerceIn(0.3f, 4f)).toLong().coerceIn(120, 1400)
        mover = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = dur; interpolator = DecelerateInterpolator(1.4f)
            addUpdateListener {
                val t = it.animatedValue as Float
                c.px = sx + (x - sx) * t; c.py = sy + (y - sy) * t
                c.glow = if (t < 1f) 1f else 0f   // glow only while moving
                c.invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { c.glow = 0f; c.invalidate(); done.complete(Unit) }
                override fun onAnimationCancel(a: android.animation.Animator) { done.complete(Unit) }
            })
            start()
        }
        return done
    }

    /** Hand cursor "press" squash + energy ripple at the contact point. */
    fun press(x: Float, y: Float) {
        val c = cursor ?: return
        c.kind = CursorKind.HAND; c.invalidate()
        ValueAnimator.ofFloat(1f, 0.82f, 1f).apply {
            duration = 260; addUpdateListener { c.pressScale = it.animatedValue as Float; c.invalidate() }; start()
        }
        ripple(x, y)
    }

    fun ripple(x: Float, y: Float) {
        val fx = fxWeb ?: return
        if (!fxReady) return
        val sz = (220 * density)
        fx.view.post {
            (fx.view.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.leftMargin = (x - sz / 2).toInt(); lp.topMargin = (y - sz / 2).toInt(); fx.view.layoutParams = lp
            }
            fx.layout(JSONObject().put("robot", JSONObject().put("x", 0).put("y", 0).put("size", 220)))
            fx.fx("energy_ripple", 900, 110.0, 110.0, 220.0)
        }
    }

    fun flash() {   // screenshot feedback: a quick light flash on the whole screen
        val r = root ?: return
        val v = View(ctx).apply { setBackgroundColor(Color.WHITE); alpha = 0f }
        r.addView(v, FrameLayout.LayoutParams(-1, -1))
        v.animate().alpha(0.35f).setDuration(70).withEndAction { v.animate().alpha(0f).setDuration(160).withEndAction { r.removeView(v) }.start() }.start()
    }

    val position: PointF get() = cursor?.let { PointF(it.px, it.py) } ?: PointF(0f, 0f)
}
