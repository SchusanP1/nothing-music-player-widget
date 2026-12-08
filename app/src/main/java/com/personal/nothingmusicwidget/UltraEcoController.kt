package com.personal.nothingmusicwidget

import android.content.ContentResolver
import android.content.Context
import android.provider.Settings

/**
 * Samsung Ultra Power Saving-style controller: toggles system and app power savers
 * cleanly and restores every modified setting back to the user's exact pre-ECO baseline.
 * Never modifies animation scales or Nothing Mistouch Prevention settings.
 */
object UltraEcoController {

    private const val PREFS = "nothing_music_widget_prefs"
    private const val KEY_ORIG_REFRESH = "eco_orig_peak_refresh"
    private const val KEY_ORIG_SYNC = "eco_orig_master_sync"
    private const val KEY_ORIG_WIFI_SCAN = "eco_orig_wifi_scan"
    private const val KEY_ORIG_ADAPTIVE_SLEEP = "eco_orig_adaptive_sleep"
    private const val KEY_ORIG_DALTONIZER = "eco_orig_daltonizer"
    private const val KEY_ORIG_DALTONIZER_EN = "eco_orig_daltonizer_en"
    private const val KEY_ORIG_EXTRA_DIM = "eco_orig_extra_dim"
    private const val KEY_ORIG_LOW_POWER = "eco_orig_low_power"

