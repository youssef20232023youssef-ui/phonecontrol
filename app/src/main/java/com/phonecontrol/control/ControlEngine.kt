package com.phonecontrol.control

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.DisplayMetrics
import android.util.Xml
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import com.phonecontrol.Graph
import com.phonecontrol.overlay.CursorKind
import com.phonecontrol.service.PhoneAccessibilityService
import com.phonecontrol.service.PhoneNotificationListener
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import kotlin.math.abs

data class UiNode(
    val id: Int, val cls: String, val text: String, val desc: String, val resId: String, val pkg: String,
    val bounds: Rect, val clickable: Boolean, val scrollable: Boolean, val editable: Boolean,
    val password: Boolean, val enabled: Boolean, val checked: Boolean?, val depth: Int,
) {
    val label: String get() = text.ifBlank { desc }.ifBlank { resId.substringAfterLast('/') }
    val cx: Int get() = bounds.centerX()
    val cy: Int get() = bounds.centerY()
}

data class Shot(val jpeg: ByteArray, val w: Int, val h: Int, val origW: Int, val origH: Int)

class ControlEngine(private val ctx: Context) {
    @Volatile var lastTree: List<UiNode> = emptyList()
    private val a11y get() = PhoneAccessibilityService.instance
    private val overlay get() = Graph.overlay

    // ---------- backends ----------
    /** Shell backend for the selected access mode (null → Accessibility-only operation). */
    suspend fun shell(): ShellRunner? {
        return when (Graph.settings.state.value.accessMode) {
            "shizuku" -> ShizukuShell.takeIf { it.ready() }
            "adb" -> AdbShell.takeIf { it.ready() }
            else -> null
        }
    }

    suspend fun backendName(): String = shell()?.name?.let { it + (if (a11y != null) " + Accessibility" else "") } ?: if (a11y != null) "Accessibility" else "none"

    private suspend fun requireAny(): ShellRunner? {
        val sh = shell()
        if (sh == null && a11y == null)
            throw ControlException("No control backend is ready. Ask the user to finish setup in the Phone Control app (Shizuku, Wireless debugging, or the Accessibility service).")
        return sh
    }

    // ---------- screen ----------
    fun screenSize(): Pair<Int, Int> {
        val dm = DisplayMetrics()
        val d = (ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).getDisplay(Display.DEFAULT_DISPLAY)
        @Suppress("DEPRECATION") d.getRealMetrics(dm)
        return dm.widthPixels to dm.heightPixels
    }

    private fun clampX(x: Int) = x.coerceIn(0, screenSize().first - 1)
    private fun clampY(y: Int) = y.coerceIn(0, screenSize().second - 1)

    // ---------- pointer actions ----------
    suspend fun tap(x0: Int, y0: Int) {
        val sh = requireAny(); val x = clampX(x0); val y = clampY(y0)
        overlay.moveMouse(x.toFloat(), y.toFloat(), CursorKind.MOUSE)
        overlay.press(x.toFloat(), y.toFloat()); delay(130)
        if (sh != null) sh.exec("input tap $x $y") else if (a11y?.tap(x.toFloat(), y.toFloat()) != true) throw ControlException("Tap gesture was cancelled by the system.")
        delay(70); overlay.setCursor(CursorKind.MOUSE)
    }

    suspend fun doubleTap(x0: Int, y0: Int) {
        val sh = requireAny(); val x = clampX(x0); val y = clampY(y0)
        overlay.moveMouse(x.toFloat(), y.toFloat()); overlay.press(x.toFloat(), y.toFloat()); delay(120)
        if (sh != null) sh.exec("input tap $x $y; sleep 0.08; input tap $x $y") else { a11y?.tap(x.toFloat(), y.toFloat()); delay(80); a11y?.tap(x.toFloat(), y.toFloat()) }
        overlay.setCursor(CursorKind.MOUSE)
    }

