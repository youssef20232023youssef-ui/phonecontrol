package com.phonecontrol.data

import android.content.Context
import android.content.res.Configuration
import com.phonecontrol.Graph
import java.util.Locale

/** Resolves strings in the language selected inside the app, also for Services/overlays that have no Activity locale. */
object L {
    fun ctx(base: Context): Context {
        val lang = Graph.settings.state.value.language
        if (lang == "system") return base
        val cfg = Configuration(base.resources.configuration)
        val loc = Locale(lang)
        cfg.setLocale(loc)
        cfg.setLayoutDirection(loc)
        return base.createConfigurationContext(cfg)
    }
    fun s(base: Context, id: Int, vararg a: Any): String = ctx(base).getString(id, *a)
    fun isRtl(base: Context): Boolean = ctx(base).resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
}
