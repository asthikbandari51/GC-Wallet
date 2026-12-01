package com.giftvault.app.core.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.giftvault.app.core.theme.ThemeManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

enum class CardHapticProfile {
    /** Heavy, damped resonant thud for metal / RuPay Select / Obsidian bank cards */
    METAL_THUD,
    /** Crisp, ultra-short micro-snap for retail paper/digital gift vouchers */
    PAPER_SNAP,
    /** Bright, crystalline chime click when docking or opening Liquid Glass sheets */
    GLASS_CLINK
}

@Singleton
class CardHapticsManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val themeManager: ThemeManager
) {
    private fun getVibrator(): Vibrator? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Exception) {
            null
        }
    }

    fun performCardHaptic(profile: CardHapticProfile) {
        if (!themeManager.isCardHapticsEnabled.value) return
        val vibrator = getVibrator() ?: return
        if (!vibrator.hasVibrator()) return

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val composition = VibrationEffect.startComposition()
                when (profile) {
                    CardHapticProfile.METAL_THUD -> {
                        if (vibrator.areAllPrimitivesSupported(
                                VibrationEffect.Composition.PRIMITIVE_THUD,
                                VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                            )
                        ) {
                            composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.95f)
                            composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.45f, 22)
                            vibrator.vibrate(composition.compose())
                            return
                        }
                    }
                    CardHapticProfile.PAPER_SNAP -> {
                        if (vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)) {
                            composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.85f)
                            vibrator.vibrate(composition.compose())
                            return
                        }
                    }
                    CardHapticProfile.GLASS_CLINK -> {
                        if (vibrator.areAllPrimitivesSupported(
                                VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
                                VibrationEffect.Composition.PRIMITIVE_CLICK
                            )
                        ) {
                            composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.6f)
                            composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.9f, 18)
                            vibrator.vibrate(composition.compose())
                            return
                        }
                    }
                }
            }

            // Custom Amplitude Waveform fallback (API 26+ & devices without specific hardware primitives)
            val (timings, amplitudes) = when (profile) {
                CardHapticProfile.METAL_THUD -> longArrayOf(0, 28, 18, 14) to intArrayOf(0, 240, 0, 110)
                CardHapticProfile.PAPER_SNAP -> longArrayOf(0, 12) to intArrayOf(0, 190)
                CardHapticProfile.GLASS_CLINK -> longArrayOf(0, 10, 16, 12) to intArrayOf(0, 130, 0, 230)
            }
            if (vibrator.hasAmplitudeControl()) {
                vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(timings.sum().coerceAtLeast(15L))
            }
        } catch (_: Exception) {}
    }
}
