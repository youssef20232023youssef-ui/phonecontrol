package com.phonecontrol.mcp

import android.content.Context
import android.util.Base64
import com.phonecontrol.Graph
import com.phonecontrol.R
import com.phonecontrol.control.ControlException
import com.phonecontrol.control.exec
import com.phonecontrol.data.Category
import com.phonecontrol.data.ClientRec
import com.phonecontrol.data.L
import com.phonecontrol.security.Guard
import com.phonecontrol.service.PhoneAccessibilityService
import org.json.JSONArray
import org.json.JSONObject

class ToolCtx(val client: ClientRec, val sessionId: String)

class ToolResult(val content: JSONArray, val isError: Boolean = false) {
    companion object {
        fun text(s: String, error: Boolean = false) = ToolResult(JSONArray().put(JSONObject().put("type", "text").put("text", s)), error)
        fun error(s: String) = text(s, true)
    }
}

class Tool(
    val name: String,
    val description: String,
    val schema: JSONObject,
    val category: Category,
    val readOnly: Boolean = false,
    val robot: String = "working",                     // robot state while the tool runs
    val describe: (Context, String, JSONObject) -> String,   // localized, human-readable action ("Claude is tapping…")
    val handler: suspend (ToolCtx, JSONObject) -> ToolResult,
)

// ---- tiny JSON-Schema DSL ----
private fun int(d: String) = JSONObject().put("type", "integer").put("description", d)
private fun num(d: String) = JSONObject().put("type", "number").put("description", d)
private fun str(d: String, vararg enum: String) = JSONObject().put("type", "string").put("description", d).also { if (enum.isNotEmpty()) it.put("enum", JSONArray(enum.toList())) }
private fun bool(d: String) = JSONObject().put("type", "boolean").put("description", d)
private fun obj(vararg props: Pair<String, JSONObject>, required: List<String> = emptyList()): JSONObject {
    val p = JSONObject(); props.forEach { p.put(it.first, it.second) }
    return JSONObject().put("type", "object").put("properties", p).put("required", JSONArray(required)).put("additionalProperties", false)
}

object Tools {
    @Volatile var lastScale = 1.0   // screenshot px -> screen px
    private val engine get() = Graph.engine
    private fun tr(c: Context, id: Int, vararg a: Any) = L.s(c, id, *a)

    private fun req(a: JSONObject, k: String): String = if (a.has(k) && !a.isNull(k)) a.get(k).toString() else throw ControlException("Missing required argument '$k'.")
    private fun reqInt(a: JSONObject, k: String): Int = if (a.has(k) && !a.isNull(k)) a.optDouble(k).toInt() else throw ControlException("Missing required argument '$k'.")

    private val coordSpace = str("'screen' (default, real screen pixels) or 'screenshot' (pixels of the last take_screenshot image; auto-scaled)", "screen", "screenshot")

    /** Resolves (x,y) or element_id to screen pixels. */
    fun point(a: JSONObject): Pair<Int, Int> {
        if (a.has("element_id") && !a.isNull("element_id")) {
            val n = engine.nodeById(a.getInt("element_id")) ?: throw ControlException("Unknown element_id. Call get_ui_tree again (ids change after the screen changes).")
            return n.cx to n.cy
        }
        var x = reqInt(a, "x").toDouble(); var y = reqInt(a, "y").toDouble()
        if (a.optString("coordinate_space") == "screenshot") { x *= lastScale; y *= lastScale }
        return x.toInt() to y.toInt()
    }

    private fun short(s: String, n: Int = 40) = if (s.length > n) s.take(n - 1) + "…" else s
    private suspend fun labelAt(a: JSONObject): String? = try { val (x, y) = point(a); engine.elementAt(x, y)?.label?.takeIf { it.isNotBlank() } } catch (_: Exception) { null }

    val all: List<Tool> by lazy { build() }
    fun byName(n: String) = all.firstOrNull { it.name == n }

