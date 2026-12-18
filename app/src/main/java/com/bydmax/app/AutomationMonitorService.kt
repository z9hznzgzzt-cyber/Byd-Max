package com.bydmax.app

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.*
import android.os.Looper
import java.util.function.Consumer

class AutomationMonitorService : Service(), LocationListener {
    companion object {
        private const val CHANNEL = "automation_monitor"
        private var running: AutomationMonitorService? = null
        private var visible = false

        fun needed(demo: Boolean, valet: Boolean, master: Boolean, enabled: Boolean) =
            !demo && (valet || master && enabled)

        private fun required(app: Context): Boolean {
            val store = LocalAutomationEngine.shared(app).store()
            return needed(VehicleCommandController.shared.demo, ValetManager.shared(app).isActive,
                store.isMasterEnabled, store.isMasterEnabled && store.listRules().any { it.enabled })
        }

        @JvmStatic fun visibility(context: Context, foreground: Boolean) {
            visible = foreground
            sync(context)
        }

        @JvmStatic fun sync(context: Context) {
            val app = context.applicationContext
            val service = running
            if (!required(app)) {
                running = null
                service?.listen(false)
                service?.stopSelf()
            } else if (service != null) {
                service.listen(!visible)
            } else {
                try {
                    app.startForegroundService(Intent(app, AutomationMonitorService::class.java))
                } catch (e: RuntimeException) {
                    EngineeringDigest.record("Monitor indisponível · " + e.javaClass.simpleName)
                }
            }
        }
    }

    private val engine by lazy { LocalAutomationEngine.shared(this) }
    private val valet by lazy { ValetManager.shared(this) }
    private var listening = false
    private val observer = Consumer<VehicleSnapshot> { v ->
        if (listening && !VehicleCommandController.shared.demo) {
            engine.dispatchVehicleSnapshot(v, false)
            if (valet.isActive) BydMaxDatabase.IO.execute { valet.recordTelemetry(v.speed, v.odometer) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)!!
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Monitor local", NotificationManager.IMPORTANCE_LOW))
        val note = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_via_central)
            .setContentTitle("BYD Max · Monitor local").setContentText("GPS e telemetria para automações ou Valet")
            .setOngoing(true).build()
        try {
            startForeground(7241, note)
        } catch (e: RuntimeException) {
            EngineeringDigest.record("Monitor bloqueado · " + e.javaClass.simpleName)
            stopSelf()
            return START_NOT_STICKY
        }
        running = this
        if (required(this)) listen(!visible) else stopSelf()
        return START_NOT_STICKY
    }

    private fun listen(enable: Boolean) {
        if (listening == enable) return
        listening = enable
        val gps = getSystemService(LocationManager::class.java)
        if (enable) VehicleFeed.from(this).subscribe(observer) else VehicleFeed.from(this).unsubscribe(observer)
        try {
            if (!enable) gps?.removeUpdates(this)
            else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
                gps?.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
        } catch (e: RuntimeException) {
            EngineeringDigest.record("GPS do monitor · " + e.javaClass.simpleName)
        }
    }

    override fun onLocationChanged(location: Location) {
        if (!listening || VehicleCommandController.shared.demo) return
        if (validGps(location, android.os.SystemClock.elapsedRealtimeNanos()))
            engine.dispatchGpsFix(location.latitude, location.longitude)
        if (valet.isActive) BydMaxDatabase.IO.execute { valet.recordLocation(location, engine.store().activeZones()) }
    }

    override fun onDestroy() {
        listen(false)
        if (running === this) running = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null
}
