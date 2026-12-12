package com.phonecontrol.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat
import com.phonecontrol.Graph
import com.phonecontrol.R
import com.phonecontrol.service.McpForegroundService

@Composable
fun SettingsScreen(go: (Int) -> Unit) {
    val s by Graph.settings.state.collectAsState()
    var confirmShell by remember { mutableIntStateOf(0) }   // 0 none, 1 first, 2 second (double confirmation)
    var confirmDouble by remember { mutableIntStateOf(0) }
    fun lang(code: String) {
        Graph.settings.setLanguage(code)
        AppCompatDelegate.setApplicationLocales(if (code == "system") LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(code))
    }
    ScreenScaffold(stringResource(R.string.settings), { go(Screens.HOME) }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            Section(stringResource(R.string.language)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ar" to "العربية", "en" to "English", "system" to stringResource(R.string.lang_system)).forEach { (c, l) ->
                        FilledTonalButton(onClick = { lang(c) }, contentPadding = PaddingValues(8.dp)) { Text((if (s.language == c) "● " else "") + l, fontSize = 12.sp) }
                    }
                }
            }
            Section(stringResource(R.string.robot_and_mouse)) {
                LabeledSwitch(stringResource(R.string.set_robot_visible), s.robotVisible) { Graph.settings.setRobotVisible(it) }
                SliderRow(stringResource(R.string.set_mouse_speed), s.mouseSpeed, 0.4f..3f, "x%.1f".format(s.mouseSpeed)) { Graph.settings.setMouseSpeed(it) }
                LabeledSwitch(stringResource(R.string.set_show_ai), s.showAiSpeech) { Graph.settings.setShowAiSpeech(it) }
                SliderRow(stringResource(R.string.set_bubble_secs), s.bubbleSeconds.toFloat(), 2f..15f, "${s.bubbleSeconds} s") { Graph.settings.setBubbleSeconds(it.toInt()) }
            }
            Section(stringResource(R.string.safety)) {
                LabeledSwitch(stringResource(R.string.set_confirm_sensitive), s.confirmSensitive, stringResource(R.string.set_confirm_sensitive_hint)) { Graph.settings.setConfirmSensitive(it) }
                SliderRow(stringResource(R.string.set_max_session), s.maxSessionMin.toFloat(), 0f..480f, if (s.maxSessionMin == 0) "∞" else "${s.maxSessionMin} min") { Graph.settings.setMaxSessionMin((it / 5).toInt() * 5) }
                LabeledSwitch(stringResource(R.string.set_fs_outside), s.fsOutside, stringResource(R.string.set_fs_outside_hint)) { Graph.settings.setFsOutside(it) }
                LabeledSwitch(stringResource(R.string.set_shell), s.shellEnabled, stringResource(R.string.set_shell_hint)) { if (it) confirmShell = 1 else { Graph.settings.setShellEnabled(false); Graph.settings.setShellDouble(false) } }
                if (s.shellEnabled) LabeledSwitch(stringResource(R.string.set_shell_noask), s.shellDouble, stringResource(R.string.set_shell_noask_hint)) { if (it) confirmDouble = 1 else Graph.settings.setShellDouble(false) }
            }
            Section(stringResource(R.string.data)) {
                OutlinedButton(onClick = { McpForegroundService.rotateToken() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.rotate_token)) }
                OutlinedButton(onClick = { Graph.log.clear() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.clear_log)) }
                OutlinedButton(onClick = { go(Screens.WIZARD) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.reopen_wizard)) }
                OutlinedButton(onClick = { go(Screens.WELCOME) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.reopen_welcome)) }
                OutlinedButton(onClick = { go(Screens.ALPHA) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.alpha_test)) }
                OutlinedButton(onClick = { go(Screens.ABOUT) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.about)) }
            }
        }
    }
    if (confirmShell > 0) AlertDialog(onDismissRequest = { confirmShell = 0 },
        title = { Text(stringResource(R.string.set_shell)) }, text = { Text(stringResource(if (confirmShell == 1) R.string.shell_confirm_1 else R.string.shell_confirm_2)) },
        confirmButton = { TextButton(onClick = { if (confirmShell == 1) confirmShell = 2 else { Graph.settings.setShellEnabled(true); confirmShell = 0 } }) { Text(stringResource(R.string.confirm)) } },
        dismissButton = { TextButton(onClick = { confirmShell = 0 }) { Text(stringResource(R.string.cancel)) } })
    if (confirmDouble > 0) AlertDialog(onDismissRequest = { confirmDouble = 0 },
        title = { Text(stringResource(R.string.set_shell_noask)) }, text = { Text(stringResource(if (confirmDouble == 1) R.string.shell_noask_1 else R.string.shell_noask_2)) },
        confirmButton = { TextButton(onClick = { if (confirmDouble == 1) confirmDouble = 2 else { Graph.settings.setShellDouble(true); confirmDouble = 0 } }) { Text(stringResource(R.string.confirm)) } },
        dismissButton = { TextButton(onClick = { confirmDouble = 0 }) { Text(stringResource(R.string.cancel)) } })
}
