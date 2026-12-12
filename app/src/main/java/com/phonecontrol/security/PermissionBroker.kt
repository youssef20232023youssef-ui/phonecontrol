package com.phonecontrol.security

import com.phonecontrol.Graph
import com.phonecontrol.R
import com.phonecontrol.data.Category
import com.phonecontrol.data.L
import com.phonecontrol.data.Policy
import com.phonecontrol.overlay.Choice
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

data class Decision(val allowed: Boolean, val reason: String = "")

/** Per-client Allow / Ask / Deny policy enforcement + overlay dialogs. */
class PermissionBroker {
    private val dialogLock = Mutex()
    private val grantWindow = ConcurrentHashMap<String, Long>()   // client|category -> until (batching of consecutive asks)
    private val sessionApproved = ConcurrentHashMap.newKeySet<String>()
    private val ctx get() = Graph.app

    fun forgetSession(clientKey: String) { sessionApproved.remove(clientKey) }

    /** First contact of a client in this install (or until the user trusts it). */
    suspend fun approveClient(clientKey: String, ip: String, country: String): Boolean {
        val c = Graph.clients.get(clientKey) ?: return false
        if (c.blocked) return false
        if (c.approved || sessionApproved.contains(clientKey)) return true
        return dialogLock.withLock {
            val c2 = Graph.clients.get(clientKey) ?: return@withLock false
            if (c2.approved || sessionApproved.contains(clientKey)) return@withLock true
            val from = listOf(country, ip).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "?" }
            val title = L.s(ctx, R.string.dlg_first_title, c2.displayName)
            val ver = if (c2.version.isNotBlank()) " v${c2.version}" else ""
            val ch = Graph.overlay.ask(title, L.s(ctx, R.string.dlg_first_body, c2.displayName + ver), L.s(ctx, R.string.dlg_from, from), 45, firstContact = true)
            when (ch) {
                Choice.ALLOW_ONCE -> { sessionApproved.add(clientKey); true }
                Choice.ALLOW_ALWAYS -> { Graph.clients.update(clientKey) { it.copy(approved = true) }; true }
                Choice.DENY_ALWAYS -> { Graph.clients.update(clientKey) { it.copy(blocked = true) }; false }
                else -> false
            }
        }
    }

    suspend fun authorize(clientKey: String, tool: String, cat: Category, description: String, sensitive: Boolean): Decision {
        val c = Graph.clients.get(clientKey) ?: return Decision(false, "Unknown client.")
        if (c.blocked) return Decision(false, "This client is blocked by the phone's owner.")
        if (cat == Category.DISPLAY) return Decision(true)
        val st = Graph.settings.state.value
        var pol = c.policy(cat)
        if (pol == Policy.DENY) return Decision(false, "The phone's owner set this client to 'deny' for ${cat.name.lowercase()} actions.")
        // shell_exec: always asks unless the owner explicitly accepted the risk twice in Settings
        val forceAsk = when {
            cat == Category.SYSTEM -> !st.shellDouble
            sensitive && st.confirmSensitive -> true
            else -> false
        }
        if (!forceAsk && pol == Policy.ALLOW) return Decision(true)
        if (cat == Category.SYSTEM && st.shellDouble) return Decision(true)
        val wkey = "$clientKey|${cat.name}"
        if (!forceAsk && (grantWindow[wkey] ?: 0L) > System.currentTimeMillis()) return Decision(true)

        return dialogLock.withLock {
            if (!forceAsk && (grantWindow[wkey] ?: 0L) > System.currentTimeMillis()) return@withLock Decision(true)
            val fresh = Graph.clients.get(clientKey) ?: return@withLock Decision(false, "Unknown client.")
            if (fresh.blocked) return@withLock Decision(false, "This client is blocked by the phone's owner.")
            val title = L.s(ctx, if (sensitive) R.string.dlg_title_sensitive else R.string.dlg_title_ask, fresh.displayName)
            when (Graph.overlay.ask(title, description, L.s(ctx, R.string.dlg_tool, tool), 30)) {
                Choice.ALLOW_ONCE -> { if (!forceAsk) grantWindow[wkey] = System.currentTimeMillis() + 8000; Decision(true) }
                Choice.ALLOW_ALWAYS -> {
                    if (!forceAsk && cat != Category.SYSTEM) Graph.clients.update(clientKey) { x ->
                        when (cat) { Category.READ -> x.copy(read = Policy.ALLOW); Category.INPUT -> x.copy(input = Policy.ALLOW); Category.FILES -> x.copy(files = Policy.ALLOW); else -> x }
                    }
                    Decision(true)
                }
                Choice.DENY -> Decision(false, "The phone's owner denied this action.")
                Choice.DENY_ALWAYS -> {
                    if (cat != Category.SYSTEM) Graph.clients.update(clientKey) { x ->
                        when (cat) { Category.READ -> x.copy(read = Policy.DENY); Category.INPUT -> x.copy(input = Policy.DENY); Category.FILES -> x.copy(files = Policy.DENY); else -> x }
                    }
                    Decision(false, "The phone's owner denied this action and chose 'deny always'.")
                }
                Choice.TIMEOUT -> Decision(false, "No response from the phone's owner within 30 seconds; the action was denied automatically.")
            }
        }
    }
}