    private fun build(): List<Tool> = listOf(
        Tool("get_device_info", "Device model, Android version, real screen size/density/orientation, current foreground app, lock state, battery, and which control backend is active. Call this first.",
            obj(), Category.READ, true, "observing", { c, n, _ -> tr(c, R.string.act_info, n) }) { _, _ ->
            ToolResult.text(engine.deviceInfo().toString(2))
        },

        Tool("take_screenshot", "Capture the screen as an image (the AI robot/mouse overlay is hidden for the capture). Returns the image plus its size and a scale_factor: multiply image pixel coordinates by scale_factor to get screen pixels (or pass coordinate_space='screenshot' to tap/swipe).",
            obj("max_width" to int("Maximum image width in px (default 1080, 200-2000)."), "quality" to int("JPEG quality 30-95 (default 70).")),
            Category.READ, true, "observing", { c, n, _ -> tr(c, R.string.act_screenshot, n) }) { _, a ->
            val s = engine.screenshot(a.optInt("max_width", 1080), a.optInt("quality", 70).coerceIn(30, 95))
            lastScale = s.origW.toDouble() / s.w
            val meta = JSONObject().put("image_width", s.w).put("image_height", s.h).put("screen_width", s.origW).put("screen_height", s.origH).put("scale_factor", lastScale)
            ToolResult(JSONArray()
                .put(JSONObject().put("type", "image").put("data", Base64.encodeToString(s.jpeg, Base64.NO_WRAP)).put("mimeType", "image/jpeg"))
                .put(JSONObject().put("type", "text").put("text", meta.toString())))
        },

        Tool("get_ui_tree", "Compact list of visible UI elements with text, content description, resource id, bounds (screen px), and flags (click/scroll/edit). Each element has an element_id usable with tap/long_press/double_tap. Password fields are masked.",
            obj("max_nodes" to int("Maximum elements (default 200, max 400).")), Category.READ, true, "observing", { c, n, _ -> tr(c, R.string.act_tree, n) }) { _, a ->
            val nodes = engine.uiTree(a.optInt("max_nodes", 200).coerceIn(20, 400))
            val (w, h) = engine.screenSize()
            ToolResult.text("app=${engine.currentApp()} screen=${w}x$h elements=${nodes.size}\n" + engine.formatTree(nodes))
        },

        Tool("tap", "Tap a point or UI element. Give either x,y (screen px) or element_id from get_ui_tree. The on-screen mouse glides there and presses.",
            obj("x" to int("X in px"), "y" to int("Y in px"), "element_id" to int("Element id from get_ui_tree"), "coordinate_space" to coordSpace),
            Category.INPUT, false, "working", { c, n, a -> tr(c, R.string.act_tap, n, (a.optInt("x")), (a.optInt("y"))) }) { _, a ->
            val (x, y) = point(a); engine.tap(x, y); ToolResult.text("tapped ($x, $y)")
        },

        Tool("double_tap", "Double-tap a point or element.", obj("x" to int("X"), "y" to int("Y"), "element_id" to int("Element id"), "coordinate_space" to coordSpace),
            Category.INPUT, false, "working", { c, n, _ -> tr(c, R.string.act_double_tap, n) }) { _, a ->
            val (x, y) = point(a); engine.doubleTap(x, y); ToolResult.text("double-tapped ($x, $y)")
        },

        Tool("long_press", "Long-press a point or element.", obj("x" to int("X"), "y" to int("Y"), "element_id" to int("Element id"), "duration_ms" to int("Default 800"), "coordinate_space" to coordSpace),
            Category.INPUT, false, "working", { c, n, _ -> tr(c, R.string.act_long_press, n) }) { _, a ->
            val (x, y) = point(a); engine.longPress(x, y, a.optInt("duration_ms", 800).coerceIn(300, 5000)); ToolResult.text("long-pressed ($x, $y)")
        },

        Tool("swipe", "Swipe/drag from (x1,y1) to (x2,y2).",
            obj("x1" to int("Start X"), "y1" to int("Start Y"), "x2" to int("End X"), "y2" to int("End Y"), "duration_ms" to int("Default 300"), "coordinate_space" to coordSpace,
                required = listOf("x1", "y1", "x2", "y2")), Category.INPUT, false, "working", { c, n, _ -> tr(c, R.string.act_swipe, n) }) { _, a ->
            val k = if (a.optString("coordinate_space") == "screenshot") lastScale else 1.0
            engine.swipe((reqInt(a, "x1") * k).toInt(), (reqInt(a, "y1") * k).toInt(), (reqInt(a, "x2") * k).toInt(), (reqInt(a, "y2") * k).toInt(), a.optInt("duration_ms", 300).coerceIn(50, 5000))
            ToolResult.text("swiped")
        },

        Tool("scroll", "Scroll the current screen. direction 'down' reveals content further down the page.",
            obj("direction" to str("Scroll direction", "up", "down", "left", "right"), "amount" to num("Fraction of the screen, 0.1-0.9 (default 0.5)"), required = listOf("direction")),
            Category.INPUT, false, "working", { c, n, a -> tr(c, R.string.act_scroll, n, a.optString("direction")) }) { _, a ->
            engine.scroll(req(a, "direction"), a.optDouble("amount", 0.5)); ToolResult.text("scrolled ${a.optString("direction")}")
        },

        Tool("type_text", "Type text into the focused field (full Unicode incl. Arabic, via clipboard paste). Tap the field first. Optional clear_first and submit (Enter).",
            obj("text" to str("Text to type"), "clear_first" to bool("Clear the field first"), "submit" to bool("Press Enter/Search afterwards"), required = listOf("text")),
            Category.INPUT, false, "typing", { c, n, a -> tr(c, R.string.act_type, n, short(Guard.redact(a.optString("text")))) }) { _, a ->
            val how = engine.typeText(req(a, "text"), a.optBoolean("clear_first", false), a.optBoolean("submit", false))
            ToolResult.text("typed ${a.optString("text").length} chars via $how")
        },

        Tool("press_key", "Press a key or system action: ${"back, home, recents, enter, delete, tab, space, escape, volume_up, volume_down, mute, power (needs owner confirmation), paste, copy, cut, select_all, notifications, quick_settings, lock_screen, screenshot, dpad_*, play_pause, next_track, previous_track"}.",
            obj("key" to str("Key name"), required = listOf("key")), Category.INPUT, false, "working", { c, n, a -> tr(c, R.string.act_key, n, a.optString("key")) }) { _, a ->
            engine.pressKey(req(a, "key")); ToolResult.text("pressed ${a.optString("key")}")
        },

        Tool("set_clipboard", "Put text on the phone clipboard.", obj("text" to str("Text"), required = listOf("text")), Category.INPUT, false, "copying",
            { c, n, _ -> tr(c, R.string.act_clip_set, n) }) { _, a -> engine.setClipboard(req(a, "text")); ToolResult.text("clipboard set") },

        Tool("get_clipboard", "Read the phone clipboard (a momentary transparent screen may flash to obtain focus).", obj(), Category.READ, true, "copying",
            { c, n, _ -> tr(c, R.string.act_clip_get, n) }) { _, _ -> ToolResult.text(engine.getClipboard() ?: "(clipboard is empty or unavailable)") },

        Tool("copy_text", "Copy the current selection in the focused field (select text first, e.g. with long_press or select_all).", obj(), Category.INPUT, false, "copying",
            { c, n, _ -> tr(c, R.string.act_copy, n) }) { _, _ ->
            if (!engine.copyNow()) throw ControlException("Nothing could be copied (no focused field and no shell backend).")
            ToolResult.text("copied; use get_clipboard to read it")
        },

        Tool("paste_text", "Paste the clipboard into the focused field. Optionally set text first.", obj("text" to str("If given, placed on the clipboard first")), Category.INPUT, false, "pasting",
            { c, n, _ -> tr(c, R.string.act_paste, n) }) { _, a ->
            if (a.has("text")) engine.setClipboard(a.getString("text"))
            if (!engine.pasteNow()) throw ControlException("Could not paste: focus a text field first.")
            ToolResult.text("pasted")
        },

        Tool("open_app", "Open an installed app by name or package.", obj("app" to str("App label or package name"), required = listOf("app")), Category.INPUT, false, "working",
            { c, n, a -> tr(c, R.string.act_open_app, n, a.optString("app")) }) { _, a ->
            val app = engine.openApp(req(a, "app")); ToolResult.text("opened ${app.label} (${app.pkg})")
        },

        Tool("list_apps", "List installed launchable apps, optionally filtered.", obj("query" to str("Filter by name/package")), Category.READ, true, "working",
            { c, n, _ -> tr(c, R.string.act_list_apps, n) }) { _, a ->
            ToolResult.text(engine.listApps(a.optString("query").ifBlank { null }).take(300).joinToString("\n") { "${it.label} — ${it.pkg}" })
        },

        Tool("close_app", "Force-stop an app (needs Shizuku or Wireless debugging).", obj("app" to str("App label or package"), required = listOf("app")), Category.INPUT, false, "working",
            { c, n, a -> tr(c, R.string.act_close_app, n, a.optString("app")) }) { _, a -> val app = engine.closeApp(req(a, "app")); ToolResult.text("stopped ${app.label}") },

        Tool("open_url", "Open a URL (http/https/tel/mailto/geo/market) in the default app.", obj("url" to str("URL"), required = listOf("url")), Category.INPUT, false, "working",
            { c, n, a -> tr(c, R.string.act_open_url, n, short(a.optString("url"), 50)) }) { _, a -> engine.openUrl(req(a, "url")); ToolResult.text("opened url") },

        Tool("wait", "Wait N milliseconds, or until text appears on screen (polls the UI tree).",
            obj("ms" to int("Milliseconds (default 1000, max 30000)"), "text" to str("Wait until this text is visible"), "timeout_ms" to int("Max wait for text (default 10000)")),
            Category.DISPLAY, true, "idle", { c, n, _ -> tr(c, R.string.act_wait, n) }) { _, a ->
            ToolResult.text(engine.waitFor(a.optLong("ms", 1000), a.optString("text").ifBlank { null }, a.optLong("timeout_ms", 10_000)))
        },

        Tool("read_notifications", "Read currently active notifications (needs notification access).", obj("limit" to int("Max items (default 20)")), Category.READ, true, "observing",
            { c, n, _ -> tr(c, R.string.act_notifications, n) }) { _, a -> ToolResult.text(engine.notifications(a.optInt("limit", 20).coerceIn(1, 100)).toString(2)) },

        Tool("say_to_user", "Show a short message to the phone's owner in the robot's speech bubble (≤280 chars). Use it to explain what you are about to do or why.",
            obj("text" to str("Message"), "emotion" to str("Optional mood", "thinking", "happy", "working", "error"), required = listOf("text")),
            Category.DISPLAY, true, "idle", { c, n, _ -> tr(c, R.string.act_generic, n, "say_to_user") }) { ctx, a ->
            Display.sayFromAi(ctx.client, req(a, "text"), a.optString("emotion").ifBlank { null }); ToolResult.text("shown")
        },

        Tool("set_robot_message", "Show a short robot-voice status text (no client name).", obj("text" to str("Text"), required = listOf("text")), Category.DISPLAY, true, "idle",
            { c, n, _ -> tr(c, R.string.act_generic, n, "set_robot_message") }) { _, a -> Display.robotMessage(req(a, "text")); ToolResult.text("shown") },

        Tool("set_robot_state", "Change the robot animation (allowed transitions only).",
            obj("state" to str("Robot state", "idle", "thinking", "working", "success", "error", "typing", "observing", "greeting", "sleeping", "copying", "pasting"), required = listOf("state")),
            Category.DISPLAY, true, "idle", { c, n, _ -> tr(c, R.string.act_generic, n, "set_robot_state") }) { _, a ->
            val s = req(a, "state")
            val fx = when (s) { "success" -> "success_stars"; "error" -> "warning_effect"; "thinking" -> "cyan_glow"; else -> null }
            Graph.overlay.robot?.request(s, fx = fx, fxMs = 2500); ToolResult.text("ok")
        },

        // ---- files ----
        Tool("fs_list", "List a directory in the app workspace (or an absolute path if enabled by the owner).", obj("path" to str("Path, default workspace root")), Category.FILES, true, "working",
            { c, n, a -> tr(c, R.string.act_fs, n, "list", a.optString("path", "/")) }) { _, a -> ToolResult.text(FileTools.list(a.optString("path", "/"))) },
        Tool("fs_stat", "File/directory info.", obj("path" to str("Path"), required = listOf("path")), Category.FILES, true, "working",
            { c, n, a -> tr(c, R.string.act_fs, n, "stat", a.optString("path")) }) { _, a -> ToolResult.text(FileTools.stat(req(a, "path"))) },
        Tool("fs_read", "Read a file (≤1 MB). Binary files return 'base64:…'.", obj("path" to str("Path"), "base64" to bool("Force base64"), required = listOf("path")), Category.FILES, true, "working",
            { c, n, a -> tr(c, R.string.act_fs, n, "read", a.optString("path")) }) { _, a -> ToolResult.text(FileTools.read(req(a, "path"), a.optBoolean("base64", false))) },
        Tool("fs_write", "Write a file (owner is asked to confirm).", obj("path" to str("Path"), "content" to str("Text, or base64 when base64=true"), "base64" to bool("Content is base64"), "append" to bool("Append"), required = listOf("path", "content")),
            Category.FILES, false, "working", { c, n, a -> tr(c, R.string.act_fs, n, "write", a.optString("path")) }) { _, a ->
            ToolResult.text(FileTools.write(req(a, "path"), req(a, "content"), a.optBoolean("base64", false), a.optBoolean("append", false)))
        },
        Tool("fs_mkdir", "Create a directory.", obj("path" to str("Path"), required = listOf("path")), Category.FILES, false, "working",
            { c, n, a -> tr(c, R.string.act_fs, n, "mkdir", a.optString("path")) }) { _, a -> ToolResult.text(FileTools.mkdir(req(a, "path"))) },
        Tool("fs_delete", "Delete a file/directory (always needs owner confirmation).", obj("path" to str("Path"), required = listOf("path")), Category.FILES, false, "working",
            { c, n, a -> tr(c, R.string.act_fs, n, "delete", a.optString("path")) }) { _, a -> ToolResult.text(FileTools.delete(req(a, "path"))) },

        // ---- system ----
        Tool("shell_exec", "Run a shell command (uid shell). Disabled unless the owner enables it in Settings; every call asks for confirmation; dangerous commands are blocked.",
            obj("command" to str("Command"), "timeout_ms" to int("Default 15000, max 60000"), required = listOf("command")), Category.SYSTEM, false, "working",
            { c, n, a -> tr(c, R.string.act_shell, n, short(a.optString("command"), 60)) }) { _, a ->
            if (!Graph.settings.state.value.shellEnabled) throw ControlException("shell_exec is disabled. The owner can enable it in Phone Control ▸ Settings.")
            val cmd = req(a, "command")
            Guard.shellBlocked(cmd)?.let { throw ControlException(it) }
            val sh = engine.shell() ?: throw ControlException("shell_exec needs Shizuku or Wireless debugging.")
            val out = sh.exec(cmd, a.optLong("timeout_ms", 15_000).coerceIn(1000, 60_000))
            ToolResult.text(if (out.length > 20_000) out.take(20_000) + "\n…(truncated)" else out.ifBlank { "(no output)" })
        },
    )

