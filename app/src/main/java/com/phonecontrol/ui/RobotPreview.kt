package com.phonecontrol.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.phonecontrol.Graph
import com.phonecontrol.robot.RobotController
import com.phonecontrol.robot.RobotStateMachine
import com.phonecontrol.robot.RobotWebView
import org.json.JSONObject

class RobotHandle(val web: RobotWebView, val controller: RobotController)

/** The REAL robot (supplied WebM clips through the same transparent player) shown inside the app. */
@Composable
fun RobotPreview(
    sizeDp: Float, modifier: Modifier = Modifier, message: String? = null, greet: Boolean = false, testBackground: Boolean = false,
    onAlpha: ((Boolean) -> Unit)? = null, onHandle: ((RobotHandle) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val density = ctx.resources.displayMetrics.density
    val hasBubble = message != null
    // layout in dp: robot at the bottom-right, bubble above-left (tail "right")
    val bs = sizeDp / 640f * 0.8f
    val bw = 960 * bs; val bh = 480 * bs
    val s = sizeDp / 640f
    val tipX = 833f * bs; val tipY = 428f * bs
    val headX = 316f * s; val headY = 134f * s - 6f
    val bxRel = headX - tipX; val byRel = headY - tipY
    val left = if (hasBubble) minOf(0f, bxRel) else 0f
    val top = if (hasBubble) minOf(0f, byRel) else 0f
    val right = if (hasBubble) maxOf(sizeDp, bxRel + bw) else sizeDp
    val bottom = sizeDp
    val totalW = right - left; val totalH = bottom - top

    val web = remember { RobotWebView(ctx, "robot") }
    val controller = remember { RobotController(Graph.scope, web, RobotStateMachine(ctx), autoSleep = false) }
    var ready by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        web.onReady = { ready = true }
        web.onAlpha = { onAlpha?.invoke(it) }
        onHandle?.invoke(RobotHandle(web, controller))
        onDispose { controller.stop(); web.destroy() }
    }
    LaunchedEffect(ready, sizeDp, hasBubble, testBackground) {
        if (!ready) return@LaunchedEffect
        web.layout(JSONObject()
            .put("robot", JSONObject().put("x", -left).put("y", -top).put("size", sizeDp))
            .put("bubble", JSONObject().put("x", bxRel - left).put("y", byRel - top).put("scale", bs))
            .put("side", "right").put("testbg", testBackground))
    }
    LaunchedEffect(ready, greet) { if (ready && greet) { controller.request("greeting", then = "idle", fx = "sparkle", fxMs = 3500) } else if (ready) controller.request("idle") }
    LaunchedEffect(ready, message) {
        if (ready && message != null) { kotlinx.coroutines.delay(500); controller.say(message, 3_600_000L) }
    }
    Box(modifier.size(Dp(totalW).coerceAtLeast(40.dp), Dp(totalH).coerceAtLeast(40.dp))) {
        AndroidView(factory = { web.view }, modifier = Modifier.size(Dp(totalW).coerceAtLeast(40.dp), Dp(totalH).coerceAtLeast(40.dp)))
    }
}
