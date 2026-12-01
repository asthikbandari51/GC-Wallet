package com.giftvault.app.core.security

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.giftvault.app.core.theme.ThemeManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

@Singleton
class AntiTheftSensorManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cryptoManager: CryptoManager,
    private val themeManager: ThemeManager
) {
    /**
     * Instantly locks the vault, purges decrypted keys from RAM cache, and clears system clipboard.
     */
    fun triggerEmergencyWipeAndLock(onLockCallback: () -> Unit) {
        cryptoManager.wipeRamCache()
        clearClipboardSafely()
        onLockCallback()
    }

    fun clearClipboardSafely() {
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard.clearPrimaryClip()
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        } catch (_: Exception) {}
    }

    fun evaluateUsbOrAdbThreat(usbDataConnected: Boolean = false): Boolean {
        val adbEnabled = try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        } catch (_: Exception) {
            false
        }
        return adbEnabled || usbDataConnected
    }

    @Composable
    fun BindAntiTheftGuards(
        isAppUnlocked: Boolean,
        onEmergencyLock: () -> Unit
    ) {
        val snatchEnabled by themeManager.isSnatchProtectionEnabled.collectAsState()
        val sensitivity by themeManager.snatchSensitivity.collectAsState()
        val usbEnabled by themeManager.isUsbForensicsLockoutEnabled.collectAsState()

        // 1. Snatch-and-Run Accelerometer Dead-Man Switch
        DisposableEffect(snatchEnabled, sensitivity, isAppUnlocked) {
            if (!snatchEnabled || !isAppUnlocked) {
                return@DisposableEffect onDispose {}
            }

            val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val linearAccel = sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
                ?: return@DisposableEffect onDispose {}

            val jerkThreshold = if (sensitivity == "HIGH") 16.5f else 22.5f
            val sustainThreshold = if (sensitivity == "HIGH") 6.0f else 7.5f

            val listener = object : SensorEventListener {
                private var jerkTimestamp = 0L
                private var sustainSamples = 0
                private var lastTriggerTime = 0L

                override fun onSensorChanged(event: SensorEvent?) {
                    if (event == null) return
                    val now = System.currentTimeMillis()
                    if (now - lastTriggerTime < 3000L) return

                    val x = event.values[0]
                    val y = event.values[1]
                    val z = event.values[2]
                    val mag = sqrt(x * x + y * y + z * z)

                    if (mag > jerkThreshold) {
                        jerkTimestamp = now
                        sustainSamples = 0
                    } else if (jerkTimestamp > 0L) {
                        val elapsed = now - jerkTimestamp
                        if (elapsed <= 850L) {
                            if (mag > sustainThreshold) {
                                sustainSamples++
                            }
                            if (elapsed >= 350L && sustainSamples >= 5) {
                                lastTriggerTime = now
                                jerkTimestamp = 0L
                                sustainSamples = 0
                                triggerEmergencyWipeAndLock(onEmergencyLock)
                            }
                        } else {
                            jerkTimestamp = 0L
                            sustainSamples = 0
                        }
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }

            sensorManager.registerListener(listener, linearAccel, SensorManager.SENSOR_DELAY_GAME)
            onDispose {
                sensorManager.unregisterListener(listener)
            }
        }

        // 2. USB / ADB Forensics Lockout Observer
        DisposableEffect(usbEnabled) {
            if (!usbEnabled) {
                themeManager.setForensicsLockoutTriggered(false)
                return@DisposableEffect onDispose {}
            }

            var lastUsbDataConnected = false
            fun refresh() {
                themeManager.setForensicsLockoutTriggered(evaluateUsbOrAdbThreat(lastUsbDataConnected))
            }
            refresh()

            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.action == "android.hardware.usb.action.USB_STATE") {
                        val connected = intent.getBooleanExtra("connected", false)
                        val dataHost = intent.getBooleanExtra("adb", false) ||
                            intent.getBooleanExtra("mtp", false) ||
                            intent.getBooleanExtra("ptp", false) ||
                            intent.getBooleanExtra("configured", false)
                        lastUsbDataConnected = connected && dataHost
                    }
                    refresh()
                }
            }

            val filter = IntentFilter().apply {
                addAction("android.hardware.usb.action.USB_STATE")
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                context.registerReceiver(receiver, filter)
            }

            onDispose {
                try {
                    context.unregisterReceiver(receiver)
                } catch (_: Exception) {}
            }
        }
    }
}
