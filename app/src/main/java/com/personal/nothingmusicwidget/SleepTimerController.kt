package com.personal.nothingmusicwidget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent

/**
 * Independent, playlist-proof sleep timer controller.
 * Uses exact/idle-allowed AlarmManager + in-process MediaListenerService watchdog +
 * multi-session pause + brief audio-focus grab so track/video changes in playlists
 * never cancel or bypass the timer.
 */
object SleepTimerController {

    @Volatile
    private var lastExpiredElapsedMs: Long = 0L

    fun schedule(context: Context, endWallMs: Long) {
        val ctx = context.applicationContext
        val alarmManager = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmPendingIntent(ctx)
        alarmManager.cancel(pi)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endWallMs, pi)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endWallMs, pi)
                }
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endWallMs, pi)
            }
        } catch (_: Exception) {
            try {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endWallMs, pi)
            } catch (_: Exception) {
                alarmManager.set(AlarmManager.RTC_WAKEUP, endWallMs, pi)
            }
        }
        MediaListenerService.syncSleepTimerWatchdog(ctx)
    }

    fun cancel(context: Context) {
        val ctx = context.applicationContext
        val alarmManager = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(alarmPendingIntent(ctx))
        MediaListenerService.syncSleepTimerWatchdog(ctx)
    }

    fun wasRecentlyExpired(): Boolean {
        val elapsed = SystemClock.elapsedRealtime() - lastExpiredElapsedMs
        return lastExpiredElapsedMs > 0L && elapsed in 0L..3_000L
    }

    fun checkAndExpireIfDue(context: Context): Boolean {
        val ctx = context.applicationContext
        if (!WidgetState.isTimerEnabled(ctx)) return false
        val endMs = WidgetState.getTimerEndMs(ctx)
        if (endMs > 0L && System.currentTimeMillis() >= endMs) {
            expireNow(ctx)
            return true
        }
        return false
    }

    fun expireNow(context: Context) {
        val ctx = context.applicationContext
        lastExpiredElapsedMs = SystemClock.elapsedRealtime()
        val mins = WidgetState.getTimerMinutes(ctx)
        WidgetState.setTimerState(ctx, false, mins, 0L)
        WidgetState.showTimerTextUntilMs = 0L
        cancel(ctx)

        pauseAllActiveMedia(ctx)
        WidgetState.isPlaying = false
        MusicWidgetProvider.updateAllWidgets(ctx)
        LockScreenPlayerActivity.notifyMediaChanged()
    }

    fun pauseAllActiveMedia(context: Context) {
        val ctx = context.applicationContext
        var pausedAnySession = false
        if (MediaListenerService.isEnabled(ctx)) {
            val manager = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            val component = ComponentName(ctx, MediaListenerService::class.java)
            try {
                val sessions = manager?.getActiveSessions(component).orEmpty()
                for (c in sessions) {
                    val st = c.playbackState?.state ?: PlaybackState.STATE_NONE
                    if (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING) {
                        runCatching { c.transportControls.pause() }
                        pausedAnySession = true
                    }
                }
            } catch (_: Exception) {
            }
        }

        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null) {
            if (!pausedAnySession) {
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
            }
            // Brief transient audio-focus grab forces playlist video/music players to pause
            // even if they are mid-transition between two tracks/videos
            try {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .build()
                am.requestAudioFocus(req)
                Handler(Looper.getMainLooper()).postDelayed({
                    runCatching { am.abandonAudioFocusRequest(req) }
                }, 750L)
            } catch (_: Exception) {
            }
        }
    }

    private fun alarmPendingIntent(context: Context): PendingIntent {
        return PendingIntent.getBroadcast(
            context,
            99,
            Intent(context, MusicWidgetProvider::class.java).apply {
                action = MusicWidgetProvider.ACTION_TIMER_EXPIRED
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
