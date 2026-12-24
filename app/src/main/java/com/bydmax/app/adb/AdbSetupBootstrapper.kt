package com.bydmax.app.adb

import android.os.Build

/**
 * Bootstrap pós-conexão ADB (100% puro ADB, zero Cluster):
 * - Concede SOMENTE permissões declaradas no `AndroidManifest.xml` do BYD Max.
 * - Ajusta appops essenciais (`SYSTEM_ALERT_WINDOW`, `PROJECT_MEDIA`).
 * - Aplica whitelists de energia, netpolicy e tráfego BYD.
 * - Faz merge seguro de `enabled_notification_listeners` e `enabled_accessibility_services`
 *   preservando quaisquer serviços já ativos na central.
 *
 * Exclui deliberadamente: `chmod -R 777`, `pm install -r -i com.android.vending`,
 * `oom_score_adj = -1000`, `stop/start adbd` e permissões não declaradas.
 */
object AdbSetupBootstrapper {
    const val PACKAGE_NAME = "com.bydmax.app"
    const val MEDIA_COMPONENT = "$PACKAGE_NAME/$PACKAGE_NAME.MediaAccess"
    const val ACCESSIBILITY_COMPONENT = "$PACKAGE_NAME/$PACKAGE_NAME.DockAccessibilityService"
    const val KEY_NOTIFICATION_LISTENERS = "enabled_notification_listeners"
    const val KEY_ACCESSIBILITY_SERVICES = "enabled_accessibility_services"

    /** Permissões declaradas no `AndroidManifest.xml` que podem ser concedidas via `pm grant`. */
    val DECLARED_RUNTIME_AND_PRIV_PERMISSIONS: List<String> = listOf(
        "android.permission.WRITE_SECURE_SETTINGS",
        "android.permission.POST_NOTIFICATIONS",
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_BACKGROUND_LOCATION",
        "android.permission.BLUETOOTH_CONNECT",
        "android.permission.BYDAUTO_BODYWORK_COMMON",
        "android.permission.BYDAUTO_BODYWORK_GET",
        "android.permission.BYDAUTO_SPEED_COMMON",
        "android.permission.BYDAUTO_SPEED_GET",
        "android.permission.BYDAUTO_ENERGY_COMMON",
        "android.permission.BYDAUTO_ENERGY_GET",
        "android.permission.BYDAUTO_CHARGING_COMMON",
        "android.permission.BYDAUTO_CHARGING_GET",
        "android.permission.BYDAUTO_GEARBOX_COMMON",
        "android.permission.BYDAUTO_GEARBOX_GET",
        "android.permission.BYDAUTO_INSTRUMENT_COMMON",
        "android.permission.BYDAUTO_INSTRUMENT_GET",
        "android.permission.BYDAUTO_AC_COMMON",
        "android.permission.BYDAUTO_AC_GET",
        "android.permission.BYDAUTO_DOOR_LOCK_COMMON",
        "android.permission.BYDAUTO_DOOR_LOCK_GET",
        "android.permission.BYDAUTO_SETTING_COMMON",
        "android.permission.BYDAUTO_SETTING_GET",
        "android.permission.BYDAUTO_PANORAMA_COMMON",
        "android.permission.BYDAUTO_PANORAMA_GET",
        "android.permission.BYDAUTO_STATISTIC_COMMON",
        "android.permission.BYDAUTO_STATISTIC_GET",
    )

    val APPOPS_LIST: List<String> = listOf(
        "SYSTEM_ALERT_WINDOW",
        "PROJECT_MEDIA",
    )

    /** Mescla um componente numa lista separada por `:` preservando entradas existentes. */
    fun mergeComponentList(currentRaw: String?, component: String): String {
        val cleaned = currentRaw?.trim().orEmpty()
        if (cleaned.isEmpty() || cleaned == "null") return component
        if (!cleaned.matches(Regex("[a-zA-Z0-9_.$/:]+"))) {
            return component
        }
        val shortName = component.replace("/$PACKAGE_NAME.", "/.")
        for (item in cleaned.split(':')) {
            if (item == component || item == shortName) return cleaned
        }
        return "$cleaned:$component"
    }

    data class StepOutcome(
        val status: AdbStepStatus,
        val detail: String,
    )

    fun grantDeclaredPermissions(
        session: AdbSession,
        permissions: List<String> = DECLARED_RUNTIME_AND_PRIV_PERMISSIONS,
    ): StepOutcome {
        val granted = mutableListOf<String>()
        val failed = mutableListOf<String>()
        for (perm in permissions) {
            val res = session.runShell("pm grant $PACKAGE_NAME $perm")
            val short = perm.substringAfterLast('.')
            if (res.isSuccess) {
                granted.add(short)
            } else {
                val msg = (res.stderr.ifBlank { res.stdout }).lowercase()
                // Permissões opcionais de API mais nova/antiga ou não suportadas pelo OEM são apenas anotadas.
                val ignorable = msg.contains("unknown permission") ||
                    msg.contains("not a changeable permission") ||
                    msg.contains("neither user")
                if (!ignorable) {
                    failed.add("$short: ${res.stderr.ifBlank { res.stdout }.take(40)}")
                }
            }
        }
        val writeSecureOk = granted.contains("WRITE_SECURE_SETTINGS") ||
            failed.none { it.startsWith("WRITE_SECURE_SETTINGS") }
        return if (failed.isEmpty() && writeSecureOk) {
            StepOutcome(
                status = AdbStepStatus.PASS,
                detail = "${granted.size} permissões verificadas/concedidas (somente declaradas no Manifest).",
            )
        } else {
            val sample = failed.take(3).joinToString("; ")
            StepOutcome(
                status = AdbStepStatus.FAIL,
                detail = "Falha em ${failed.size} permissão(ões): $sample",
            )
        }
    }

