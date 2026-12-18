package com.bydmax.app

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import java.lang.reflect.Modifier
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import com.bydmax.app.VehicleCapabilities.Operation
import com.bydmax.app.VehicleSignalCatalog as Signal

internal object AutomationCommands {
    private const val ENERGY_DEVICE = "energy.BYDAutoEnergyDevice"
    private val climate = mapOf(AutomationKind.AC to Operation.AC_POWER, AutomationKind.TEMP to Operation.DRIVER, AutomationKind.FAN to Operation.FAN)
    private val setters = mapOf(AutomationKind.WINDOW to "setBodyWindowCtrlState", AutomationKind.LOCK to "setDoorLock",
        AutomationKind.REGEN to "setEnergyFeedback", AutomationKind.ROTATION to "setPadRotation", AutomationKind.SOC_TARGET to "setSOCTarget")

    fun supported(context: Context, step: AutomationStep, effect: Boolean, v: VehicleSnapshot?): Boolean {
        if (VehicleCommandController.shared.demo) return true
        if (!effect) return when (step.kind) {
            AutomationKind.BATTERY -> v?.battery != null
            AutomationKind.LOCATION, AutomationKind.ENTER_PARK, AutomationKind.SESSION_START_PARK -> true
            else -> step.signal()?.let { v?.value(it) } != null
        }
        climate[step.kind]?.let { return v?.controls?.containsKey(it) == true }
        if (step.kind in listOf(AutomationKind.ENERGY, AutomationKind.SOC_TARGET) && v?.fuel == null && v?.fuelRange == null)
            return false
        return when (step.kind) {
            AutomationKind.WINDOW -> VehicleCapabilities.flag(context, "CAR_WINDOW") == 1 &&
                (if (step.area == 0) (1..4) else step.area..step.area).all {
                    v?.value(Signal.valueOf("WINDOW$it")) != null
                }
            AutomationKind.ROTATION -> VehicleCapabilities.flag(context, "ROTATION") == 1
            AutomationKind.LOCK -> v?.value(Signal.LOCK_STATUS) != null && VehicleCapabilities.flag(context, "CAR_SETTINGS") == 1
            AutomationKind.LIGHT_OFF -> VehicleCapabilities.flag(context, "READING_LIGHT") == 1 ||
                VehicleCapabilities.flag(context, "CAR_SETTINGS") == 1
            AutomationKind.MOVE_DOOR -> VehicleCapabilities.flag(context, if (step.area == 6) "ELECTRIC_BACK_DOOR" else "ELECTRIC_DOOR") == 1 &&
                v?.value(step.copy(kind = AutomationKind.DOOR).signal()) != null
            AutomationKind.REGEN, AutomationKind.SOC_TARGET, AutomationKind.DRIVE, AutomationKind.ENERGY ->
                VehicleCapabilities.flag(context, "CAR_SETTINGS") == 1 && when (step.kind) {
                    AutomationKind.ENERGY -> v?.value(Signal.ENERGY) != null
                    AutomationKind.DRIVE -> v?.value(Signal.DRIVE) != null
                    AutomationKind.REGEN -> v?.value(Signal.REGEN) != null
                    else -> true
                }
            else -> true
        }
    }

