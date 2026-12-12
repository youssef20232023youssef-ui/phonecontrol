package com.phonecontrol.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(Surface).padding(14.dp)) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Accent)
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
fun StatusRow(label: String, ok: Boolean, actionLabel: String? = null, hint: String? = null, onFix: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (ok) "✔" else "✖", color = if (ok) Ok else Bad, fontSize = 18.sp, modifier = Modifier.width(26.dp))
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 14.sp)
            if (hint != null) Text(hint, fontSize = 11.sp, color = Muted)
        }
        if (!ok && onFix != null && actionLabel != null) FilledTonalButton(onClick = onFix, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text(actionLabel, fontSize = 12.sp) }
    }
}

@Composable
fun BigButton(text: String, color: Color = Accent, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().height(64.dp), shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color(0xFF00232C))) { Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
}

@Composable
fun LabeledSwitch(label: String, checked: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(label, fontSize = 14.sp); if (hint != null) Text(hint, fontSize = 11.sp, color = Muted) }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, valueText: String, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row { Text(label, Modifier.weight(1f), fontSize = 14.sp); Text(valueText, color = Accent, fontSize = 14.sp) }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
fun ScreenScaffold(title: String, onBack: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Bg).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) TextButton(onClick = onBack) { Text("‹", fontSize = 28.sp) }
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp))
        }
        content()
    }
}
