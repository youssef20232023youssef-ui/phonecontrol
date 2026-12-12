package com.phonecontrol.mcp

import android.util.Base64
import com.phonecontrol.BuildConfig
import com.phonecontrol.Graph
import com.phonecontrol.data.ClientRec
import com.phonecontrol.security.Guard
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.plugins.origin
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/** MCP over Streamable HTTP (JSON-RPC 2.0, POST /mcp/<token>), bound to 127.0.0.1 only; exposed through the Cloudflare tunnel. */
class McpServer(private val scope: CoroutineScope) {
    class Session(val id: String, val clientKey: String, val ip: String, val ua: String) {
        @Volatile var lastActive = System.currentTimeMillis()
        @Volatile var approval: Deferred<Boolean>? = null
    }

    private var server: ApplicationEngine? = null
    private val sessions = ConcurrentHashMap<String, Session>()
    @Volatile private var token = ""
    var port = 0; private set
    private var reaper: Job? = null
    private val supported = listOf("2025-06-18", "2025-03-26", "2024-11-05")

    suspend fun start(): Int {
        token = Graph.settings.token()
        val p = ServerSocket(0).use { it.localPort }
        server = embeddedServer(CIO, host = "127.0.0.1", port = p) {
            routing { route("/{path...}") { handle { handleCall(call) } } }
        }.also { it.start(wait = false) }
        port = p
        reaper = scope.launch {
            while (isActive) {
                delay(10_000)
                val now = System.currentTimeMillis()
                sessions.values.filter { now - it.lastActive > 30 * 60_000 }.forEach { sessions.remove(it.id) }
                Graph.clients.clients.value.values.forEach { c ->
                    val on = sessions.values.any { it.clientKey == c.key && now - it.lastActive < 90_000 }
                    if (c.online != on) Graph.clients.setOnline(c.key, on)
                }
                Graph.updateRuntime { it.copy(connected = Graph.clients.clients.value.values.count { c -> c.online }) }
            }
        }
        return p
    }

    fun stop() {
        reaper?.cancel()
        runCatching { server?.stop(100, 500) }; server = null
        sessions.clear(); Graph.clients.resetAllOnline()
    }

    suspend fun rotateToken(): String { token = Graph.settings.rotateToken(); sessions.clear(); Graph.clients.resetAllOnline(); return token }
    fun dropClient(key: String) { sessions.values.filter { it.clientKey == key }.forEach { sessions.remove(it.id) }; Graph.clients.setOnline(key, false) }
    val currentToken: String get() = token

    private fun tokenOk(t: String?): Boolean = !t.isNullOrEmpty() && MessageDigest.isEqual(t.toByteArray(), token.toByteArray())

    private suspend fun handleCall(call: ApplicationCall) {
        val ip = call.request.headers["CF-Connecting-IP"] ?: call.request.origin.remoteHost
        if (Guard.badAuthLimiter.count("bad:$ip") >= 10) { call.respond(HttpStatusCode.TooManyRequests); return }
        val segs = call.request.path().trim('/').split('/').filter { it.isNotEmpty() }
        val bearer = call.request.headers["Authorization"]?.removePrefix("Bearer ")?.trim()
        val ok = segs.isNotEmpty() && segs[0] == "mcp" && ((segs.size == 2 && tokenOk(segs[1])) || (segs.size == 1 && tokenOk(bearer)))
        if (!ok) { Guard.badAuthLimiter.record("bad:$ip"); call.respond(HttpStatusCode.NotFound); return }   // no hints
        val sid = call.request.headers["Mcp-Session-Id"]
        when (call.request.httpMethod) {
            HttpMethod.Post -> handlePost(call, ip, sid)
            HttpMethod.Delete -> { sid?.let { sessions.remove(it) }; call.respond(HttpStatusCode.OK) }
            HttpMethod.Get -> { call.response.header(HttpHeaders.Allow, "POST, DELETE"); call.respond(HttpStatusCode.MethodNotAllowed) }
            else -> call.respond(HttpStatusCode.MethodNotAllowed)
        }
    }

    private fun err(id: Any?, code: Int, msg: String) = JSONObject().put("jsonrpc", "2.0").put("id", id ?: JSONObject.NULL).put("error", JSONObject().put("code", code).put("message", msg))
    private fun okr(id: Any?, r: JSONObject) = JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", r)

    private suspend fun handlePost(call: ApplicationCall, ip: String, sid: String?) {
        val len = call.request.contentLength() ?: 0
        if (len > 4_000_000) { call.respond(HttpStatusCode.PayloadTooLarge); return }
        val body = call.receiveText()
        val parsed: Any = try { if (body.trimStart().startsWith("[")) JSONArray(body) else JSONObject(body) } catch (_: Exception) {
            call.respondText(err(null, -32700, "Parse error").toString(), ContentType.Application.Json, HttpStatusCode.BadRequest); return
        }
        val msgs = if (parsed is JSONArray) (0 until parsed.length()).map { parsed.getJSONObject(it) } else listOf(parsed as JSONObject)
        var newSession: String? = null
        val replies = JSONArray()
        for (m in msgs) {
            val isReq = m.has("id") && m.has("method")
            if (!m.has("method")) continue   // a response from the client: ignore
            val method = m.getString("method")
            if (method == "initialize") {
                val (r, s) = initialize(m, ip, call); newSession = s; replies.put(r); continue
            }
            val sess = sid?.let { sessions[it] } ?: newSession?.let { sessions[it] }
            if (sess == null) {
                call.respondText(err(m.opt("id"), -32001, "Unknown or missing Mcp-Session-Id; send initialize first.").toString(), ContentType.Application.Json, HttpStatusCode.NotFound); return
            }
            sess.lastActive = System.currentTimeMillis()
            val r = dispatch(m, sess)
            if (isReq && r != null) replies.put(r)
        }
        newSession?.let { call.response.header("Mcp-Session-Id", it) }
        if (replies.length() == 0) { call.respond(HttpStatusCode.Accepted); return }
        val out = if (parsed is JSONArray) replies.toString() else replies.getJSONObject(0).toString()
        call.respondText(out, ContentType.Application.Json, HttpStatusCode.OK)
    }

