package com.phonecontrol.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonecontrol.Graph
import com.phonecontrol.R
import com.phonecontrol.control.AdbPairingFlow
import com.phonecontrol.control.AdbShell
import com.phonecontrol.control.ShizukuShell
import com.phonecontrol.control.ShizukuState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun WizardScreen(onFinish: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var snap by remember { mutableStateOf(Perms.snapshot(ctx)) }
    LaunchedEffect(Unit) { while (true) { snap = Perms.snapshot(ctx); delay(1000) } }
    val adbMsg by AdbShell.message.collectAsState()
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { snap = Perms.snapshot(ctx) }
    fun askNotif() { if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else Perms.notificationsSettings(ctx) }

    ScreenScaffold(stringResource(R.string.wizard_title), onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            Section(stringResource(R.string.wiz_method)) {
                Text(stringResource(R.string.wiz_method_hint), fontSize = 12.sp, color = Muted)
                listOf("shizuku" to R.string.mode_shizuku, "adb" to R.string.mode_adb, "accessibility" to R.string.mode_a11y).forEach { (m, label) ->
                    OutlinedButton(onClick = { Graph.settings.setAccessMode(m); snap = snap.copy(mode = m) }, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text((if (snap.mode == m) "● " else "○ ") + stringResource(label))
                    }
                }
            }

            if (snap.mode == "shizuku") Section(stringResource(R.string.mode_shizuku)) {
                val st = snap.shizuku
                StatusRow(stringResource(when (st) {
                    ShizukuState.NOT_INSTALLED -> R.string.shz_not_installed; ShizukuState.NOT_RUNNING -> R.string.shz_not_running
                    ShizukuState.NO_PERMISSION -> R.string.shz_no_perm; ShizukuState.READY -> R.string.shz_ready }), st == ShizukuState.READY)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { Perms.shizukuInstall(ctx) }) { Text(stringResource(R.string.shz_install), fontSize = 12.sp) }
                    OutlinedButton(onClick = { Perms.shizukuOpen(ctx) }) { Text(stringResource(R.string.shz_open), fontSize = 12.sp) }
                    Button(onClick = { ShizukuShell.requestPermission() }, enabled = st == ShizukuState.NO_PERMISSION) { Text(stringResource(R.string.shz_request), fontSize = 12.sp) }
                }
            }

            if (snap.mode == "adb") Section(stringResource(R.string.mode_adb)) {
                Text(stringResource(R.string.adb_steps), fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                StatusRow(stringResource(if (snap.adb) R.string.adb_connected else R.string.adb_not_connected), snap.adb)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { Perms.developer(ctx) }) { Text(stringResource(R.string.adb_open_dev), fontSize = 12.sp) }
                    Button(onClick = { if (!snap.notifications) askNotif(); AdbPairingFlow.start(ctx) }) { Text(stringResource(R.string.adb_start_pair), fontSize = 12.sp) }
                }
                Text(stringResource(R.string.adb_pair_hint), fontSize = 11.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
                var host by remember { mutableStateOf("127.0.0.1") }; var pport by remember { mutableStateOf("") }; var code by remember { mutableStateOf("") }; var cport by remember { mutableStateOf("") }
                Text(stringResource(R.string.adb_manual), fontSize = 12.sp, color = Accent, modifier = Modifier.padding(top = 8.dp))
                OutlinedTextField(host, { host = it }, label = { Text("Host") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(pport, { pport = it.filter(Char::isDigit) }, label = { Text(stringResource(R.string.adb_pair_port)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6) }, label = { Text(stringResource(R.string.adb_code)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                }
                Button(onClick = { scope.launch { if (AdbShell.pair(ctx, host, pport.toIntOrNull() ?: 0, code)) { Graph.settings.setAccessMode("adb") } } }, enabled = pport.isNotBlank() && code.length == 6) { Text(stringResource(R.string.adb_pair)) }
                OutlinedTextField(cport, { cport = it.filter(Char::isDigit) }, label = { Text(stringResource(R.string.adb_connect_port)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch { if (cport.isNotBlank()) AdbShell.connect(ctx, host, cport.toInt()) else AdbShell.autoConnect(ctx) } }) { Text(stringResource(R.string.adb_connect)) }
                    OutlinedButton(onClick = { AdbShell.disconnect() }) { Text(stringResource(R.string.adb_disconnect)) }
                }
                if (adbMsg.isNotBlank()) Text(adbMsg, fontSize = 11.sp, color = Muted)
            }

            Section(stringResource(R.string.wiz_shared)) {
                StatusRow(stringResource(R.string.perm_overlay), snap.overlay, stringResource(R.string.fix), stringResource(R.string.perm_overlay_why)) { Perms.overlay(ctx) }
                StatusRow(stringResource(R.string.perm_notifications), snap.notifications, stringResource(R.string.fix), stringResource(R.string.perm_notifications_why)) { askNotif() }
                StatusRow(stringResource(R.string.perm_a11y), snap.accessibility, stringResource(R.string.fix), stringResource(R.string.perm_a11y_why)) { Perms.accessibility(ctx) }
                StatusRow(stringResource(R.string.perm_battery), snap.battery, stringResource(R.string.fix), stringResource(R.string.perm_battery_why)) { Perms.battery(ctx) }
                StatusRow(stringResource(R.string.perm_notif_listener), snap.notifListener, stringResource(R.string.fix), stringResource(R.string.perm_notif_listener_why)) { Perms.notifListener(ctx) }
                StatusRow(stringResource(R.string.perm_files), true, null, stringResource(R.string.perm_files_why))
            }
            Text(stringResource(R.string.wiz_min_hint), fontSize = 12.sp, color = Muted, modifier = Modifier.padding(8.dp))
        }
        Box(Modifier.padding(14.dp)) { BigButton(stringResource(R.string.finish), enabled = snap.minimumOk, onClick = onFinish) }
    }
}
