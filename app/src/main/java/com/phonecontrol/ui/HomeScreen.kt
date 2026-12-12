package com.phonecontrol.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.phonecontrol.Graph
import com.phonecontrol.R
import com.phonecontrol.RunStatus
import com.phonecontrol.service.McpForegroundService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun qr(text: String): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 512, 512)
    val b = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
    for (x in 0 until 512) for (y in 0 until 512) b.setPixel(x, y, if (m.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    return b
}

@Composable
fun HomeScreen(go: (Int) -> Unit) {
    val ctx = LocalContext.current
    val s by Graph.settings.state.collectAsState()
    val rt by Graph.runtime.collectAsState()
    val count by Graph.log.count.collectAsState()
    val entries by Graph.log.entries.collectAsState()
    var snap by remember { mutableStateOf(Perms.snapshot(ctx)) }
    LaunchedEffect(Unit) { while (true) { snap = Perms.snapshot(ctx); kotlinx.coroutines.delay(1500) } }
    val running = rt.status == RunStatus.RUNNING || rt.status == RunStatus.STARTING
    val mouse = remember { BitmapFactory.decodeStream(ctx.assets.open("cursors/mouse.png")) }
    var showQr by remember { mutableStateOf(false) }

    ScreenScaffold(stringResource(R.string.app_name), null) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            // --- main button: ONE button starts server + tunnel + robot, press again stops all ---
            BigButton(
                when (rt.status) {
                    RunStatus.RUNNING -> stringResource(R.string.btn_stop)
                    RunStatus.STARTING -> stringResource(R.string.btn_starting)
                    else -> stringResource(R.string.btn_create_link)
                },
                color = if (running) Bad else Accent,
            ) {
                if (running) McpForegroundService.stop(ctx)
                else if (!snap.minimumOk) go(Screens.WIZARD)
                else McpForegroundService.start(ctx)
            }
            if (!snap.minimumOk && !running) Text(stringResource(R.string.setup_incomplete), color = Bad, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            rt.error?.let { Text("⚠ $it", color = Bad, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }

            if (running || rt.url != null) Section(stringResource(R.string.status)) {
                StatusRow(stringResource(R.string.server) + ": " + stringResource(if (rt.serverUp) R.string.on else R.string.off), rt.serverUp)
                StatusRow(stringResource(R.string.tunnel) + ": " + stringResource(if (rt.tunnelUp) R.string.on else R.string.off), rt.tunnelUp)
                Text(stringResource(R.string.ops_count, count, rt.connected), fontSize = 13.sp, color = Muted)
                rt.url?.let { url ->
                    Spacer(Modifier.height(6.dp))
                    Text(url, fontSize = 12.sp, color = Accent)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(onClick = { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("MCP", url)) }) { Text(stringResource(R.string.copy), fontSize = 12.sp) }
                        FilledTonalButton(onClick = { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null)) }) { Text(stringResource(R.string.share), fontSize = 12.sp) }
                        FilledTonalButton(onClick = { showQr = !showQr }) { Text("QR", fontSize = 12.sp) }
                    }
                    if (showQr) Image(remember(url) { qr(url).asImageBitmap() }, null, Modifier.padding(top = 8.dp).size(200.dp))
                    Text(stringResource(R.string.url_changes_note), fontSize = 11.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
                    Text(stringResource(R.string.url_secret_note), fontSize = 11.sp, color = Bad)
                }
            }

            Section(stringResource(R.string.sizes)) {
                SliderRow(stringResource(R.string.mouse_size), s.mouseSizeDp, 24f..160f, "${s.mouseSizeDp.toInt()} dp") { Graph.settings.setMouseSize(it) }
                Box(Modifier.fillMaxWidth().height(170.dp).background(Color(0xFF14161F)), contentAlignment = Alignment.Center) {
                    val ratio = mouse.width.toFloat() / mouse.height
                    val h = if (ratio >= 1f) s.mouseSizeDp / ratio else s.mouseSizeDp
                    val w = if (ratio >= 1f) s.mouseSizeDp else s.mouseSizeDp * ratio
                    Image(mouse.asImageBitmap(), null, Modifier.size(w.dp, h.dp))
                }
                Spacer(Modifier.height(10.dp))
                SliderRow(stringResource(R.string.robot_size), s.robotSizeDp, 80f..320f, "${s.robotSizeDp.toInt()} dp") { Graph.settings.setRobotSize(it) }
                Box(Modifier.fillMaxWidth().heightIn(min = 120.dp), contentAlignment = Alignment.Center) { RobotPreview(sizeDp = s.robotSizeDp) }
            }

            Section(stringResource(R.string.howto_title)) {
                Text(stringResource(R.string.howto_claude), fontSize = 13.sp)
                Spacer(Modifier.height(8.dp)); Text(stringResource(R.string.howto_chatgpt), fontSize = 13.sp)
                Spacer(Modifier.height(8.dp)); Text(stringResource(R.string.howto_deepseek), fontSize = 13.sp)
            }

            Section(stringResource(R.string.recent_ops)) {
                val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
                if (entries.isEmpty()) Text("—", color = Muted)
                entries.takeLast(20).reversed().forEach { e ->
                    Text((if (e.ok) "✔ " else "✖ ") + fmt.format(Date(e.ts)) + "  " + e.client + " · " + e.summary, fontSize = 12.sp, color = if (e.ok) Color.White else Bad)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 10.dp)) {
                OutlinedButton(onClick = { go(Screens.CONNECTIONS) }, Modifier.weight(1f)) { Text(stringResource(R.string.connections)) }
                OutlinedButton(onClick = { go(Screens.SETTINGS) }, Modifier.weight(1f)) { Text(stringResource(R.string.settings)) }
            }
        }
    }
}