    fun configureAppOps(
        session: AdbSession,
        sdkInt: Int = Build.VERSION.SDK_INT,
        ops: List<String> = APPOPS_LIST,
    ): StepOutcome {
        val ok = mutableListOf<String>()
        val failed = mutableListOf<String>()
        for (op in ops) {
            val res = session.runShell("appops set $PACKAGE_NAME $op allow")
            if (res.isSuccess) {
                ok.add(op)
            } else {
                // Em alguns firmwares antigos, PROJECT_MEDIA pode retornar erro não fatal.
                if (op == "SYSTEM_ALERT_WINDOW") {
                    failed.add("$op: ${res.stderr.ifBlank { res.stdout }.take(40)}")
                }
            }
        }
        if (sdkInt >= 30) {
            // Tentativa compatível --uid apenas quando suportado (não falha a etapa se ausente).
            session.runShell("appops set --uid $PACKAGE_NAME MANAGE_EXTERNAL_STORAGE allow")
        }
        return if (failed.isEmpty() && ok.contains("SYSTEM_ALERT_WINDOW")) {
            StepOutcome(
                status = AdbStepStatus.PASS,
                detail = "AppOps liberados: ${ok.joinToString(", ")}.",
            )
        } else {
            StepOutcome(
                status = AdbStepStatus.FAIL,
                detail = failed.joinToString("; ").ifBlank { "SYSTEM_ALERT_WINDOW não confirmado." },
            )
        }
    }

    fun configureBatteryAndNetwork(session: AdbSession, uid: Int): StepOutcome {
        val errors = mutableListOf<String>()
        val idle = session.runShell("dumpsys deviceidle whitelist +$PACKAGE_NAME")
        if (!idle.isSuccess) {
            errors.add("deviceidle: ${idle.stderr.ifBlank { idle.stdout }.take(40)}")
        }
        if (uid > 0) {
            val rmBlack = session.runShell("cmd netpolicy remove restrict-background-blacklist $uid")
            val addWhite = session.runShell("cmd netpolicy add restrict-background-whitelist $uid")
            if (!rmBlack.isSuccess && !addWhite.isSuccess) {
                errors.add("netpolicy indisponível")
            }
            // Específico BYD: se o provider não existir no firmware/emulador, não derruba o checklist.
            session.runShell(
                "content update --uri content://com.byd.trafficprovider/traffic --bind pk_permit:i:0 --where \"pk_uid=$uid\"",
            )
        }
        return if (errors.isEmpty()) {
            StepOutcome(
                status = AdbStepStatus.PASS,
                detail = "Whitelist de energia e rede aplicada (uid=$uid).",
            )
        } else {
            StepOutcome(
                status = AdbStepStatus.FAIL,
                detail = errors.joinToString("; "),
            )
        }
    }

    fun configureAccessibilityAndMedia(session: AdbSession): StepOutcome {
        val errors = mutableListOf<String>()

        // 1. NotificationListener (MediaAccess)
        session.runShell("cmd notification allow_listener $MEDIA_COMPONENT")
        val oldListeners = session.runShell("settings get secure $KEY_NOTIFICATION_LISTENERS")
        if (oldListeners.isSuccess) {
            val nextListeners = mergeComponentList(oldListeners.stdout, MEDIA_COMPONENT)
            if (nextListeners != oldListeners.stdout.trim()) {
                val put = session.runShell("settings put secure $KEY_NOTIFICATION_LISTENERS '$nextListeners'")
                if (!put.isSuccess) {
                    errors.add("listeners: ${put.stderr.ifBlank { put.stdout }.take(40)}")
                }
            }
        } else {
            errors.add("ler listeners: ${oldListeners.stderr.take(40)}")
        }

        // 2. AccessibilityService (DockAccessibilityService) preservando serviços existentes
        val oldAccess = session.runShell("settings get secure $KEY_ACCESSIBILITY_SERVICES")
        if (oldAccess.isSuccess) {
            val nextAccess = mergeComponentList(oldAccess.stdout, ACCESSIBILITY_COMPONENT)
            if (nextAccess != oldAccess.stdout.trim()) {
                val put = session.runShell("settings put secure $KEY_ACCESSIBILITY_SERVICES '$nextAccess'")
                if (!put.isSuccess) {
                    errors.add("accessibility: ${put.stderr.ifBlank { put.stdout }.take(40)}")
                }
            }
            val enable = session.runShell("settings put secure accessibility_enabled 1")
            if (!enable.isSuccess) {
                errors.add("accessibility_enabled: ${enable.stderr.ifBlank { enable.stdout }.take(40)}")
            }
        } else {
            errors.add("ler accessibility: ${oldAccess.stderr.take(40)}")
        }

        return if (errors.isEmpty()) {
            StepOutcome(
                status = AdbStepStatus.PASS,
                detail = "MediaAccess e DockAccessibilityService ativos (serviços existentes preservados).",
            )
        } else {
            StepOutcome(
                status = AdbStepStatus.FAIL,
                detail = errors.joinToString("; "),
            )
        }
    }
}