    /** Marks a call as needing explicit owner confirmation even when the client is on "allow always". */
    suspend fun isSensitive(tool: Tool, a: JSONObject): Boolean {
        try {
            when (tool.name) {
                "tap", "double_tap", "long_press" -> {
                    val (x, y) = point(a)
                    val pkg = PhoneAccessibilityService.currentPackage
                    if (Guard.packageIsSensitive(pkg)) return true
                    val el = engine.elementAt(x, y)
                    return el != null && (Guard.labelIsSensitive(el.label) || Guard.labelIsSensitive(el.desc))
                }
                "type_text" -> return PhoneAccessibilityService.instance?.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT)?.isPassword == true
                "press_key" -> return a.optString("key").lowercase() in setOf("power", "lock_screen", "power_dialog")
                "open_app" -> return Guard.packageIsSensitive(engine.resolveApp(a.optString("app"))?.pkg ?: "")
                "fs_write" -> return FileTools.needsConfirm(a.optString("path"), true) && a.optString("path").startsWith("/") && !a.optString("path").startsWith(FileTools.root.path)
                "fs_delete" -> return true
                "fs_read", "fs_list", "fs_stat", "fs_mkdir" -> return a.optString("path").startsWith("/") && !a.optString("path").startsWith(FileTools.root.path)
            }
        } catch (_: Exception) {}
        return false
    }

    fun toolListJson(): JSONArray {
        val arr = JSONArray()
        all.forEach { t ->
            arr.put(JSONObject().put("name", t.name).put("description", t.description).put("inputSchema", t.schema)
                .put("annotations", JSONObject().put("title", t.name).put("readOnlyHint", t.readOnly).put("destructiveHint", t.category == Category.SYSTEM || t.name == "fs_delete").put("openWorldHint", false)))
        }
        return arr
    }
}