    private fun initialize(m: JSONObject, ip: String, call: ApplicationCall): Pair<JSONObject, String> {
        val p = m.optJSONObject("params") ?: JSONObject()
        val ci = p.optJSONObject("clientInfo") ?: JSONObject()
        val name = ci.optString("title").ifBlank { ci.optString("name") }.ifBlank { call.request.headers["User-Agent"]?.take(40) ?: "unknown" }
        val rec = Graph.clients.upsertOnConnect(name, ci.optString("version"), ip, call.request.headers["CF-IPCountry"] ?: "")
        val id = ByteArray(16).also { SecureRandom().nextBytes(it) }.let { Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP) }
        val s = Session(id, rec.key, ip, call.request.headers["User-Agent"] ?: "")
        s.approval = scope.async { Graph.broker.approveClient(rec.key, ip, rec.country) }
        sessions[id] = s
        val req = p.optString("protocolVersion")
        val ver = if (req in supported) req else supported[0]
        val res = JSONObject().put("protocolVersion", ver)
            .put("capabilities", JSONObject().put("tools", JSONObject().put("listChanged", false)).put("prompts", JSONObject().put("listChanged", false)).put("resources", JSONObject().put("listChanged", false).put("subscribe", false)))
            .put("serverInfo", JSONObject().put("name", "phone-control").put("title", "Phone Control").put("version", BuildConfig.VERSION_NAME))
            .put("instructions", GUIDE)
        return okr(m.opt("id"), res) to id
    }

    private suspend fun dispatch(m: JSONObject, s: Session): JSONObject? {
        val id = m.opt("id")
        val method = m.getString("method")
        if (method.startsWith("notifications/")) return null
        return when (method) {
            "ping" -> okr(id, JSONObject())
            "tools/list" -> okr(id, JSONObject().put("tools", Tools.toolListJson()))
            "tools/call" -> callTool(m, s)
            "prompts/list" -> okr(id, JSONObject().put("prompts", JSONArray().put(JSONObject().put("name", "phone_control_guide").put("description", "How to control the phone safely and efficiently."))))
            "prompts/get" -> okr(id, JSONObject().put("description", "Phone control guide").put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", JSONObject().put("type", "text").put("text", GUIDE)))))
            "resources/list" -> okr(id, JSONObject().put("resources", JSONArray()))
            "resources/templates/list" -> okr(id, JSONObject().put("resourceTemplates", JSONArray()))
            "logging/setLevel" -> okr(id, JSONObject())
            else -> err(id, -32601, "Method not found: $method")
        }
    }

    private suspend fun callTool(m: JSONObject, s: Session): JSONObject {
        val id = m.opt("id")
        val p = m.optJSONObject("params") ?: return err(id, -32602, "Missing params")
        val tool = Tools.byName(p.optString("name")) ?: return err(id, -32602, "Unknown tool '${p.optString("name")}'")
        val client: ClientRec = Graph.clients.get(s.clientKey) ?: return err(id, -32001, "Client not found")
        if (client.blocked) return okr(id, resultJson(ToolResult.error("This client is blocked by the phone's owner.")))
        val approved = withTimeoutOrNull(50_000) { s.approval?.await() ?: true }
        if (approved != true) return okr(id, resultJson(ToolResult.error("The phone's owner did not approve this client (denied or no answer).")))
        val res = ActionPipeline.run(ToolCtx(client, s.id), tool, p.optJSONObject("arguments") ?: JSONObject())
        return okr(id, resultJson(res))
    }

    private fun resultJson(r: ToolResult) = JSONObject().put("content", r.content).put("isError", r.isError)

    companion object {
        const val GUIDE = "You are controlling a real Android phone owned by the user, who is watching a robot and mouse pointer perform your actions. " +
            "Workflow: get_device_info → take_screenshot / get_ui_tree to see the screen → act (tap, swipe, scroll, type_text, press_key, open_app) → verify with another screenshot. " +
            "Prefer get_ui_tree element_ids for taps; screenshot coordinates must be multiplied by scale_factor (or use coordinate_space='screenshot'). " +
            "Use say_to_user to explain intent in the user's language. Never enter passwords or payment details yourself; sensitive actions (payments, deletes, sending messages, permissions) ask the owner for confirmation and may be refused — respect refusals and do not retry the same action. " +
            "Tap a text field before type_text. Wait for screens to load (wait tool) before acting. Rate limit: 10 actions per second."
    }
}
