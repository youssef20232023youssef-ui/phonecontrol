package com.phonecontrol.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat
import com.phonecontrol.Graph
import com.phonecontrol.R

@Composable
fun WelcomeScreen(onStart: () -> Unit, onSkip: (() -> Unit)?) {
    val ctx = LocalContext.current
    val icon = remember { android.graphics.BitmapFactory.decodeStream(ctx.assets.open("app_icon_512.png")).asImageBitmap() }
    Column(Modifier.fillMaxSize().background(Bg).systemBarsPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(icon, null, Modifier.size(84.dp).clip(RoundedCornerShape(20.dp)))
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.app_name), fontSize = 28.sp, color = Accent)
        Spacer(Modifier.weight(1f))
        RobotPreview(sizeDp = 230f, message = stringResource(R.string.welcome_bubble), greet = true)
        Spacer(Modifier.weight(1f))
        Text(stringResource(R.string.welcome_text), textAlign = TextAlign.Center, color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(16.dp))
        BigButton(stringResource(R.string.start), onClick = onStart)
        if (onSkip != null) TextButton(onClick = onSkip) { Text(stringResource(R.string.back)) }
    }
}

@Composable
fun LanguageScreen(onDone: () -> Unit) {
    val s by Graph.settings.state.collectAsState()
    fun apply(code: String) {
        Graph.settings.setLanguage(code)
        AppCompatDelegate.setApplicationLocales(if (code == "system") LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(code))
    }
    ScreenScaffold(stringResource(R.string.choose_language), null) {
        Column(Modifier.padding(16.dp)) {
            listOf("ar" to "العربية", "en" to "English", "system" to stringResource(R.string.lang_system)).forEach { (code, label) ->
                OutlinedButton(onClick = { apply(code) }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(56.dp),
                    colors = if (s.language == code) ButtonDefaults.outlinedButtonColors(containerColor = Surface, contentColor = Accent) else ButtonDefaults.outlinedButtonColors()) {
                    Text((if (s.language == code) "● " else "○ ") + label, fontSize = 17.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
            BigButton(stringResource(R.string.next), onClick = onDone)
        }
    }
}
