package com.phonecontrol.mcp

import com.phonecontrol.Graph
import com.phonecontrol.R
import com.phonecontrol.control.ControlException
import com.phonecontrol.data.Category
import com.phonecontrol.data.L
import com.phonecontrol.data.LogEntry
import com.phonecontrol.security.Guard
import com.phonecontrol.service.PhoneAccessibilityService
import org.json.JSONObject
import kotlinx.coroutines.*

/** Single path for every tool call: rate limit → permission/confirm → robot+mouse feedback → execute → log → result. */
object ActionPipeline {
    private var idleJob: Job? = null
    @Volatile private var lastCall = 0L

    suspend fun run(tc: ToolCtx, tool: Tool, args: JSONObject): ToolResult {
        val app = Graph.app
        val cl = Graph.clients.get(tc.client.key) ?: tc.client
        val name = cl.displayName
        if (!Guard.toolLimiter.allow("tool:" + cl.key)) return ToolResult.error("Rate limit exceeded (max 10 actions per second). Slow down.")
        Graph.clients.update(cl.key, false) { it.copy(activity = tool.name, lastSeen = System.currentTimeMillis(), commands = it.commands + 1) }
        idleJob?.cancel()

        val robot = Graph.overlay.robot
        val sinceLast = System.currentTimeMillis() - lastCall
        val desc = tool.describe(app, name, args)
        val sensitive = Tools.isSensitive(tool, args)
        val dialogText = L.s(app, R.string.dlg_body_action, desc)
        val decision = Graph.broker.authorize(cl.key, tool.name, tool.category, dialogText, sensitive)
        if (!decision.allowed) {
            robot?.request("error", fx = "warning_effect", fxMs = 2000)
            robot?.say("⛔ " + L.s(app, R.string.res_denied), 4000)
            Graph.log.add(LogEntry(System.currentTimeMillis(), name, tool.name, desc, false, decision.reason))
            return ToolResult.error(decision.reason)
        }
        lastCall = System.currentTimeMillis()

        if (tool.category != Category.DISPLAY) {
            if (sinceLast > 8000) { robot?.request("thinking", then = null, fx = "cyan_glow", fxMs = 1200); delay(450) }
            val where = PhoneAccessibilityService.currentPackage.takeIf { it.isNotBlank() }?.let { Graph.engine.appLabel(it) }
            val label = if (tool.name in setOf("tap", "double_tap", "long_press")) Tools.run { labelAtSafe(args) } else null
            val line1 = if (label != null) L.s(app, R.string.act_tap_el, name, label) else desc
            robot?.say(line1 + (if (where != null) "\n📍 " + L.s(app, R.string.where, where) else ""), Graph.settings.state.value.bubbleSeconds * 1000L)
            val fx = if (tool.robot == "observing") "cyan_glow" else null
            robot?.request(tool.robot, then = null, fx = fx, fxMs = 1500)
        }

        val res: ToolResult = try {
            withTimeout(90_000) { tool.handler(tc, args) }
        } catch (e: ControlException) { ToolResult.error(e.message ?: "error") }
        catch (e: TimeoutCancellationException) { ToolResult.error("The action timed out after 90 seconds.") }
        catch (e: CancellationException) { throw e }
        catch (e: Throwable) { ToolResult.error("${e.javaClass.simpleName}: ${e.message}") }

        val detail = res.content.optJSONObject(0)?.optString("text", "")?.take(200) ?: ""
        Graph.log.add(LogEntry(System.currentTimeMillis(), name, tool.name, Guard.redact(desc.take(160), false), !res.isError, if (res.isError) detail else ""))
        if (tool.category != Category.DISPLAY) {
            if (res.isError) {
                robot?.request("error", fx = "warning_effect", fxMs = 2000)
                robot?.say("⚠️ " + L.s(app, R.string.res_fail, detail.take(90)), 5000)
            } else {
                idleJob = Graph.scope.launch { delay(1800); Graph.overlay.robot?.request("idle") }
            }
        }
        Graph.clients.update(cl.key, false) { it.copy(activity = "") }
        return res
    }

    private suspend fun Tools.labelAtSafe(a: JSONObject): String? = try {
        val (x, y) = point(a); Graph.engine.elementAt(x, y)?.label?.takeIf { it.isNotBlank() }?.take(40)
    } catch (_: Exception) { null }
}
