package com.bydmax.app.flags

import java.util.concurrent.atomic.AtomicBoolean

object DashboardFeatureFlags {
    private const val DEFAULT_APPS_COMPOSE_ENABLED = false
    private val appsComposeEnabled = AtomicBoolean(DEFAULT_APPS_COMPOSE_ENABLED)

    @JvmStatic
    fun isAppsComposeEnabled(): Boolean = appsComposeEnabled.get()

    @JvmStatic
    fun setAppsComposeEnabled(enabled: Boolean) {
        appsComposeEnabled.set(enabled)
    }

    @JvmStatic
    fun reset() {
        appsComposeEnabled.set(DEFAULT_APPS_COMPOSE_ENABLED)
    }
}
