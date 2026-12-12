package com.personal.nothingmusicwidget

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process

/**
 * Shared AppWidgetHost helper for binding, configuring, and rendering real
 * Nothing OS / Android widgets inside LockScreenPlayerActivity.
 */
object LockWidgetHost {
    const val HOST_ID = 0x4E4D57 // "NMW"

    private const val PREFS = "nothing_music_widget_prefs"
    private const val KEY_SLOT_0 = "lock_widget_slot_0"
    private const val KEY_SLOT_1 = "lock_widget_slot_1"

    data class InstalledWidgetEntry(
        val info: AppWidgetProviderInfo,
        val label: String,
        val appName: String,
        val isNothingApp: Boolean
    )

    fun createHost(context: Context): AppWidgetHost {
        return AppWidgetHost(context.applicationContext, HOST_ID)
    }

    fun getSlotWidgetId(context: Context, slot: Int): Int {
        val key = if (slot == 0) KEY_SLOT_0 else KEY_SLOT_1
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(key, AppWidgetManager.INVALID_APPWIDGET_ID)
    }

    fun setSlotWidgetId(context: Context, slot: Int, appWidgetId: Int) {
        val prev = getSlotWidgetId(context, slot)
        if (prev != AppWidgetManager.INVALID_APPWIDGET_ID && prev != appWidgetId) {
            runCatching { createHost(context).deleteAppWidgetId(prev) }
        }
        val key = if (slot == 0) KEY_SLOT_0 else KEY_SLOT_1
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(key, appWidgetId)
            .apply()
    }

    fun clearSlot(context: Context, slot: Int) {
        val prev = getSlotWidgetId(context, slot)
        if (prev != AppWidgetManager.INVALID_APPWIDGET_ID) {
            runCatching { createHost(context).deleteAppWidgetId(prev) }
        }
        val key = if (slot == 0) KEY_SLOT_0 else KEY_SLOT_1
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(key, AppWidgetManager.INVALID_APPWIDGET_ID)
            .apply()
    }

    fun getBoundSlotPair(context: Context, slot: Int): Pair<Int, AppWidgetProviderInfo>? {
        val id = getSlotWidgetId(context, slot)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return null
        val awm = AppWidgetManager.getInstance(context)
        val info = awm.getAppWidgetInfo(id)
        if (info == null) {
            clearSlot(context, slot)
            return null
        }
        return id to info
    }

    fun getAllBoundSlots(context: Context): List<Pair<Int, AppWidgetProviderInfo>> {
        val list = mutableListOf<Pair<Int, AppWidgetProviderInfo>>()
        getBoundSlotPair(context, 0)?.let { list.add(it) }
        getBoundSlotPair(context, 1)?.let { list.add(it) }
        return list
    }

    fun getSlotDisplayLabel(context: Context, slot: Int): String? {
        val (_, info) = getBoundSlotPair(context, slot) ?: return null
        return runCatching { info.loadLabel(context.packageManager) }.getOrNull()
    }

    fun listAvailableWidgets(context: Context): List<InstalledWidgetEntry> {
        val awm = AppWidgetManager.getInstance(context)
        val pm = context.packageManager
        val combined = LinkedHashMap<String, AppWidgetProviderInfo>()
        runCatching {
            awm.getInstalledProvidersForProfile(Process.myUserHandle()).forEach { info ->
                combined[info.provider.flattenToString()] = info
            }
        }
        runCatching {
            awm.installedProviders.forEach { info ->
                combined.putIfAbsent(info.provider.flattenToString(), info)
            }
        }

        return combined.values
            .filter { it.provider.packageName != context.packageName }
            .map { info ->
                val pkg = info.provider.packageName
                val appName = runCatching {
                    val ai = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(ai).toString()
                }.getOrElse { pkg }
                val label = runCatching { info.loadLabel(pm) }.getOrElse { info.provider.shortClassName }
                val isNothing = pkg.contains("nothing", ignoreCase = true) ||
                    appName.contains("nothing", ignoreCase = true) ||
                    label.contains("nothing", ignoreCase = true)
                InstalledWidgetEntry(
                    info = info,
                    label = label,
                    appName = appName,
                    isNothingApp = isNothing
                )
            }
            .sortedWith(
                compareByDescending<InstalledWidgetEntry> { it.isNothingApp }
                    .thenBy { it.appName.lowercase() }
                    .thenBy { it.label.lowercase() }
            )
    }
}
