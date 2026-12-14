package com.personal.nothingmusicwidget

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRoute2Info
import android.media.MediaRouter2
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat

class MusicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

        when (intent.action) {
            ACTION_PREV -> {
                HapticHelper.click(context)
                val controller = MediaListenerService.getActiveController(context)
                if (controller != null) {
                    controller.transportControls.skipToPrevious()
                } else {
                    sendMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                }
                updateAllWidgets(context, syncSession = false)
                LockScreenPlayerActivity.notifyMediaChanged()
                scheduleDelayedSync(context)
            }

            ACTION_PLAY_PAUSE -> {
                HapticHelper.click(context)
                val controller = MediaListenerService.getActiveController(context)
                if (controller != null) {
                    val st = controller.playbackState?.state ?: PlaybackState.STATE_NONE
                    val currentlyPlaying = st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING
                    if (currentlyPlaying) {
                        controller.transportControls.pause()
                        WidgetState.isPlaying = false
                    } else {
                        controller.transportControls.play()
                        WidgetState.isPlaying = true
                    }
                } else {
                    WidgetState.isPlaying = !WidgetState.isPlaying
                    resumeKilledPlayer(context, audioManager)
                }
                updateAllWidgets(context, syncSession = false)
                LockScreenPlayerActivity.notifyMediaChanged()
                scheduleDelayedSync(context)
            }

            ACTION_NEXT -> {
                HapticHelper.click(context)
                val controller = MediaListenerService.getActiveController(context)
                if (controller != null) {
                    controller.transportControls.skipToNext()
                } else {
                    sendMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_NEXT)
                }
                updateAllWidgets(context, syncSession = false)
                LockScreenPlayerActivity.notifyMediaChanged()
                scheduleDelayedSync(context)
            }

            ACTION_VOL_UP -> {
                HapticHelper.tick(context)
                invalidateRouteCaches()
                audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_RAISE,
                    0
                )
                updateAllWidgets(context)
            }

            ACTION_VOL_DOWN -> {
                HapticHelper.tick(context)
                invalidateRouteCaches()
                audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_LOWER,
                    0
                )
                updateAllWidgets(context)
            }

            ACTION_VOL_SET -> {
                HapticHelper.tick(context)
                invalidateRouteCaches()
                val percent = intent.getIntExtra(EXTRA_VOL_PERCENT, 50)
                val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val target = ((percent / 100f) * max).toInt().coerceIn(0, max)
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                updateAllWidgets(context)
            }

            ACTION_TIMER_TOGGLE -> {
                HapticHelper.click(context)
                val enabled = !WidgetState.isTimerEnabled(context)
                val mins = WidgetState.getTimerMinutes(context)
                if (enabled) {
                    val endMs = System.currentTimeMillis() + mins * 60_000L
                    WidgetState.setTimerState(context, true, mins, endMs)
                    scheduleSleepAlarm(context, endMs)
                    WidgetState.showTimerTextUntilMs = System.currentTimeMillis() + 2500L
                    scheduleRevertTimerIcon(context)
                } else {
                    WidgetState.setTimerState(context, false, mins, 0L)
                    cancelSleepAlarm(context)
                    WidgetState.showTimerTextUntilMs = 0L
                }
                updateAllWidgets(context)
            }

            ACTION_TIMER_MINUS -> {
                HapticHelper.tick(context)
                val current = WidgetState.getTimerMinutes(context)
                val next = (current - 5).coerceIn(5, 120)
                val endMs = System.currentTimeMillis() + next * 60_000L
                WidgetState.setTimerState(context, true, next, endMs)
                scheduleSleepAlarm(context, endMs)
                WidgetState.showTimerTextUntilMs = System.currentTimeMillis() + 2500L
                scheduleRevertTimerIcon(context)
                updateAllWidgets(context)
            }

            ACTION_TIMER_PLUS -> {
                HapticHelper.tick(context)
                val current = WidgetState.getTimerMinutes(context)
                val next = (current + 5).coerceIn(5, 120)
                val endMs = System.currentTimeMillis() + next * 60_000L
                WidgetState.setTimerState(context, true, next, endMs)
                scheduleSleepAlarm(context, endMs)
                WidgetState.showTimerTextUntilMs = System.currentTimeMillis() + 2500L
                scheduleRevertTimerIcon(context)
                updateAllWidgets(context)
            }

            ACTION_TIMER_REVERT -> {
                updateAllWidgets(context)
            }

            ACTION_TIMER_EXPIRED -> {
                val mins = WidgetState.getTimerMinutes(context)
                WidgetState.setTimerState(context, false, mins, 0L)
                WidgetState.showTimerTextUntilMs = 0L
                val controller = MediaListenerService.getActiveController(context)
                if (controller != null) {
                    controller.transportControls.pause()
                } else {
                    sendMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PAUSE)
                }
                WidgetState.isPlaying = false
                updateAllWidgets(context)
            }

            ACTION_OUTPUT_SWITCH -> {
                HapticHelper.click(context)
                val pickerIntent = Intent(context, OutputPickerActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
                context.startActivity(pickerIntent)
            }

            ACTION_OPEN_PLAYER -> {
                HapticHelper.click(context)
                val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                if (km?.isKeyguardLocked == true) return
                val controller = MediaListenerService.getActiveController(context)
                val launchedSession = try {
                    val sa = controller?.sessionActivity
                    if (sa != null) {
                        sa.send()
                        true
                    } else {
                        false
                    }
                } catch (_: Exception) {
                    false
                }
                if (!launchedSession) {
                    val pkg = controller?.packageName ?: WidgetState.getLastPackageName(context)
                    val launchIntent = if (!pkg.isNullOrBlank()) {
                        context.packageManager.getLaunchIntentForPackage(pkg)
                    } else {
                        null
                    }
                    if (launchIntent != null) {
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launchIntent)
                    }
                }
            }

            ACTION_TOGGLE_ECO -> {
                HapticHelper.heavy(context)
                UltraEcoController.toggle(context)
            }

            "android.media.VOLUME_CHANGED_ACTION",
            "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED",
            "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED" -> {
                invalidateRouteCaches()
                updateAllWidgets(context)
            }
        }
    }

    private fun resumeKilledPlayer(context: Context, audioManager: AudioManager) {
        val lastPkg = WidgetState.getLastPackageName(context)
        if (!lastPkg.isNullOrBlank()) {
            // 1. Try explicit MediaButtonReceiver in the last player package
            val queryIntent = Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(lastPkg)
            val receivers = context.packageManager.queryBroadcastReceivers(queryIntent, 0)
            for (info in receivers) {
                val cmp = ComponentName(info.activityInfo.packageName, info.activityInfo.name)
                val down = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    component = cmp
                    putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
                }
                val up = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    component = cmp
                    putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
                }
                context.sendBroadcast(down)
                context.sendBroadcast(up)
            }
        }
        sendMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PLAY)

        // 2. If the app was killed from Recents and we are unlocked, wake it and press Play
        val appCtx = context.applicationContext
        Handler(Looper.getMainLooper()).postDelayed({
            val km = appCtx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            if (km?.isKeyguardLocked == true) return@postDelayed
            val active = MediaListenerService.getActiveController(appCtx)
            val playing = active?.playbackState?.state == PlaybackState.STATE_PLAYING
            if (!playing && !lastPkg.isNullOrBlank()) {
                val launch = appCtx.packageManager.getLaunchIntentForPackage(lastPkg)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    appCtx.startActivity(launch)
                    Handler(Looper.getMainLooper()).postDelayed({
                        val ctrl = MediaListenerService.getActiveController(appCtx)
                        if (ctrl != null) {
                            ctrl.transportControls.play()
                        } else {
                            val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
                            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
                        }
                    }, 900L)
                }
            }
        }, 450L)
    }

    private fun scheduleSleepAlarm(context: Context, triggerAtWallMs: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context,
            99,
            Intent(context, MusicWidgetProvider::class.java).apply { action = ACTION_TIMER_EXPIRED },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtWallMs, pi)
    }

    private fun cancelSleepAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context,
            99,
            Intent(context, MusicWidgetProvider::class.java).apply { action = ACTION_TIMER_EXPIRED },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pi)
    }

    private fun scheduleRevertTimerIcon(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context,
            98,
            Intent(context, MusicWidgetProvider::class.java).apply { action = ACTION_TIMER_REVERT },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.set(
            AlarmManager.ELAPSED_REALTIME,
            SystemClock.elapsedRealtime() + 2600L,
            pi
        )
    }

    private fun sendMediaKey(audioManager: AudioManager, keyCode: Int) {
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    companion object {
        const val ACTION_PREV = "com.personal.nothingmusicwidget.ACTION_PREV"
        const val ACTION_PLAY_PAUSE = "com.personal.nothingmusicwidget.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.personal.nothingmusicwidget.ACTION_NEXT"
        const val ACTION_VOL_UP = "com.personal.nothingmusicwidget.ACTION_VOL_UP"
        const val ACTION_VOL_DOWN = "com.personal.nothingmusicwidget.ACTION_VOL_DOWN"
        const val ACTION_VOL_SET = "com.personal.nothingmusicwidget.ACTION_VOL_SET"
        const val ACTION_TIMER_TOGGLE = "com.personal.nothingmusicwidget.ACTION_TIMER_TOGGLE"
        const val ACTION_TIMER_MINUS = "com.personal.nothingmusicwidget.ACTION_TIMER_MINUS"
        const val ACTION_TIMER_PLUS = "com.personal.nothingmusicwidget.ACTION_TIMER_PLUS"
        const val ACTION_TIMER_REVERT = "com.personal.nothingmusicwidget.ACTION_TIMER_REVERT"
        const val ACTION_TIMER_EXPIRED = "com.personal.nothingmusicwidget.ACTION_TIMER_EXPIRED"
        const val ACTION_OUTPUT_SWITCH = "com.personal.nothingmusicwidget.ACTION_OUTPUT_SWITCH"
        const val ACTION_OPEN_PLAYER = "com.personal.nothingmusicwidget.ACTION_OPEN_PLAYER"
        const val ACTION_TOGGLE_ECO = "com.personal.nothingmusicwidget.ACTION_TOGGLE_ECO"

        private const val EXTRA_VOL_PERCENT = "extra_vol_percent"

        private val btBatteryMethod: java.lang.reflect.Method? by lazy {
            runCatching { BluetoothDevice::class.java.getMethod("getBatteryLevel") }.getOrNull()
        }

        private var lastSongKey: String = ""
        private var cachedSongBmp: android.graphics.Bitmap? = null
        private var lastAlbumKey: String = ""
        private var cachedAlbumBmp: android.graphics.Bitmap? = null
        private var lastBandKey: String = ""
        private var cachedBandBmp: android.graphics.Bitmap? = null
        private var lastVolKey: String = ""
        private var cachedVolBmp: android.graphics.Bitmap? = null
        private var cachedOutputPair: Pair<String, Boolean>? = null
        private var cachedOutputMs: Long = 0L
        private var cachedBtBattery: Int = -1
        private var cachedBtBatteryMs: Long = 0L

        private fun invalidateRouteCaches() {
            cachedOutputMs = 0L
            cachedBtBatteryMs = 0L
        }

        fun hasAnyWidgets(context: Context): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, MusicWidgetProvider::class.java)
            return manager.getAppWidgetIds(component).isNotEmpty()
        }

        fun updateVisualizerOnly(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, MusicWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            val ecoOn = WidgetState.isEcoMode(context)
            val partial = RemoteViews(context.packageName, R.layout.widget_music_player)
            val visBitmap = DotMatrixRenderer.renderDotVisualizer(
                WidgetState.eqBars,
                WidgetState.isPlaying,
                220,
                40,
                ecoMode = ecoOn
            )
            partial.setImageViewBitmap(R.id.img_visualizer, visBitmap)
            manager.partiallyUpdateAppWidget(ids, partial)
        }

        fun updateAllWidgets(context: Context, syncSession: Boolean = true) {
            if (syncSession) {
                MediaListenerService.refreshFromActiveSession(context)
            }
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, MusicWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }

        private fun scheduleDelayedSync(context: Context) {
            val appCtx = context.applicationContext
            val h = Handler(Looper.getMainLooper())
            for (delayMs in longArrayOf(150L, 450L, 900L)) {
                h.postDelayed({
                    MediaListenerService.refreshFromActiveSession(appCtx)
                    updateAllWidgets(appCtx, syncSession = false)
                    LockScreenPlayerActivity.notifyMediaChanged()
                }, delayMs)
            }
        }

        private fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_music_player)
            val ecoOn = WidgetState.isEcoMode(context)

            views.setInt(
                R.id.widget_root,
                "setBackgroundResource",
                if (ecoOn) R.drawable.widget_bg_eco else R.drawable.widget_bg
            )
            views.setInt(
                R.id.btn_output_device,
                "setBackgroundResource",
                if (ecoOn) R.drawable.pill_eco_bg else R.drawable.pill_bg
            )

            // Compact song title only in dot-matrix form at top-left of album card
            val songColor = if (ecoOn) 0xFF9E9E9E.toInt() else 0xFFFFFFFF.toInt()
            val songKey = "${WidgetState.songTitle}|$songColor"
            val songDotBitmap = if (songKey == lastSongKey && cachedSongBmp?.isRecycled == false) {
                cachedSongBmp!!
            } else {
                DotMatrixRenderer.renderDotMatrixText(WidgetState.songTitle, 280, 16, songColor).also {
                    lastSongKey = songKey
                    cachedSongBmp = it
                }
            }
            views.setImageViewBitmap(R.id.img_dot_song_title, songDotBitmap)

            // Album card: Samsung Ultra Power Saving pitch-black card when ECO is ON
            val artHash = WidgetState.albumArt?.let { System.identityHashCode(it) } ?: 0
            val albumKey = "$ecoOn|$artHash"
            val albumBitmap = if (albumKey == lastAlbumKey && cachedAlbumBmp?.isRecycled == false) {
                cachedAlbumBmp!!
            } else {
                (if (ecoOn) {
                    DotMatrixRenderer.renderEcoAlbumCard(300, 170)
                } else {
                    DotMatrixRenderer.renderAlbumCard(WidgetState.albumArt, 300, 170)
                }).also {
                    lastAlbumKey = albumKey
                    cachedAlbumBmp = it
                }
            }
            views.setImageViewBitmap(R.id.img_album_card, albumBitmap)

            // Detailed dot-matrix visualizer (no text)
            val visBitmap = DotMatrixRenderer.renderDotVisualizer(
                WidgetState.eqBars,
                WidgetState.isPlaying,
                220,
                40,
                ecoMode = ecoOn
            )
            views.setImageViewBitmap(R.id.img_visualizer, visBitmap)

            // Band / artist name in Nothing dot-matrix font at bottom
            val bandColor = if (ecoOn) 0xFF888888.toInt() else 0xFFEFEFEF.toInt()
            val bandKey = "${WidgetState.artistName}|$bandColor"
            val bandBitmap = if (bandKey == lastBandKey && cachedBandBmp?.isRecycled == false) {
                cachedBandBmp!!
            } else {
                DotMatrixRenderer.renderDotMatrixText(WidgetState.artistName, 320, 28, bandColor).also {
                    lastBandKey = bandKey
                    cachedBandBmp = it
                }
            }
            views.setImageViewBitmap(R.id.img_dot_band_name, bandBitmap)

            // Dot-matrix volume bar
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val volKey = "$curVol|$maxVol|$ecoOn"
            val volBitmap = if (volKey == lastVolKey && cachedVolBmp?.isRecycled == false) {
                cachedVolBmp!!
            } else {
                DotMatrixRenderer.renderVolumeBar(curVol, maxVol, 44, 180, ecoMode = ecoOn).also {
                    lastVolKey = volKey
                    cachedVolBmp = it
                }
            }
            views.setImageViewBitmap(R.id.img_volume_bar, volBitmap)

            // Dot-matrix Play / Pause icon
            views.setImageViewResource(
                R.id.btn_play_pause,
                if (WidgetState.isPlaying) R.drawable.ic_pause_dot else R.drawable.ic_play_dot
            )

            // Output device pill ("OnePlus" or "Phone") + readable battery icon & %
            val outputInfo = resolveOutputDevice(context, audioManager)
            views.setTextViewText(R.id.txt_output_device, outputInfo.first)
            views.setImageViewResource(
                R.id.img_output_icon,
                if (outputInfo.second) R.drawable.ic_buds else R.drawable.ic_phone_speaker
            )
            views.setImageViewResource(
                R.id.img_battery_device_icon,
                if (outputInfo.second) R.drawable.ic_buds else R.drawable.ic_phone_speaker
            )
            val batteryPct = if (outputInfo.second) {
                resolveBluetoothBattery(context)
            } else {
                resolvePhoneBattery(context)
            }
            val pctText = if (batteryPct in 0..100) "$batteryPct%" else "--"
            views.setTextViewText(
                R.id.txt_battery_pct,
                if (ecoOn) "ECO $pctText" else pctText
            )
            views.setTextColor(
                R.id.txt_battery_pct,
                if (ecoOn) 0xFF9C9C9C.toInt() else 0xFFE0E0E0.toInt()
            )
            views.setOnClickPendingIntent(R.id.btn_widget_eco, actionIntent(context, ACTION_TOGGLE_ECO, 25))

            // Sleep Timer middle box (shows duration for 2.5s when adjusting, otherwise Sleep Timer icon)
            val timerOn = WidgetState.isTimerEnabled(context)
            views.setInt(
                R.id.btn_timer_toggle,
                "setBackgroundResource",
                if (timerOn) R.drawable.buds_box_selected_bg else R.drawable.buds_box_bg
            )

            val showDuration = System.currentTimeMillis() < WidgetState.showTimerTextUntilMs
            if (showDuration) {
                val label = WidgetState.formatTimerLabel(WidgetState.getTimerMinutes(context))
                val textColor = if (timerOn) 0xFF161616.toInt() else 0xFFFFFFFF.toInt()
                val timerBitmap = DotMatrixRenderer.renderDotMatrixText(label, 120, 32, textColor)
                views.setImageViewBitmap(R.id.img_timer_center, timerBitmap)
                views.setInt(R.id.img_timer_center, "setColorFilter", 0)
            } else {
                views.setImageViewResource(R.id.img_timer_center, R.drawable.ic_sleep_timer)
                views.setInt(
                    R.id.img_timer_center,
                    "setColorFilter",
                    if (timerOn) 0xFF161616.toInt() else 0xFFFFFFFF.toInt()
                )
            }

            // Click intents
            views.setOnClickPendingIntent(R.id.btn_prev, actionIntent(context, ACTION_PREV, 0))
            views.setOnClickPendingIntent(R.id.btn_play_pause, actionIntent(context, ACTION_PLAY_PAUSE, 1))
            views.setOnClickPendingIntent(R.id.btn_next, actionIntent(context, ACTION_NEXT, 2))
            views.setOnClickPendingIntent(R.id.btn_vol_up, actionIntent(context, ACTION_VOL_UP, 3))
            views.setOnClickPendingIntent(R.id.btn_vol_down, actionIntent(context, ACTION_VOL_DOWN, 4))
            views.setOnClickPendingIntent(R.id.btn_output_device, actionIntent(context, ACTION_OUTPUT_SWITCH, 5))
            val openPlayerPi = PendingIntent.getActivity(
                context,
                6,
                Intent(context, OpenPlayerActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.btn_open_player, openPlayerPi)

            // 5 volume bar tap zones
            views.setOnClickPendingIntent(R.id.vol_zone_5, volSetIntent(context, 100, 10))
            views.setOnClickPendingIntent(R.id.vol_zone_4, volSetIntent(context, 80, 11))
            views.setOnClickPendingIntent(R.id.vol_zone_3, volSetIntent(context, 60, 12))
            views.setOnClickPendingIntent(R.id.vol_zone_2, volSetIntent(context, 40, 13))
            views.setOnClickPendingIntent(R.id.vol_zone_1, volSetIntent(context, 20, 14))

            // Sleep timer buttons
            views.setOnClickPendingIntent(R.id.btn_timer_minus, actionIntent(context, ACTION_TIMER_MINUS, 20))
            views.setOnClickPendingIntent(R.id.btn_timer_toggle, actionIntent(context, ACTION_TIMER_TOGGLE, 21))
            views.setOnClickPendingIntent(R.id.btn_timer_plus, actionIntent(context, ACTION_TIMER_PLUS, 22))

            manager.updateAppWidget(appWidgetId, views)
        }

        private fun resolveOutputDevice(context: Context, audioManager: AudioManager): Pair<String, Boolean> {
            val now = SystemClock.elapsedRealtime()
            cachedOutputPair?.takeIf { now - cachedOutputMs < 10_000L }?.let { return it }

            val result = resolveOutputDeviceFresh(context, audioManager)
            cachedOutputPair = result
            cachedOutputMs = now
            return result
        }

        private fun resolveOutputDeviceFresh(context: Context, @Suppress("UNUSED_PARAMETER") audioManager: AudioManager): Pair<String, Boolean> {
            // 1. Check MediaRouter2 systemController.selectedRoutes (matches SystemMR2Provider route ID & name)
            try {
                val routes = MediaRouter2.getInstance(context).systemController.selectedRoutes
                if (routes.isNotEmpty()) {
                    val active = routes.first()
                    val id = active.id
                    val t = active.type
                    val rawName = active.name?.toString()?.trim().orEmpty()
                    if (id.contains("BUILTIN_SPEAKER", ignoreCase = true) ||
                        t == MediaRoute2Info.TYPE_BUILTIN_SPEAKER ||
                        rawName.equals("Phone", ignoreCase = true) ||
                        rawName.equals("This phone", ignoreCase = true)
                    ) {
                        return Pair("Phone", false)
                    }
                    if (t == MediaRoute2Info.TYPE_BLUETOOTH_A2DP ||
                        t == MediaRoute2Info.TYPE_BLE_HEADSET ||
                        t == MediaRoute2Info.TYPE_HEARING_AID
                    ) {
                        val shortName = when {
                            rawName.contains("OnePlus", ignoreCase = true) ||
                                rawName.contains("1+", ignoreCase = true) -> "OnePlus"
                            rawName.isNotBlank() -> rawName.split(" ").firstOrNull() ?: "Buds"
                            else -> "Buds"
                        }
                        return Pair(shortName, true)
                    }
                }
            } catch (_: Exception) {
            }

            // 2. Fallback to classic MediaRouter.getSelectedRoute(ROUTE_TYPE_LIVE_AUDIO)
            try {
                @Suppress("DEPRECATION")
                val mr = context.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? android.media.MediaRouter
                @Suppress("DEPRECATION")
                val route = mr?.getSelectedRoute(android.media.MediaRouter.ROUTE_TYPE_LIVE_AUDIO)
                if (route != null) {
                    val name = route.name?.toString()?.trim().orEmpty()
                    val isBt = route.deviceType == android.media.MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH
                    if (!isBt || name.equals("Phone", ignoreCase = true) || name.equals("This phone", ignoreCase = true)) {
                        return Pair("Phone", false)
                    }
                    val shortName = when {
                        name.contains("OnePlus", ignoreCase = true) ||
                            name.contains("1+", ignoreCase = true) -> "OnePlus"
                        name.isNotBlank() -> name.split(" ").firstOrNull() ?: "Buds"
                        else -> "Buds"
                    }
                    return Pair(shortName, true)
                }
            } catch (_: Exception) {
            }

            return Pair("Phone", false)
        }

        private fun resolvePhoneBattery(context: Context): Int {
            return try {
                val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.coerceIn(0, 100) ?: -1
            } catch (_: Exception) {
                -1
            }
        }

        private fun resolveBluetoothBattery(context: Context): Int {
            val now = SystemClock.elapsedRealtime()
            if (now - cachedBtBatteryMs < 25_000L) return cachedBtBattery
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) != PackageManager.PERMISSION_GRANTED
            ) return -1

            val res = try {
                val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val adapter: BluetoothAdapter = bm?.adapter ?: return -1
                val method = btBatteryMethod ?: return -1
                var found = -1
                for (dev in adapter.bondedDevices) {
                    val level = method.invoke(dev) as? Int ?: -1
                    if (level in 0..100) {
                        found = level
                        break
                    }
                }
                found
            } catch (_: Exception) {
                -1
            }
            cachedBtBattery = res
            cachedBtBatteryMs = now
            return res
        }

        private fun actionIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, MusicWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun volSetIntent(context: Context, percent: Int, reqCode: Int): PendingIntent {
            val intent = Intent(context, MusicWidgetProvider::class.java).apply {
                action = ACTION_VOL_SET
                putExtra(EXTRA_VOL_PERCENT, percent)
            }
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
