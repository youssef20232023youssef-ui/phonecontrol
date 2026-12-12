package com.phonecontrol.ui

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import com.phonecontrol.Graph
import com.phonecontrol.control.ShizukuShell

object Screens { const val WELCOME = 0; const val LANGUAGE = 1; const val WIZARD = 2; const val HOME = 3; const val CONNECTIONS = 4; const val SETTINGS = 5; const val ALPHA = 6; const val ABOUT = 7 }

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ShizukuShell.init(applicationContext)
        setContent { PcTheme { App() } }
    }
}

@Composable
fun App() {
    val settings by Graph.settings.state.collectAsState()
    var screen by rememberSaveable { mutableIntStateOf(-1) }
    LaunchedEffect(settings.loaded) { if (settings.loaded && screen == -1) screen = if (settings.onboarded) Screens.HOME else Screens.WELCOME }
    if (screen == -1) { Box(Modifier.fillMaxSize().background(Bg)); return }
    val go = { s: Int -> screen = s }
    BackHandler(enabled = screen != Screens.HOME && screen != Screens.WELCOME) {
        screen = when (screen) { Screens.LANGUAGE -> Screens.WELCOME; Screens.WIZARD -> if (settings.onboarded) Screens.HOME else Screens.LANGUAGE; else -> Screens.HOME }
    }
    when (screen) {
        Screens.WELCOME -> WelcomeScreen(onStart = { go(Screens.LANGUAGE) }, onSkip = if (settings.onboarded) ({ go(Screens.HOME) }) else null)
        Screens.LANGUAGE -> LanguageScreen(onDone = { go(Screens.WIZARD) })
        Screens.WIZARD -> WizardScreen(onFinish = { Graph.settings.setOnboarded(true); go(Screens.HOME) }, onBack = { go(if (settings.onboarded) Screens.HOME else Screens.LANGUAGE) })
        Screens.HOME -> HomeScreen(go)
        Screens.CONNECTIONS -> ConnectionsScreen(onBack = { go(Screens.HOME) })
        Screens.SETTINGS -> SettingsScreen(go)
        Screens.ALPHA -> AlphaTestScreen(onBack = { go(Screens.SETTINGS) })
        Screens.ABOUT -> AboutScreen(onBack = { go(Screens.SETTINGS) })
    }
}
