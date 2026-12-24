package com.bydmax.app.adb

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/** Resultado da abertura das ferramentas de desenvolvimento da BYD. */
sealed class BydLaunchResult {
    data class Opened(val target: String) : BydLaunchResult()
    data object FallbackDevSettings : BydLaunchResult()
    data object Unavailable : BydLaunchResult()
}

/**
 * Helper nativo (sem WebView) que unifica a abertura do painel `com.byd.byddevelopmenttools`
 * tentando na ordem: `MainActivity` → `FactoryActivity` → `VerificationActivity`,
 * passando `Development.verify.requestCode = 1`, e oferece fallback para as
 * Opções do Desenvolvedor do Android.
 *
 * Também expõe o atalho opcional para `com.byd.appstartmanagement.frame.AppStartManagement`.
 */
object BydDevToolsLauncher {
    const val DEV_TOOLS_PACKAGE = "com.byd.byddevelopmenttools"
    const val EXTRA_VERIFY_REQUEST_CODE = "Development.verify.requestCode"
    const val VERIFY_REQUEST_CODE_VALUE = 1

    val DEV_TOOLS_COMPONENTS: List<Pair<String, String>> = listOf(
        DEV_TOOLS_PACKAGE to "$DEV_TOOLS_PACKAGE.MainActivity",
        DEV_TOOLS_PACKAGE to "$DEV_TOOLS_PACKAGE.FactoryActivity",
        DEV_TOOLS_PACKAGE to "$DEV_TOOLS_PACKAGE.VerificationActivity",
    )

    const val AUTOSTART_PACKAGE = "com.byd.appstartmanagement"
    const val AUTOSTART_ACTIVITY = "com.byd.appstartmanagement.frame.AppStartManagement"

    @JvmStatic
    fun isDevToolsInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(DEV_TOOLS_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    @JvmStatic
    fun isAppStartMgmtInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(AUTOSTART_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    @JvmStatic
    fun buildDevToolsIntent(pkg: String, cls: String): Intent =
        Intent().apply {
            component = ComponentName(pkg, cls)
            putExtra(EXTRA_VERIFY_REQUEST_CODE, VERIFY_REQUEST_CODE_VALUE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    @JvmStatic
    fun openBydDevTools(context: Context): BydLaunchResult {
        for ((pkg, cls) in DEV_TOOLS_COMPONENTS) {
            val intent = buildDevToolsIntent(pkg, cls)
            val started = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (started) {
                return BydLaunchResult.Opened(cls.substringAfterLast('.'))
            }
        }
        val devFallback = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallbackOk = runCatching {
            context.startActivity(devFallback)
            true
        }.getOrDefault(false)
        return if (fallbackOk) BydLaunchResult.FallbackDevSettings else BydLaunchResult.Unavailable
    }

    @JvmStatic
    fun openAppStartManagement(context: Context): Boolean {
        val intent = Intent().apply {
            component = ComponentName(AUTOSTART_PACKAGE, AUTOSTART_ACTIVITY)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
