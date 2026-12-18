package com.personal.nothingmusicwidget

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import android.view.Surface
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Dynamically gates Nothing OS fullscreen mistouch prevention ("Don't cover the screen")
 * so it NEVER triggers on the Home screen or in horizontal/landscape mode, and only
 * activates when the device is locked AND held at a strict vertical/inverted pocket angle.
 */
@SuppressLint("StaticFieldLeak")
object PocketMistouchController {

    private const val KEY_FULLSCREEN_MISTOUCH = "enable_fullscreen_mistouch_prevention"
    private const val KEY_NT_MISTOUCH = "nt_mistouch_prevention_enable"

    private var appCtx: Context? = null
    private var sensorManager: SensorManager? = null
    private var isListening = false
    private var gravX = 0f
    private var gravY = 0f
    private var gravZ = 0f
    private var hasGravitySample = false
    private var pocketMatchCount = 0
    private var lastWrittenValue: Int = -1
    @Volatile
    private var suppressExternalSyncUntilMs: Long = 0L

    private val accelListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
            val ctx = appCtx ?: return

            if (!WidgetState.isMistouchPreventionEnabled(ctx) || !shouldMonitorPocket(ctx)) {
                pocketMatchCount = 0
                writeMistouchEnabled(ctx, active = false, keepMasterToggle = true)
                stopSensor()
                return
            }

            if (isHorizontalDisplay(ctx)) {
                pocketMatchCount = 0
                writeMistouchEnabled(ctx, active = false, keepMasterToggle = false)
                return
            }

            if (!hasGravitySample) {
                gravX = event.values[0]
                gravY = event.values[1]
                gravZ = event.values[2]
                hasGravitySample = true
            } else {
                val a = 0.28f
                gravX += a * (event.values[0] - gravX)
                gravY += a * (event.values[1] - gravY)
                gravZ += a * (event.values[2] - gravZ)
            }

            val mag = sqrt(gravX * gravX + gravY * gravY + gravZ * gravZ).coerceAtLeast(1f)
            val nx = gravX / mag
            val ny = gravY / mag
            val nz = gravZ / mag

            // Strict vertical-up or vertical-down pocket angle only:
            // OFF when horizontal, OFF when flat on desk, active only at specific vertical position
            val inStrictPocketAngle = abs(nx) <= 0.28f &&
                abs(nz) <= 0.45f &&
                abs(ny) >= 0.85f