    suspend fun longPress(x0: Int, y0: Int, ms: Int) {
        val sh = requireAny(); val x = clampX(x0); val y = clampY(y0)
        overlay.moveMouse(x.toFloat(), y.toFloat()); overlay.press(x.toFloat(), y.toFloat()); delay(120)
        if (sh != null) sh.exec("input swipe $x $y $x $y $ms", ms + 10_000L) else a11y?.swipe(x.toFloat(), y.toFloat(), x.toFloat(), y.toFloat(), ms.toLong())
        overlay.setCursor(CursorKind.MOUSE)
    }

    suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, ms: Int) {
        val sh = requireAny()
        val ax = clampX(x1); val ay = clampY(y1); val bx = clampX(x2); val by = clampY(y2)
        overlay.moveMouse(ax.toFloat(), ay.toFloat(), CursorKind.MOUSE)
        coroutineScope {
            launch { overlay.moveMouse(bx.toFloat(), by.toFloat(), CursorKind.MOUSE) }
            if (sh != null) sh.exec("input swipe $ax $ay $bx $by $ms", ms + 10_000L)
            else if (a11y?.swipe(ax.toFloat(), ay.toFloat(), bx.toFloat(), by.toFloat(), ms.toLong()) != true) throw ControlException("Swipe gesture was cancelled by the system.")
        }
    }

    suspend fun scroll(direction: String, amount: Double) {
        val (w, h) = screenSize()
        val cx = w / 2; val cy = h / 2
        val dist = (if (direction == "up" || direction == "down") h else w) * amount.coerceIn(0.1, 0.9)
        val half = (dist / 2).toInt()
        // "down" = reveal content further down => finger moves up
        when (direction) {
            "down" -> swipe(cx, cy + half, cx, cy - half, 350)
            "up" -> swipe(cx, cy - half, cx, cy + half, 350)
            "right" -> swipe(cx + half, cy, cx - half, cy, 350)
            "left" -> swipe(cx - half, cy, cx + half, cy, 350)
            else -> throw ControlException("direction must be up, down, left or right")
        }
    }

    // ---------- keys ----------
    private val keyCodes = mapOf(
        "back" to 4, "home" to 3, "recents" to 187, "enter" to 66, "delete" to 67, "backspace" to 67, "forward_delete" to 112,
        "tab" to 61, "space" to 62, "escape" to 111, "menu" to 82, "search" to 84, "volume_up" to 24, "volume_down" to 25, "mute" to 164,
        "power" to 26, "paste" to 279, "copy" to 278, "cut" to 277, "dpad_up" to 19, "dpad_down" to 20, "dpad_left" to 21, "dpad_right" to 22,
        "dpad_center" to 23, "move_home" to 122, "move_end" to 123, "brightness_up" to 221, "brightness_down" to 220,
        "play_pause" to 85, "next_track" to 87, "previous_track" to 88, "camera" to 27, "wakeup" to 224, "sleep" to 223,
    )
    val keyNames: List<String> get() = keyCodes.keys.toList() + listOf("select_all", "notifications", "quick_settings", "lock_screen", "power_dialog", "screenshot")

    suspend fun pressKey(name: String) {
        val sh = requireAny()
        val k = name.lowercase()
        val a = a11y
        val global = mapOf("back" to AccessibilityService.GLOBAL_ACTION_BACK, "home" to AccessibilityService.GLOBAL_ACTION_HOME,
            "recents" to AccessibilityService.GLOBAL_ACTION_RECENTS, "notifications" to AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS,
            "quick_settings" to AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, "power_dialog" to AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
        overlay.setCursor(CursorKind.HAND)
        try {
            when {
                k in global && a != null -> { if (!a.global(global.getValue(k))) throw ControlException("System refused action $k") }
                k == "lock_screen" && a != null && Build.VERSION.SDK_INT >= 28 -> a.global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
                k == "screenshot" && a != null && Build.VERSION.SDK_INT >= 28 -> a.global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
                k == "select_all" -> {
                    val n = a?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    if (n != null) { val b = android.os.Bundle(); b.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                        b.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, n.text?.length ?: 0); n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, b) }
                    else if (sh != null) sh.exec("input keycombination 113 29")
                    else throw ControlException("select_all needs a focused text field (Accessibility) or a shell backend.")
                }
                sh != null && keyCodes.containsKey(k) -> sh.exec("input keyevent ${keyCodes.getValue(k)}")
                keyCodes.containsKey(k) || k in global || k in setOf("lock_screen", "screenshot") -> throw ControlException("Key '$k' needs Shizuku or Wireless debugging (or a newer Android for Accessibility).")
                else -> throw ControlException("Unknown key '$name'. Known: ${keyNames.joinToString()}")
            }
        } finally { delay(60); overlay.setCursor(CursorKind.MOUSE) }
    }

    // ---------- clipboard & text ----------
    private val cm get() = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    fun setClipboard(text: String) { cm.setPrimaryClip(ClipData.newPlainText("pc", text)) }

    suspend fun getClipboard(): String? {
        val direct = try { cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString() } catch (_: Exception) { null }
        if (!direct.isNullOrEmpty()) return direct
        val d = CompletableDeferred<String?>()
        ClipboardActivity.pending = d
        try {
            ctx.startActivity(Intent(ctx, ClipboardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
            return withTimeoutOrNull(2500) { d.await() }
        } catch (_: Exception) { return null } finally { ClipboardActivity.pending = null }
    }

    private fun focusedInput(): AccessibilityNodeInfo? = a11y?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)

    suspend fun pasteNow(): Boolean {
        val n = focusedInput()
        if (n != null && n.performAction(AccessibilityNodeInfo.ACTION_PASTE)) return true
        val sh = shell() ?: return false
        sh.exec("input keyevent 279"); return true
    }

    suspend fun copyNow(): Boolean {
        val n = focusedInput()
        if (n != null && n.performAction(AccessibilityNodeInfo.ACTION_COPY)) return true
        val sh = shell() ?: return false
        sh.exec("input keyevent 278"); return true
    }

    /** Unicode-safe typing: clipboard + paste (primary), then SET_TEXT / `input text` fallbacks. Returns how it was typed. */
    suspend fun typeText(text: String, clearFirst: Boolean, submit: Boolean): String {
        val sh = requireAny()
        overlay.setCursor(CursorKind.KEYBOARD)
        try {
            if (clearFirst) {
                val n = focusedInput()
                if (n != null) { val b = android.os.Bundle(); b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, ""); n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b) }
                else if (sh != null) { sh.exec("input keycombination 113 29; input keyevent 67") }
                delay(60)
            }
            var how = "paste"
            setClipboard(text)
            delay(60)
            var ok = pasteNow()
            if (!ok) {
                val n = focusedInput()
                if (n != null) {
                    val b = android.os.Bundle()
                    val old = if (clearFirst) "" else (n.text?.toString() ?: "")
                    b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, old + text)
                    ok = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b); how = "set_text"
                }
            }
            if (!ok && sh != null && text.all { it.code in 32..126 }) {
                sh.exec("input text " + escapeInput(text)); ok = true; how = "input_text"
            }
            if (!ok) throw ControlException("Could not type: no focused editable field was found and no shell backend is available. Tap the field first.")
            delay(80)
            if (submit) {
                val n = focusedInput()
                if (Build.VERSION.SDK_INT >= 30 && n != null && n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) { }
                else if (sh != null) sh.exec("input keyevent 66")
            }
            return how
        } finally { overlay.setCursor(CursorKind.MOUSE) }
    }

    private fun escapeInput(s: String): String {
        val sb = StringBuilder()
        for (c in s) when {
            c == ' ' -> sb.append("%s")
            c.isLetterOrDigit() -> sb.append(c)
            else -> sb.append('\\').append(c)
        }
        return "'" + sb.toString().replace("'", "'\\''") + "'"
    }

    // ---------- screenshot ----------
    suspend fun screenshot(maxWidth: Int, quality: Int = 70): Shot {
        val sh = requireAny()
        overlay.flash()
        val bmp: Bitmap = overlay.withCaptureHidden {
            var b: Bitmap? = null
            if (sh != null) {
                val bytes = sh.execBytes("screencap -p", 25_000)
                if (bytes.size > 8 && bytes[1].toInt() == 'P'.code) b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
            if (b == null) b = a11y?.screenshot()
            b ?: throw ControlException("Screenshot failed (secure window, locked screen, or Android < 11 without Shizuku/ADB).")
        }
        val ow = bmp.width; val oh = bmp.height
        val mw = maxWidth.coerceIn(200, 2000)
        val out = if (ow > mw) Bitmap.createScaledBitmap(bmp, mw, (oh.toFloat() * mw / ow).toInt(), true) else bmp
        val bos = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, quality, bos)
        return Shot(bos.toByteArray(), out.width, out.height, ow, oh)
    }

    // ---------- UI tree ----------
    suspend fun uiTree(maxNodes: Int = 250): List<UiNode> {
        val root = a11y?.rootInActiveWindow
        val list = if (root != null) fromAccessibility(root, maxNodes) else fromUiAutomator(maxNodes)
        lastTree = list
        return list
    }

    private fun fromAccessibility(root: AccessibilityNodeInfo, max: Int): List<UiNode> {
        val out = ArrayList<UiNode>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || out.size >= max) return
            if (n.isVisibleToUser) {
                val r = Rect(); n.getBoundsInScreen(r)
                val txt = if (n.isPassword) (if (n.text.isNullOrEmpty()) "" else "•••") else (n.text?.toString() ?: "")
                val desc = n.contentDescription?.toString() ?: ""
                val rid = n.viewIdResourceName ?: ""
                val interesting = txt.isNotBlank() || desc.isNotBlank() || n.isClickable || n.isScrollable || n.isEditable || rid.isNotBlank()
                if (interesting && r.width() > 0 && r.height() > 0) {
                    out.add(UiNode(out.size + 1, (n.className?.toString() ?: "").substringAfterLast('.'), txt.take(120), desc.take(120), rid,
                        n.packageName?.toString() ?: "", r, n.isClickable, n.isScrollable, n.isEditable, n.isPassword, n.isEnabled,
                        if (n.isCheckable) n.isChecked else null, depth))
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        return out
    }

    private suspend fun fromUiAutomator(max: Int): List<UiNode> {
        val sh = shell() ?: throw ControlException("UI tree needs the Accessibility service or a shell backend (Shizuku / Wireless debugging).")
        val raw = sh.exec("uiautomator dump /dev/stdout", 25_000)
        val s = raw.indexOf("<?xml"); val e = raw.indexOf("</hierarchy>")
        if (s < 0 || e < 0) throw ControlException("uiautomator dump failed: ${raw.take(120)}")
        val xml = raw.substring(s, e + 12)
        val p = Xml.newPullParser(); p.setInput(xml.reader())
        val out = ArrayList<UiNode>(); var depth = 0
        val re = Regex("\\[(\\d+),(\\d+)]\\[(\\d+),(\\d+)]")
        while (p.next() != XmlPullParser.END_DOCUMENT && out.size < max) {
            if (p.eventType == XmlPullParser.START_TAG && p.name == "node") {
                depth++
                val m = re.find(p.getAttributeValue(null, "bounds") ?: "") ?: continue
                val (l, t, r, b) = m.destructured
                val rect = Rect(l.toInt(), t.toInt(), r.toInt(), b.toInt())
                val txt = p.getAttributeValue(null, "text") ?: ""; val desc = p.getAttributeValue(null, "content-desc") ?: ""
                val rid = p.getAttributeValue(null, "resource-id") ?: ""
                val click = p.getAttributeValue(null, "clickable") == "true"; val scr = p.getAttributeValue(null, "scrollable") == "true"
                val pw = p.getAttributeValue(null, "password") == "true"
                val cls = (p.getAttributeValue(null, "class") ?: "").substringAfterLast('.')
                val edit = cls.contains("EditText")
                if ((txt.isNotBlank() || desc.isNotBlank() || click || scr || edit || rid.isNotBlank()) && rect.width() > 0 && rect.height() > 0)
                    out.add(UiNode(out.size + 1, cls, if (pw) "•••" else txt.take(120), desc.take(120), rid, p.getAttributeValue(null, "package") ?: "", rect, click, scr, edit, pw,
                        p.getAttributeValue(null, "enabled") != "false", null, depth))
            } else if (p.eventType == XmlPullParser.END_TAG && p.name == "node") depth--
        }
        return out
    }

    fun formatTree(nodes: List<UiNode>): String {
        val sb = StringBuilder()
        for (n in nodes) {
            sb.append('[').append(n.id).append("] ").append(n.cls)
            if (n.text.isNotBlank()) sb.append(" \"").append(n.text.replace('\n', ' ')).append('"')
            if (n.desc.isNotBlank()) sb.append(" desc=\"").append(n.desc.replace('\n', ' ')).append('"')
            if (n.resId.isNotBlank()) sb.append(" id=").append(n.resId.substringAfter(":id/"))
            sb.append(" (").append(n.bounds.left).append(',').append(n.bounds.top).append(")-(").append(n.bounds.right).append(',').append(n.bounds.bottom).append(')')
            val fl = ArrayList<String>()
            if (n.clickable) fl.add("click"); if (n.scrollable) fl.add("scroll"); if (n.editable) fl.add("edit")
            if (n.password) fl.add("password"); if (!n.enabled) fl.add("disabled"); if (n.checked == true) fl.add("checked")
            if (fl.isNotEmpty()) sb.append(' ').append(fl.joinToString(",", "{", "}"))
            sb.append('\n')
        }
        return sb.toString()
    }

    /** Smallest clickable-or-labelled element under (x,y) from the last (or a fresh) tree. */
    suspend fun elementAt(x: Int, y: Int): UiNode? {
        val nodes = try { if (a11y != null) uiTree() else lastTree } catch (_: Exception) { lastTree }
        return nodes.filter { it.bounds.contains(x, y) }.minByOrNull { it.bounds.width().toLong() * it.bounds.height() }
    }

    fun nodeById(id: Int): UiNode? = lastTree.firstOrNull { it.id == id }

    // ---------- apps / device ----------
    suspend fun currentApp(): String {
        PhoneAccessibilityService.instance?.rootInActiveWindow?.packageName?.toString()?.let { if (it != ctx.packageName) return it }
        if (PhoneAccessibilityService.currentPackage.isNotBlank()) return PhoneAccessibilityService.currentPackage
        val sh = shell() ?: return "unknown"
        return try {
            val o = sh.exec("dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | head -1")
            Regex("([a-zA-Z0-9_.]+)/").find(o)?.groupValues?.get(1) ?: "unknown"
        } catch (_: Exception) { "unknown" }
    }

    fun appLabel(pkg: String): String = try { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }

    data class AppInfo(val label: String, val pkg: String)

    fun listApps(query: String?): List<AppInfo> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val all = pm.queryIntentActivities(i, 0).map { AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName) }.distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
        val q = query?.trim()?.lowercase().orEmpty()
        return if (q.isEmpty()) all else all.filter { it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q) }
    }

    fun resolveApp(q: String): AppInfo? {
        val apps = listApps(null); val s = q.trim()
        return apps.firstOrNull { it.pkg == s } ?: apps.firstOrNull { it.label.equals(s, true) } ?: apps.firstOrNull { it.label.contains(s, true) }
            ?: apps.firstOrNull { it.pkg.contains(s, true) }
    }

    suspend fun openApp(nameOrPkg: String): AppInfo {
        val app = resolveApp(nameOrPkg) ?: throw ControlException("No installed app matches '$nameOrPkg'. Use list_apps.")
        val intent = ctx.packageManager.getLaunchIntentForPackage(app.pkg) ?: throw ControlException("${app.label} has no launcher activity.")
        try { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)) }
        catch (e: Exception) {
            val sh = shell() ?: throw ControlException("Android blocked the launch: ${e.message}")
            sh.exec("monkey -p ${app.pkg} -c android.intent.category.LAUNCHER 1")
        }
        delay(800)
        return app
    }

    suspend fun closeApp(nameOrPkg: String): AppInfo {
        val app = resolveApp(nameOrPkg) ?: throw ControlException("No installed app matches '$nameOrPkg'.")
        val sh = shell() ?: throw ControlException("close_app needs Shizuku or Wireless debugging.")
        sh.exec("am force-stop ${app.pkg}")
        return app
    }

    fun openUrl(url: String) {
        if (!Regex("^(https?|tel|mailto|geo|market):", RegexOption.IGNORE_CASE).containsMatchIn(url)) throw ControlException("Only http(s), tel, mailto, geo and market URLs are allowed.")
        ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun notifications(limit: Int): JSONArray {
        val l = PhoneNotificationListener.instance ?: throw ControlException("Notification access is not granted (user can enable it in the Phone Control app).")
        val arr = JSONArray()
        l.activeNotifications.sortedByDescending { it.postTime }.take(limit).forEach {
            val e = it.notification.extras
            arr.put(JSONObject().put("app", appLabel(it.packageName)).put("package", it.packageName)
                .put("title", e.getCharSequence("android.title")?.toString() ?: "").put("text", e.getCharSequence("android.text")?.toString() ?: "")
                .put("time", it.postTime))
        }
        return arr
    }

    suspend fun waitFor(ms: Long, text: String?, timeoutMs: Long): String {
        if (text.isNullOrBlank()) { delay(ms.coerceIn(0, 30_000)); return "waited ${ms}ms" }
        val end = System.currentTimeMillis() + timeoutMs.coerceIn(500, 60_000)
        while (System.currentTimeMillis() < end) {
            val nodes = try { uiTree(400) } catch (e: Exception) { emptyList() }
            if (nodes.any { it.text.contains(text, true) || it.desc.contains(text, true) }) return "found '$text'"
            delay(500)
        }
        throw ControlException("Timed out waiting for '$text'.")
    }

    suspend fun deviceInfo(): JSONObject {
        val (w, h) = screenSize()
        val dm = ctx.resources.displayMetrics
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val st = ctx.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val charging = st?.getIntExtra(BatteryManager.EXTRA_STATUS, -1).let { it == BatteryManager.BATTERY_STATUS_CHARGING || it == BatteryManager.BATTERY_STATUS_FULL }
        val d = (ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).getDisplay(Display.DEFAULT_DISPLAY)
        return JSONObject().put("model", "${Build.MANUFACTURER} ${Build.MODEL}").put("android", Build.VERSION.RELEASE).put("sdk", Build.VERSION.SDK_INT)
            .put("screen_width_px", w).put("screen_height_px", h).put("density_dpi", dm.densityDpi)
            .put("rotation_degrees", d.rotation * 90).put("orientation", if (w > h) "landscape" else "portrait")
            .put("current_app", currentApp().let { "${appLabel(it)} ($it)" })
            .put("screen_on", (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive)
            .put("locked", (ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked)
            .put("battery_percent", bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).put("charging", charging)
            .put("backend", backendName())
            .put("accessibility_service", a11y != null).put("notification_access", PhoneNotificationListener.instance != null)
            .put("note", "Coordinates for tap/swipe are in screen pixels of the current orientation, origin top-left.")
    }
}