    fun toggle(context: Context): Boolean {
        val next = !WidgetState.isEcoMode(context)
        setEnabled(context, next)
        return next
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cr = appCtx.contentResolver

        WidgetState.setEcoMode(appCtx, enabled)

        if (enabled) {
            // 1. Capture pre-ECO baselines once before overriding
            val ed = prefs.edit()
            if (!prefs.contains(KEY_ORIG_REFRESH)) {
                val rate = try {
                    Settings.System.getFloat(cr, "peak_refresh_rate", 121.0f)
                } catch (_: Exception) {
                    121.0f
                }
                ed.putFloat(KEY_ORIG_REFRESH, rate)
            }
            if (!prefs.contains(KEY_ORIG_SYNC)) {
                val sync = try {
                    if (ContentResolver.getMasterSyncAutomatically()) 1 else 0
                } catch (_: Exception) {
                    1
                }
                ed.putInt(KEY_ORIG_SYNC, sync)
            }
            if (!prefs.contains(KEY_ORIG_WIFI_SCAN)) {
                ed.putInt(KEY_ORIG_WIFI_SCAN, getGlobalInt(cr, "wifi_scan_always_enabled", 1))
            }
            if (!prefs.contains(KEY_ORIG_ADAPTIVE_SLEEP)) {
                ed.putInt(KEY_ORIG_ADAPTIVE_SLEEP, getSecureInt(cr, "adaptive_sleep", 0))
            }
            if (!prefs.contains(KEY_ORIG_DALTONIZER)) {
                ed.putInt(KEY_ORIG_DALTONIZER, getSecureInt(cr, "accessibility_display_daltonizer", 3))
            }
            if (!prefs.contains(KEY_ORIG_DALTONIZER_EN)) {
                ed.putInt(KEY_ORIG_DALTONIZER_EN, getSecureInt(cr, "accessibility_display_daltonizer_enabled", 0))
            }
            if (!prefs.contains(KEY_ORIG_EXTRA_DIM)) {
                ed.putInt(KEY_ORIG_EXTRA_DIM, getSecureInt(cr, "reduce_bright_colors_activated", 0))
            }
            if (!prefs.contains(KEY_ORIG_LOW_POWER)) {
                ed.putInt(KEY_ORIG_LOW_POWER, getGlobalInt(cr, "low_power", 0))
            }
            ed.apply()

            // 2. Apply Samsung Ultra Power Saving hardware & background optimizations
            if (Settings.System.canWrite(appCtx)) {
                tryPutSystemFloat(cr, "peak_refresh_rate", 60.0f)
            }
            try {
                ContentResolver.setMasterSyncAutomatically(false)
            } catch (_: Exception) {
            }
            tryPutGlobalInt(cr, "wifi_scan_always_enabled", 0)
            tryPutSecureInt(cr, "adaptive_sleep", 0)
            // Monochromacy (0) grayscale + hardware Extra Dim
            tryPutSecureInt(cr, "accessibility_display_daltonizer", 0)
            tryPutSecureInt(cr, "accessibility_display_daltonizer_enabled", 1)
            tryPutSecureInt(cr, "reduce_bright_colors_activated", 1)
            // Native OS Battery Saver (does NOT touch animation scales)
            tryPutGlobalInt(cr, "low_power", 1)
        } else {
            // Restore exact pre-ECO values and clear snapshots
            if (Settings.System.canWrite(appCtx) && prefs.contains(KEY_ORIG_REFRESH)) {
                tryPutSystemFloat(cr, "peak_refresh_rate", prefs.getFloat(KEY_ORIG_REFRESH, 121.0f))
            }
            if (prefs.contains(KEY_ORIG_SYNC)) {
                try {
                    ContentResolver.setMasterSyncAutomatically(prefs.getInt(KEY_ORIG_SYNC, 1) == 1)
                } catch (_: Exception) {
                }
            }
            if (prefs.contains(KEY_ORIG_WIFI_SCAN)) {
                tryPutGlobalInt(cr, "wifi_scan_always_enabled", prefs.getInt(KEY_ORIG_WIFI_SCAN, 1))
            }
            if (prefs.contains(KEY_ORIG_ADAPTIVE_SLEEP)) {
                tryPutSecureInt(cr, "adaptive_sleep", prefs.getInt(KEY_ORIG_ADAPTIVE_SLEEP, 1))
            }
            if (prefs.contains(KEY_ORIG_DALTONIZER)) {
                tryPutSecureInt(cr, "accessibility_display_daltonizer", prefs.getInt(KEY_ORIG_DALTONIZER, 3))
            }
            if (prefs.contains(KEY_ORIG_DALTONIZER_EN)) {
                tryPutSecureInt(cr, "accessibility_display_daltonizer_enabled", prefs.getInt(KEY_ORIG_DALTONIZER_EN, 0))
            }
            if (prefs.contains(KEY_ORIG_EXTRA_DIM)) {
                tryPutSecureInt(cr, "reduce_bright_colors_activated", prefs.getInt(KEY_ORIG_EXTRA_DIM, 0))
            }
            if (prefs.contains(KEY_ORIG_LOW_POWER)) {
                tryPutGlobalInt(cr, "low_power", prefs.getInt(KEY_ORIG_LOW_POWER, 0))
            }

            prefs.edit()
                .remove(KEY_ORIG_REFRESH)
                .remove(KEY_ORIG_SYNC)
                .remove(KEY_ORIG_WIFI_SCAN)
                .remove(KEY_ORIG_ADAPTIVE_SLEEP)
                .remove(KEY_ORIG_DALTONIZER)
                .remove(KEY_ORIG_DALTONIZER_EN)
                .remove(KEY_ORIG_EXTRA_DIM)
                .remove(KEY_ORIG_LOW_POWER)
                .apply()
        }

        MediaListenerService.syncEcoState(appCtx)
        MusicWidgetProvider.updateAllWidgets(appCtx)
    }

    private fun getGlobalInt(cr: ContentResolver, key: String, def: Int): Int {
        return try {
            Settings.Global.getInt(cr, key, def)
        } catch (_: Exception) {
            def
        }
    }

    private fun getSecureInt(cr: ContentResolver, key: String, def: Int): Int {
        return try {
            Settings.Secure.getInt(cr, key, def)
        } catch (_: Exception) {
            def
        }
    }

    private fun tryPutSystemFloat(cr: ContentResolver, key: String, value: Float) {
        try {
            Settings.System.putFloat(cr, key, value)
        } catch (_: Exception) {
        }
    }

    private fun tryPutGlobalInt(cr: ContentResolver, key: String, value: Int) {
        try {
            Settings.Global.putInt(cr, key, value)
        } catch (_: Exception) {
        }
    }

    private fun tryPutSecureInt(cr: ContentResolver, key: String, value: Int) {
        try {
            Settings.Secure.putInt(cr, key, value)
        } catch (_: Exception) {
        }
    }
}
