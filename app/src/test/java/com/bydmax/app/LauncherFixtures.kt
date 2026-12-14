package com.bydmax.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows.shadowOf

internal object LauncherFixtures {
    val names = listOf("Agenda","Câmera","Música","Navegação")
    fun id(i: Int) = "test.apps$i/test.apps$i.Main"
    fun install(i: Int, label: String) {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val pm = shadowOf(app.packageManager)
        val component = ComponentName.unflattenFromString(id(i))!!
        val info = pm.addActivityIfNotPresent(component)
        info.exported = true
        info.enabled = true
        info.nonLocalizedLabel = label
        info.icon = listOf(
            android.R.drawable.ic_menu_agenda,
            android.R.drawable.ic_menu_camera,
            android.R.drawable.ic_media_play,
            android.R.drawable.ic_menu_directions,
        )[i % 4]
        pm.addOrUpdateActivity(info)
        pm.addIntentFilterForActivity(component,IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        })
    }

    fun setup() = names.forEachIndexed(::install)

    fun await(condition: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        error("Launcher não terminou de carregar")
    }
}
