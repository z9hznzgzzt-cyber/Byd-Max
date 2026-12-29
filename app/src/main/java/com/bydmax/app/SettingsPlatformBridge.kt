package com.bydmax.app

import android.content.Context

/**
 * Ponte pública enxuta para expor helpers package-private legados (`HomeMode`, `ValetManager`,
 * `ValetUi`, `ThemeManager`) à tela Compose de Configurações (`com.bydmax.app.ui.settings`).
 */
object SettingsPlatformBridge {
    @JvmStatic
    fun isFullscreen(theme: ThemeManager): Boolean = theme.fullscreen()

    @JvmStatic
    fun isClock24h(theme: ThemeManager): Boolean = theme.clock() == ThemeManager.Clock.H24

    @JvmStatic
    fun setClock24h(theme: ThemeManager, is24h: Boolean) {
        theme.set(if (is24h) ThemeManager.Clock.H24 else ThemeManager.Clock.H12)
    }

    @JvmStatic
    fun isHomeEnabled(context: Context): Boolean = HomeMode.enabled(context)

    @JvmStatic
    fun setHomeEnabled(context: Context, enabled: Boolean): Boolean = HomeMode.set(context, enabled)

    @JvmStatic
    fun chooseSystemHome(context: Context) {
        HomeMode.choose(context)
    }

    @JvmStatic
    fun runGuardedByValet(activity: MainActivity, action: Runnable) {
        val valet = ValetManager.shared(activity)
        if (valet.isActive) {
            ValetUi.requireUnlock(activity, valet, action)
        } else {
            action.run()
        }
    }

    @JvmStatic
    fun openReleaseNotes(activity: MainActivity) {
        activity.releaseNotes()
    }
}
