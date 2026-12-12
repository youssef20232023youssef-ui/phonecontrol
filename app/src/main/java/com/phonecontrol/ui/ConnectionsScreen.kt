package com.phonecontrol.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonecontrol.Graph
import com.phonecontrol.R
import com.phonecontrol.data.ClientRec
import com.phonecontrol.data.Policy
import com.phonecontrol.service.McpForegroundService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun polLabel(p: Policy) = stringResource(when (p) { Policy.ALLOW -> R.string.pol_allow; Policy.ASK -> R.string.pol_ask; Policy.DENY -> R.string.pol_deny })
private fun next(p: Policy) = when (p) { Policy.ASK -> Policy.ALLOW; Policy.ALLOW -> Policy.DENY; Policy.DENY -> Policy.ASK }

@Composable
fun ConnectionsScreen(onBack: () -> Unit) {
    val clients by Graph.clients.clients.collectAsState()
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }
    ScreenScaffold(stringResource(R.string.connections), onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            if (clients.isEmpty()) Text(stringResource(R.string.no_clients), color = Muted, modifier = Modifier.padding(16.dp))
            clients.values.sortedByDescending { it.lastSeen }.forEach { c -> ClientCard(c, fmt) }
            OutlinedButton(onClick = { McpForegroundService.rotateToken() }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) { Text(stringResource(R.string.rotate_token)) }
            Text(stringResource(R.string.client_spoof_note), fontSize = 11.sp, color = Muted)
        }
    }
}

@Composable
private fun ClientCard(c: ClientRec, fmt: SimpleDateFormat) {
    Section((if (c.online) "🟢 " else "⚪ ") + c.displayName + (if (c.version.isNotBlank()) "  v${c.version}" else "") + (if (c.family == "unknown") "  (${stringResource(R.string.unknown_client)})" else "")) {
        Text(stringResource(R.string.client_meta, fmt.format(Date(c.firstSeen)), fmt.format(Date(c.lastSeen)), c.commands), fontSize = 12.sp, color = Muted)
        if (c.ip.isNotBlank() || c.country.isNotBlank()) Text("${c.country} ${c.ip}".trim(), fontSize = 12.sp, color = Muted)
        if (c.activity.isNotBlank()) Text(stringResource(R.string.client_now, c.activity), fontSize = 12.sp)
        if (c.blocked) Text("⛔ " + stringResource(R.string.blocked), color = Bad, fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalButton(onClick = { Graph.clients.update(c.key) { it.copy(read = next(it.read)) } }, contentPadding = PaddingValues(8.dp)) { Text(stringResource(R.string.cat_read) + ": " + polLabel(c.read), fontSize = 11.sp) }
            FilledTonalButton(onClick = { Graph.clients.update(c.key) { it.copy(input = next(it.input)) } }, contentPadding = PaddingValues(8.dp)) { Text(stringResource(R.string.cat_input) + ": " + polLabel(c.input), fontSize = 11.sp) }
            FilledTonalButton(onClick = { Graph.clients.update(c.key) { it.copy(files = next(it.files)) } }, contentPadding = PaddingValues(8.dp)) { Text(stringResource(R.string.cat_files) + ": " + polLabel(c.files), fontSize = 11.sp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { McpForegroundService.dropClient(c.key) }) { Text(stringResource(R.string.disconnect_now), fontSize = 12.sp) }
            TextButton(onClick = { Graph.clients.update(c.key) { it.copy(blocked = !it.blocked) }; McpForegroundService.dropClient(c.key) }) { Text(stringResource(if (c.blocked) R.string.unblock else R.string.block), fontSize = 12.sp) }
            TextButton(onClick = { McpForegroundService.dropClient(c.key); Graph.clients.delete(c.key) }) { Text(stringResource(R.string.forget_client), fontSize = 12.sp) }
        }
    }
}
