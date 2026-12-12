package com.phonecontrol.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.phonecontrol.R

@Composable
fun AlphaTestScreen(onBack: () -> Unit) {
    var result by remember { mutableStateOf<Boolean?>(null) }
    var handle by remember { mutableStateOf<RobotHandle?>(null) }
    ScreenScaffold(stringResource(R.string.alpha_test), onBack) {
        Column(Modifier.padding(14.dp)) {
            Text(stringResource(R.string.alpha_hint))
            Spacer(Modifier.height(8.dp))
            // The robot is drawn over a loud checkerboard: if transparency works you see the checkerboard around/through him.
            RobotPreview(sizeDp = 300f, testBackground = true, onAlpha = { result = it }, onHandle = { handle = it })
            Spacer(Modifier.height(8.dp))
            Button(onClick = { handle?.web?.probeAlpha() }) { Text(stringResource(R.string.alpha_probe)) }
            result?.let { Text(stringResource(if (it) R.string.alpha_ok else R.string.alpha_fail), color = if (it) Ok else Bad) }
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    ScreenScaffold(stringResource(R.string.about), onBack) {
        Column(Modifier.padding(14.dp)) {
            Text(stringResource(R.string.about_text))
        }
    }
}