/** Robot-bubble helpers for AI-authored text. */
object Display {
    private var lastSay = 0L
    fun sayFromAi(client: ClientRec, text: String, emotion: String?) {
        if (!Graph.settings.state.value.showAiSpeech) return
        val now = System.currentTimeMillis()
        if (now - lastSay < 1500) return   // rate limit: 1 message / 1.5 s
        lastSay = now
        val t = Guard.redact(text.trim()).take(280)
        val emo = when (emotion) { "happy" -> "😊"; "thinking" -> "🤔"; "working" -> "⚙️"; "error" -> "⚠️"; else -> "💬" }
        val msg = "$emo ${client.displayName}: $t"
        Graph.overlay.robot?.say(msg, Graph.settings.state.value.bubbleSeconds * 1000L)
        Graph.log.add(com.phonecontrol.data.LogEntry(now, client.displayName, "say_to_user", t, true))
        when (emotion) { "thinking" -> Graph.overlay.robot?.request("thinking", then = null); "happy" -> Graph.overlay.robot?.request("success", fx = "success_stars"); "error" -> Graph.overlay.robot?.request("error", fx = "warning_effect") }
    }
    fun robotMessage(text: String) {
        Graph.overlay.robot?.say("🤖 " + Guard.redact(text.trim()).take(280), Graph.settings.state.value.bubbleSeconds * 1000L)
    }
}
