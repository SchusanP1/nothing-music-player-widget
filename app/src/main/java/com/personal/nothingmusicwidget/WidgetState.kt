package com.personal.nothingmusicwidget

import android.content.Context
import android.graphics.Bitmap

object WidgetState {
    private const val PREFS = "nothing_music_widget_prefs"
    private const val KEY_LAST_PKG = "last_pkg"
    private const val KEY_TIMER_ENABLED = "timer_enabled"
    private const val KEY_TIMER_MINUTES = "timer_minutes"
    private const val KEY_TIMER_END_MS = "timer_end_ms"
    private const val KEY_LOCKSCREEN_PLAYER = "lockscreen_player_enabled"
    private const val KEY_ECO_MODE = "eco_mode_enabled"
    private const val KEY_ORIG_TIMEOUT = "orig_screen_timeout"
    private const val KEY_ORIG_REFRESH_RATE = "orig_peak_refresh_rate"
    private const val KEY_ORIG_MASTER_SYNC = "orig_master_sync"
    private const val KEY_CLOCK_THEME = "clock_theme_index"
    private const val KEY_PRE_MUTE_VOL = "pre_mute_volume"
    private const val KEY_STAY_ON_BRIGHTNESS_MODE = "stay_on_brightness_mode"
    private const val KEY_ENDED_UNTIL_MUSIC_PLAYS = "ended_until_music_plays"

    const val STAY_ON_BRIGHTNESS_DIMMER = 0
    const val STAY_ON_BRIGHTNESS_AUTO_SENSOR = 1
    const val STAY_ON_BRIGHTNESS_DONT_DIM = 2

    @Volatile
    var songTitle: String = "No Track Playing"

    @Volatile
    var artistName: String = "EQUILIBRIUM MUSIC"

    @Volatile
    var albumArt: Bitmap? = null

    @Volatile
    var isPlaying: Boolean = false

    @Volatile
    var activePackageName: String? = null

    @Volatile
    var eqBars: FloatArray = FloatArray(20) { 0.15f }

    @Volatile
    var showTimerTextUntilMs: Long = 0L

    fun saveLastPackageName(context: Context, pkg: String?) {
        if (pkg.isNullOrBlank()) return
        activePackageName = pkg
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_PKG, pkg)
            .apply()
    }

    fun getLastPackageName(context: Context): String? {
        return activePackageName ?: context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST_PKG, null)
    }

    fun isTimerEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_TIMER_ENABLED, false)
    }

    fun getTimerMinutes(context: Context): Int {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_TIMER_MINUTES, 30)
            .coerceIn(5, 120)
    }

    fun getTimerEndMs(context: Context): Long {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_TIMER_END_MS, 0L)
    }

    fun setTimerState(context: Context, enabled: Boolean, minutes: Int, endMs: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_TIMER_ENABLED, enabled)
            .putInt(KEY_TIMER_MINUTES, minutes.coerceIn(5, 120))
            .putLong(KEY_TIMER_END_MS, endMs)
            .apply()
    }

    fun formatTimerLabel(minutes: Int): String {
        val m = minutes.coerceIn(5, 120)
        return when {
            m < 60 -> "${m}M"
            m == 60 -> "1H"
            m == 120 -> "2H"
            else -> {
                val rem = m - 60
                val remStr = if (rem < 10) "0$rem" else "$rem"
                "1.$remStr"
            }
        }
    }

    fun isLockScreenPlayerEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_LOCKSCREEN_PLAYER, false)
    }

    fun setLockScreenPlayerEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_LOCKSCREEN_PLAYER, enabled)
            .apply()
    }

    fun isEcoMode(context: Context): Boolean {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ECO_MODE, false)
    }

    fun setEcoMode(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ECO_MODE, enabled)
            .apply()
    }

    fun getSavedOriginalTimeout(context: Context): Int {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_ORIG_TIMEOUT, -1)
    }

    fun saveOriginalTimeout(context: Context, timeoutMs: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_ORIG_TIMEOUT, timeoutMs)
            .apply()
    }

    fun getSavedOriginalRefreshRate(context: Context): Float {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat(KEY_ORIG_REFRESH_RATE, -1f)
    }

    fun saveOriginalRefreshRate(context: Context, rateHz: Float) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_ORIG_REFRESH_RATE, rateHz)
            .apply()
    }

    fun getSavedOriginalMasterSync(context: Context): Int {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_ORIG_MASTER_SYNC, -1)
    }

    fun saveOriginalMasterSync(context: Context, state: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_ORIG_MASTER_SYNC, state)
            .apply()
    }

    fun getClockTheme(context: Context): Int {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_CLOCK_THEME, 0)
    }

    fun setClockTheme(context: Context, index: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CLOCK_THEME, index)
            .apply()
    }

    fun getPreMuteVolume(context: Context): Int {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_PRE_MUTE_VOL, -1)
    }

    fun savePreMuteVolume(context: Context, vol: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_PRE_MUTE_VOL, vol)
            .apply()
    }

    fun getStayOnBrightnessMode(context: Context): Int {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_STAY_ON_BRIGHTNESS_MODE, STAY_ON_BRIGHTNESS_DIMMER)
            .coerceIn(0, 2)
    }

    fun setStayOnBrightnessMode(context: Context, mode: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_STAY_ON_BRIGHTNESS_MODE, mode.coerceIn(0, 2))
            .apply()
    }

    fun isEndedUntilMusicPlays(context: Context): Boolean {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENDED_UNTIL_MUSIC_PLAYS, false)
    }

    fun setEndedUntilMusicPlays(context: Context, ended: Boolean) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENDED_UNTIL_MUSIC_PLAYS, ended)
        if (ended) editor.commit() else editor.apply()
    }
}
