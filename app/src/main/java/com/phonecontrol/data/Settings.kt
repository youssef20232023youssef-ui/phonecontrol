package com.phonecontrol.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.security.SecureRandom
import android.util.Base64

private val Context.ds by preferencesDataStore("settings")

data class Settings(
    val language: String = "system",        // ar | en | system
    val onboarded: Boolean = false,
    val accessMode: String = "",            // shizuku | adb | accessibility | ""
    val mouseSizeDp: Float = 64f,
    val robotSizeDp: Float = 200f,
    val robotVisible: Boolean = true,
    val robotX: Int = -1,
    val robotY: Int = -1,
    val mouseSpeed: Float = 1f,
    val confirmSensitive: Boolean = true,
    val showAiSpeech: Boolean = true,
    val bubbleSeconds: Int = 6,
    val shellEnabled: Boolean = false,
    val shellDouble: Boolean = false,
    val fsOutside: Boolean = false,
    val maxSessionMin: Int = 120,
    val loaded: Boolean = false,
)

class SettingsStore(private val ctx: Context, private val scope: CoroutineScope) {
    private object K {
        val language = stringPreferencesKey("language")
        val onboarded = booleanPreferencesKey("onboarded")
        val accessMode = stringPreferencesKey("accessMode")
        val mouseSize = floatPreferencesKey("mouseSize")
        val robotSize = floatPreferencesKey("robotSize")
        val robotVisible = booleanPreferencesKey("robotVisible")
        val robotX = intPreferencesKey("robotX")
        val robotY = intPreferencesKey("robotY")
        val mouseSpeed = floatPreferencesKey("mouseSpeed")
        val confirmSensitive = booleanPreferencesKey("confirmSensitive")
        val showAiSpeech = booleanPreferencesKey("showAiSpeech")
        val bubbleSeconds = intPreferencesKey("bubbleSeconds")
        val shellEnabled = booleanPreferencesKey("shellEnabled")
        val shellDouble = booleanPreferencesKey("shellDouble")
        val fsOutside = booleanPreferencesKey("fsOutside")
        val maxSessionMin = intPreferencesKey("maxSessionMin")
        val token = stringPreferencesKey("token")
    }

    val state = MutableStateFlow(Settings())

    init {
        scope.launch {
            ctx.ds.data.collect { p ->
                val d = Settings()
                state.value = Settings(
                    language = p[K.language] ?: d.language,
                    onboarded = p[K.onboarded] ?: d.onboarded,
                    accessMode = p[K.accessMode] ?: d.accessMode,
                    mouseSizeDp = p[K.mouseSize] ?: d.mouseSizeDp,
                    robotSizeDp = p[K.robotSize] ?: d.robotSizeDp,
                    robotVisible = p[K.robotVisible] ?: d.robotVisible,
                    robotX = p[K.robotX] ?: d.robotX,
                    robotY = p[K.robotY] ?: d.robotY,
                    mouseSpeed = p[K.mouseSpeed] ?: d.mouseSpeed,
                    confirmSensitive = p[K.confirmSensitive] ?: d.confirmSensitive,
                    showAiSpeech = p[K.showAiSpeech] ?: d.showAiSpeech,
                    bubbleSeconds = p[K.bubbleSeconds] ?: d.bubbleSeconds,
                    shellEnabled = p[K.shellEnabled] ?: d.shellEnabled,
                    shellDouble = p[K.shellDouble] ?: d.shellDouble,
                    fsOutside = p[K.fsOutside] ?: d.fsOutside,
                    maxSessionMin = p[K.maxSessionMin] ?: d.maxSessionMin,
                    loaded = true,
                )
            }
        }
    }

    private fun <T> set(key: Preferences.Key<T>, v: T) { scope.launch { ctx.ds.edit { it[key] = v } } }

    fun setLanguage(v: String) = set(K.language, v)
    fun setOnboarded(v: Boolean) = set(K.onboarded, v)
    fun setAccessMode(v: String) = set(K.accessMode, v)
    fun setMouseSize(v: Float) = set(K.mouseSize, v)
    fun setRobotSize(v: Float) = set(K.robotSize, v)
    fun setRobotVisible(v: Boolean) = set(K.robotVisible, v)
    fun setRobotPos(x: Int, y: Int) { scope.launch { ctx.ds.edit { it[K.robotX] = x; it[K.robotY] = y } } }
    fun setMouseSpeed(v: Float) = set(K.mouseSpeed, v)
    fun setConfirmSensitive(v: Boolean) = set(K.confirmSensitive, v)
    fun setShowAiSpeech(v: Boolean) = set(K.showAiSpeech, v)
    fun setBubbleSeconds(v: Int) = set(K.bubbleSeconds, v)
    fun setShellEnabled(v: Boolean) = set(K.shellEnabled, v)
    fun setShellDouble(v: Boolean) = set(K.shellDouble, v)
    fun setFsOutside(v: Boolean) = set(K.fsOutside, v)
    fun setMaxSessionMin(v: Int) = set(K.maxSessionMin, v)

    private fun newToken(): String {
        val b = ByteArray(32); SecureRandom().nextBytes(b)
        return Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    suspend fun token(): String {
        val cur = ctx.ds.data.first()[K.token]
        if (!cur.isNullOrBlank()) return cur
        val t = newToken(); ctx.ds.edit { it[K.token] = t }; return t
    }

    suspend fun rotateToken(): String { val t = newToken(); ctx.ds.edit { it[K.token] = t }; return t }
}
