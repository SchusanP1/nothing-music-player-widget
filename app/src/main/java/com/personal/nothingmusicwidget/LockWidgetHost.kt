package com.personal.nothingmusicwidget

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.SizeF
import java.util.concurrent.Executors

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

    @Volatile
    private var cachedWidgetEntries: List<InstalledWidgetEntry>? = null
    @Volatile
    private var cachedWidgetMs: Long = 0L
    private val widgetLoaderExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun computeSlotSizePx(
        context: Context,
        info: AppWidgetProviderInfo?,
        twoSlotsDefaultSideBySide: Boolean,
        widgetShape: Int,
        customWidthDp: Int = 0,
        customHeightDp: Int = 0
    ): Pair<Int, Int> {
        val dm = context.resources.displayMetrics
        val density = dm.density
        fun dp(v: Int): Int = (v * density).toInt()
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels
        val maxBoxW = (screenW - dp(16)).coerceAtLeast(dp(140))
        val maxBoxH = (screenH * 0.55f).toInt().coerceAtLeast(dp(140))
        if (customWidthDp > 0 && customHeightDp > 0) {
            return dp(customWidthDp).coerceIn(dp(92), maxBoxW) to
                dp(customHeightDp).coerceIn(dp(76), maxBoxH)
        }
        val halfW = ((screenW - dp(38)) / 2f).toInt().coerceAtLeast(dp(146))
        val fullW = (screenW - dp(28)).coerceAtLeast(dp(240))
        val baseH = (screenH * 0.175f).toInt().coerceIn(dp(120), dp(154))

        val autoPair = when (widgetShape) {
            LockLayoutConfig.SHAPE_SQUARE -> halfW to halfW.coerceAtMost(dp(186))
            LockLayoutConfig.SHAPE_WIDE -> fullW to (screenH * 0.145f).toInt().coerceIn(dp(106), dp(148))
            LockLayoutConfig.SHAPE_TALL -> halfW.coerceAtLeast(dp(172)) to (screenH * 0.235f).toInt().coerceIn(dp(170), dp(224))
            else -> {
                if (twoSlotsDefaultSideBySide) {
                    halfW to baseH
                } else if (info != null) {
                    val minW = info.minWidth.coerceAtLeast(110)
                    val minH = info.minHeight.coerceAtLeast(90)
                    val spanX = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.targetCellWidth > 0) {
                        info.targetCellWidth
                    } else {
                        ((minW + 30) / 70).coerceIn(1, 4)
                    }
                    val spanY = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.targetCellHeight > 0) {
                        info.targetCellHeight
                    } else {
                        ((minH + 30) / 70).coerceIn(1, 4)
                    }
                    val wPx = when {
                        spanX >= 3 || minW >= 205 -> fullW
                        spanX == 2 -> ((screenW - dp(36)) * 0.52f).toInt().coerceIn(dp(minW).coerceAtMost(fullW), fullW)
                        else -> (baseH * 1.15f).toInt().coerceIn(dp(144), dp(196))
                    }
                    val hPx = when {
                        spanY >= 3 -> (screenH * 0.235f).toInt().coerceIn(dp(170), dp(224))
                        spanY == 2 -> baseH.coerceAtLeast(dp(minH).coerceAtMost(dp(188)))
                        else -> dp(minH).coerceIn(dp(104), baseH)
                    }
                    wPx to hPx
                } else {
                    halfW to baseH
                }
            }
        }
        val finalW = if (customWidthDp > 0) dp(customWidthDp).coerceIn(dp(92), maxBoxW) else autoPair.first
        val finalH = if (customHeightDp > 0) dp(customHeightDp).coerceIn(dp(76), maxBoxH) else autoPair.second
        return finalW to finalH
    }

    @Suppress("DEPRECATION")
    fun applyHostViewSize(context: Context, hostView: AppWidgetHostView, widthPx: Int, heightPx: Int) {
        val density = context.resources.displayMetrics.density
        val wDp = (widthPx / density).toInt().coerceAtLeast(96)
        val hDp = (heightPx / density).toInt().coerceAtLeast(80)
        hostView.setPadding(0, 0, 0, 0)
        val infoCat = hostView.appWidgetInfo?.widgetCategory ?: AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        val hostCat = if ((infoCat and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) != 0) {
            AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        } else {
            AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
        }
        val opts = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, wDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, wDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, hDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, hDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, hostCat)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                putParcelableArrayList(
                    AppWidgetManager.OPTION_APPWIDGET_SIZES,
                    arrayListOf(SizeF(wDp.toFloat(), hDp.toFloat()))
                )
            }
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                hostView.updateAppWidgetSize(opts, listOf(SizeF(wDp.toFloat(), hDp.toFloat())))
            } else {
                hostView.updateAppWidgetSize(opts, wDp, hDp, wDp, hDp)
            }
        }.onFailure {
            runCatching { hostView.updateAppWidgetOptions(opts) }
        }
        hostView.requestLayout()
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

    fun loadAvailableWidgetsAsync(
        context: Context,
        onResult: (List<InstalledWidgetEntry>) -> Unit
    ) {
        val appCtx = context.applicationContext
        val now = android.os.SystemClock.elapsedRealtime()
        cachedWidgetEntries?.takeIf { now - cachedWidgetMs < 30_000L }?.let { cached ->
            mainHandler.post { onResult(cached) }
            return
        }
        widgetLoaderExecutor.execute {
            val fresh = listAvailableWidgets(appCtx)
            mainHandler.post { onResult(fresh) }
        }
    }

    fun listAvailableWidgets(context: Context): List<InstalledWidgetEntry> {
        val now = android.os.SystemClock.elapsedRealtime()
        cachedWidgetEntries?.takeIf { now - cachedWidgetMs < 30_000L }?.let { return it }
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
            .also {
                cachedWidgetEntries = it
                cachedWidgetMs = android.os.SystemClock.elapsedRealtime()
            }
    }
}
