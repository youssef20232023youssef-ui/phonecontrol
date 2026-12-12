package com.phonecontrol

import android.content.Context
import com.phonecontrol.control.ControlEngine
import com.phonecontrol.data.ActionLog
import com.phonecontrol.data.ClientStore
import com.phonecontrol.data.SettingsStore
import com.phonecontrol.overlay.OverlayManager
import com.phonecontrol.security.PermissionBroker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class RunStatus { IDLE, STARTING, RUNNING, STOPPING, ERROR }

data class RuntimeState(
    val status: RunStatus = RunStatus.IDLE,
    val url: String? = null,
    val tunnelUp: Boolean = false,
    val serverUp: Boolean = false,
    val error: String? = null,
    val connected: Int = 0,
)

/** Tiny manual service locator (see docs/DECISIONS.md: Hilt was dropped to keep the build deterministic). */
object Graph {
    lateinit var app: Context private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var settings: SettingsStore private set
    lateinit var log: ActionLog private set
    lateinit var clients: ClientStore private set
    lateinit var engine: ControlEngine private set
    lateinit var broker: PermissionBroker private set
    lateinit var overlay: OverlayManager private set

    private val _runtime = MutableStateFlow(RuntimeState())
    val runtime: StateFlow<RuntimeState> = _runtime
    fun updateRuntime(f: (RuntimeState) -> RuntimeState) { _runtime.value = f(_runtime.value) }

    fun init(ctx: Context) {
        app = ctx.applicationContext
        settings = SettingsStore(app, scope)
        log = ActionLog(app, scope)
        clients = ClientStore(app)
        overlay = OverlayManager(app)
        engine = ControlEngine(app)
        broker = PermissionBroker()
    }
}