            if (inStrictPocketAngle) {
                if (pocketMatchCount < 2) pocketMatchCount++
                if (pocketMatchCount >= 2) {
                    writeMistouchEnabled(ctx, active = true, keepMasterToggle = true)
                }
            } else {
                pocketMatchCount = 0
                writeMistouchEnabled(ctx, active = false, keepMasterToggle = false)
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    fun onSystemSettingChanged(context: Context) {
        if (android.os.SystemClock.elapsedRealtime() < suppressExternalSyncUntilMs) return
        syncFromSystemSetting(context)
        syncState(context)
    }

    fun syncFromSystemSetting(context: Context): Boolean {
        val ctx = context.applicationContext
        appCtx = ctx
        if (android.os.SystemClock.elapsedRealtime() < suppressExternalSyncUntilMs) {
            return WidgetState.isMistouchPreventionEnabled(ctx)
        }
        val sysVal = try {
            Settings.Secure.getInt(ctx.contentResolver, KEY_NT_MISTOUCH, -1)
        } catch (_: Exception) {
            -1
        }
        if (sysVal == 0 || sysVal == 1) {
            val enabled = sysVal == 1
            if (WidgetState.isMistouchPreventionEnabled(ctx) != enabled) {
                WidgetState.setMistouchPreventionEnabled(ctx, enabled)
            }
            return enabled
        }
        return WidgetState.isMistouchPreventionEnabled(ctx)
    }

    fun setUserMistouchEnabled(context: Context, enabled: Boolean) {
        val ctx = context.applicationContext
        appCtx = ctx
        WidgetState.setMistouchPreventionEnabled(ctx, enabled)
        if (hasWriteSecure(ctx)) {
            suppressExternalSyncUntilMs = android.os.SystemClock.elapsedRealtime() + 450L
            try {
                Settings.Secure.putInt(ctx.contentResolver, KEY_NT_MISTOUCH, if (enabled) 1 else 0)
            } catch (_: Exception) {
            }
        }
        if (enabled) {
            syncState(ctx)
        } else {
            forceDisableNow(ctx)
            stopAll()
        }
    }

    fun syncState(context: Context) {
        val ctx = context.applicationContext
        appCtx = ctx
        if (!hasWriteSecure(ctx)) return

        val userEnabled = WidgetState.isMistouchPreventionEnabled(ctx)
        if (!userEnabled) {
            pocketMatchCount = 0
            writeMistouchEnabled(ctx, active = false, keepMasterToggle = false)
            stopSensor()
            return
        }

        if (!shouldMonitorPocket(ctx)) {
            pocketMatchCount = 0
            // When unlocked, keep System Settings toggle in sync with user preference, fullscreen=0
            writeMistouchEnabled(ctx, active = false, keepMasterToggle = true)
            stopSensor()
            return
        }

        if (isHorizontalDisplay(ctx)) {
            pocketMatchCount = 0
            writeMistouchEnabled(ctx, active = false, keepMasterToggle = false)
            return
        }

        // Device is locked + screen interactive + not horizontal: wait for strict vertical pocket angle
        writeMistouchEnabled(ctx, active = false, keepMasterToggle = false)
        startSensor(ctx)
    }

    fun forceDisableNow(context: Context) {
        val ctx = context.applicationContext
        appCtx = ctx
        pocketMatchCount = 0
        writeMistouchEnabled(ctx, active = false, keepMasterToggle = false)
    }

    fun stopAll() {
        stopSensor()
    }

    private fun shouldMonitorPocket(ctx: Context): Boolean {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val interactive = pm?.isInteractive == true
        val locked = km?.isKeyguardLocked == true
        return interactive && locked
    }

    private fun isHorizontalDisplay(ctx: Context): Boolean {
        if (ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            return true
        }
        return try {
            val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val rot = dm?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
            rot == Surface.ROTATION_90 || rot == Surface.ROTATION_270
        } catch (_: Exception) {
            false
        }
    }

    private fun startSensor(ctx: Context) {
        if (isListening) return
        val sm = sensorManager ?: (ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)
        sensorManager = sm
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        hasGravitySample = false
        pocketMatchCount = 0
        if (sm.registerListener(accelListener, accel, SensorManager.SENSOR_DELAY_NORMAL)) {
            isListening = true
        }
    }

    private fun stopSensor() {
        if (!isListening) return
        try {
            sensorManager?.unregisterListener(accelListener)
        } catch (_: Exception) {
        }
        isListening = false
        hasGravitySample = false
        pocketMatchCount = 0
    }

    private fun hasWriteSecure(ctx: Context): Boolean {
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun writeMistouchEnabled(ctx: Context, active: Boolean, keepMasterToggle: Boolean) {
        if (!hasWriteSecure(ctx)) return
        val targetFull = if (active) 1 else 0
        val targetNt = if (active) {
            1
        } else if (keepMasterToggle && WidgetState.isMistouchPreventionEnabled(ctx)) {
            1
        } else {
            0
        }
        suppressExternalSyncUntilMs = android.os.SystemClock.elapsedRealtime() + 350L
        try {
            if (Settings.Secure.getInt(ctx.contentResolver, KEY_FULLSCREEN_MISTOUCH, -1) != targetFull) {
                Settings.Secure.putInt(ctx.contentResolver, KEY_FULLSCREEN_MISTOUCH, targetFull)
            }
            if (Settings.Secure.getInt(ctx.contentResolver, KEY_NT_MISTOUCH, -1) != targetNt) {
                Settings.Secure.putInt(ctx.contentResolver, KEY_NT_MISTOUCH, targetNt)
            }
            lastWrittenValue = targetFull
        } catch (_: Exception) {
        }
    }
}
