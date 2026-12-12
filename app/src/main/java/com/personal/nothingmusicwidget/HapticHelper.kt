package com.personal.nothingmusicwidget

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Shared haptic feedback helper across widget broadcasts and lock-screen controls.
 */
object HapticHelper {

    fun tick(context: Context, view: View? = null) {
        trigger(context, view, Style.TICK)
    }

    fun wheelTick(context: Context) {
        if (WidgetState.isEcoMode(context)) return
        vibrateDirect(context, Style.TICK)
    }

    fun click(context: Context, view: View? = null) {
        trigger(context, view, Style.CLICK)
    }

    fun heavy(context: Context, view: View? = null) {
        trigger(context, view, Style.HEAVY)
    }

    private enum class Style { TICK, CLICK, HEAVY }

    @Suppress("DEPRECATION")
    private fun trigger(context: Context, view: View?, style: Style) {
        if (WidgetState.isEcoMode(context)) return
        var didView = false
        if (view != null) {
            val flag = HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
            val constant = when (style) {
                Style.TICK -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    HapticFeedbackConstants.TEXT_HANDLE_MOVE
                } else {
                    HapticFeedbackConstants.CLOCK_TICK
                }
                Style.CLICK -> HapticFeedbackConstants.VIRTUAL_KEY
                Style.HEAVY -> HapticFeedbackConstants.LONG_PRESS
            }
            didView = try {
                view.performHapticFeedback(constant, flag)
            } catch (_: Exception) {
                false
            }
        }

        // Also pulse Vibrator with USAGE_TOUCH for background widget clicks when there is no View
        if (!didView) {
            vibrateDirect(context, style)
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateDirect(context: Context, style: Style) {
        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator == null || !vibrator.hasVibrator()) return

            val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val predefined = when (style) {
                    Style.TICK -> VibrationEffect.EFFECT_TICK
                    Style.CLICK -> VibrationEffect.EFFECT_CLICK
                    Style.HEAVY -> VibrationEffect.EFFECT_HEAVY_CLICK
                }
                VibrationEffect.createPredefined(predefined)
            } else {
                val (ms, amp) = when (style) {
                    Style.TICK -> 12L to 120
                    Style.CLICK -> 18L to 170
                    Style.HEAVY -> 34L to 235
                }
                VibrationEffect.createOneShot(ms, amp)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_TOUCH)
                    .build()
                vibrator.vibrate(effect, attrs)
            } else {
                vibrator.vibrate(effect)
            }
        } catch (_: Exception) {
        }
    }
}