    fun execute(app: Context, step: AutomationStep, epoch: Long, active: () -> Boolean): String {
        val c = VehicleCommandController.shared
        fun ready() = !c.demo && epoch == c.epoch() && active()
        if (!ready()) throw BydCommandPort.Blocked("Sessão inativa")
        if (!supported(app, step, true, c.current)) throw UnsupportedOperationException()
        val n = step.value
        climate[step.kind]?.let { op ->
            val completion = CompletableFuture<Pair<CommandResult, String>>()
            VehicleFeed.from(app).climate(op, n, { ready() }) { status, msg -> completion.complete(status to msg) }
            val (status, msg) = completion.get(4, TimeUnit.SECONDS)
            if (status == CommandResult.BLOCKED) throw BydCommandPort.Blocked(msg)
            check(status == CommandResult.CONFIRMED) { msg }
            return msg
        }
        when (step.kind) {
            AutomationKind.NOTICE -> return step.text
            AutomationKind.ADB_BRIGHTNESS, AutomationKind.CLOSE -> LocalAdbClient("127.0.0.1", 5555, app.noBackupFilesDir).use {
                it.connect()
                if (!ready()) throw BydCommandPort.Blocked("Sessão inativa")
                if (step.kind == AutomationKind.CLOSE) it.stopLauncherApp(app, step.text)
                else it.run("settings put system screen_brightness $n")
            }
            AutomationKind.VOLUME -> {
                val audio = app.getSystemService(AudioManager::class.java) ?: throw UnsupportedOperationException()
                if (audio.isVolumeFixed) throw UnsupportedOperationException()
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * n / 100, 0)
            }
            AutomationKind.PLAY, AutomationKind.OPEN, AutomationKind.RADIO, AutomationKind.BLUETOOTH -> {
                if (step.kind.app && step.text.isNotEmpty()) {
                    val intent = app.packageManager.getLaunchIntentForPackage(step.text)
                        ?: throw UnsupportedOperationException()
                    app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    if (step.kind.mediaSource) Thread.sleep(500) // aguarda a sessão de mídia
                }
                if (step.kind != AutomationKind.OPEN) {
                    if (!ready()) throw BydCommandPort.Blocked("Sessão inativa")
                    val audio = app.getSystemService(AudioManager::class.java) ?: throw UnsupportedOperationException()
                    for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
                        audio.dispatchMediaKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PLAY))
                }
            }
            else -> {
                val repo = BydVehicleRepository(app)
                if (step.kind !in setters) return optional(repo, step, ::ready)
                val caps = VehicleCapabilities.detect(app, repo)
                caps.discover(repo)
                val setter = if (step.kind == AutomationKind.WINDOW && step.area == 0) "setAllWindowState" else setters[step.kind]
                val cmd = caps.commands.find { it.setter.name == setter &&
                    (setter != "setBodyWindowCtrlState" || it.area == step.area) } ?: throw UnsupportedOperationException()
                return cmd.send(n, { ready() }, true)
            }
        }
        return step.summary()
    }

    // Sem inferir códigos de escrita a partir do índice do botão ou de FeatureId.
    private fun optional(repo: BydVehicleRepository, step: AutomationStep, active: () -> Boolean): String {
        val trunk = step.area == 6
        val (device, name, constant) = when (step.kind) {
            AutomationKind.LIGHT_OFF -> Triple(VehicleCapabilities.SET, "turnOffInsideLight", "")
            AutomationKind.DRIVE -> Triple(ENERGY_DEVICE, "setOperationMode",
                "OPERATION_MODE_" + listOf("ECO", "NORMAL", "SPORT")[step.value])
            AutomationKind.ENERGY -> Triple(ENERGY_DEVICE, "setEnergyMode",
                "ENERGY_MODE_" + listOf("", "EV", "EV_ONLY", "HEV")[step.value])
            AutomationKind.MOVE_DOOR -> Triple(VehicleCapabilities.BODY,
                if (trunk) "setBackDoorCtrlState" else "setDoorCtrlState",
                (if (trunk) "BACK_DOOR_CTRL_STATE_" else "DOOR_CTRL_STATE_") + if (step.value == 1) "OPEN" else "CLOSE")
            else -> throw UnsupportedOperationException()
        }
        val target = repo.device(device) ?: throw UnsupportedOperationException()
        val args = mutableListOf<Int>()
        if (step.kind == AutomationKind.LIGHT_OFF) {
            require(step.value in 1..2)
            args.add(step.value)
        }
        if (step.kind == AutomationKind.MOVE_DOOR && !trunk) args.add(step.area)
        if (constant.isNotEmpty()) {
            val field = target.javaClass.fields.find { it.name == constant && it.type == Integer.TYPE &&
                Modifier.isStatic(it.modifiers) && Modifier.isFinal(it.modifiers) } ?: throw UnsupportedOperationException()
            args.add(field.getInt(null))
        }
        fun resolve() = target.javaClass.methods.find { it.name == name && !Modifier.isStatic(it.modifiers) &&
            it.parameterTypes.toList() == List(args.size) { Integer.TYPE } &&
            it.returnType in listOf(Integer.TYPE, Void.TYPE) }
        val method = resolve() ?: run {
            if (step.kind != AutomationKind.LIGHT_OFF) throw UnsupportedOperationException()
            args.clear()
            resolve() ?: throw UnsupportedOperationException()
        }
        fun scalar(path: String, getter: String): Double? {
            val d = repo.device(path) ?: return null
            return (d.javaClass.getMethod(getter).invoke(d) as? Number)?.toDouble()
        }
        val start = SystemClock.elapsedRealtimeNanos()
        val gear = scalar("gearbox.BYDAutoGearboxDevice", "getGearboxAutoModeType")
        val speed = scalar("speed.BYDAutoSpeedDevice", "getCurrentSpeed")
        val decision = SafetyGate.bodywork(!active(), true, gear, speed, SystemClock.elapsedRealtimeNanos() - start)
        if (decision != SafetyGate.Decision.ALLOWED) throw BydCommandPort.Blocked(decision.message)
        val raw = method.invoke(target, *args.toTypedArray())
        if (raw == -2147482648) throw UnsupportedOperationException()
        check(raw == null || raw == 0) { "Retorno HAL $raw" }
        return name
    }
}
