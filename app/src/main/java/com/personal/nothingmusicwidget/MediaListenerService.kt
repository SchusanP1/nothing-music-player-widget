package com.personal.nothingmusicwidget

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaRouter
import android.media.MediaRouter2
import android.media.MediaRouter2.ControllerCallback
import android.media.MediaRouter2.RouteCallback
import android.media.RouteDiscoveryPreference
import android.media.audiofx.Visualizer
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin

class MediaListenerService : NotificationListenerService() {

    private var sessionManager: MediaSessionManager? = null
    private var activeController: MediaController? = null

    private val handler = Handler(Looper.getMainLooper())
    private var visualizer: Visualizer? = null
    private var hasLiveFft = false
    private val fftBarsBuffer = FloatArray(20)
    private var phase = 0f
    private var loopRunning = false
    private var lastNotifCheckMs = 0L
    private var lastSyncedWidgetKey = ""

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!WidgetState.isPlaying || WidgetState.isEcoMode(this@MediaListenerService) || !MusicWidgetProvider.hasAnyWidgets(this@MediaListenerService)) {
                stopVisualizerLoop()
                return
            }
            val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            val interactive = powerManager?.isInteractive ?: true
            val unlocked = km?.isKeyguardLocked != true
            if (interactive && unlocked) {
                if (!hasLiveFft) {
                    val bars = FloatArray(20)
                    for (i in bars.indices) {
                        val wave = 0.45f + 0.35f * sin(phase + i * 0.55f) +
                            0.18f * sin(phase * 1.7f - i * 0.3f)
                        bars[i] = wave.coerceIn(0.12f, 0.96f)
                    }
                    WidgetState.eqBars = bars
                    phase += 0.42f
                }
                MusicWidgetProvider.updateVisualizerOnly(this@MediaListenerService)
            } else if (!interactive) {
                stopVisualizerLoop()
                return
            }
            handler.postDelayed(this, 1800L)
        }
    }

    private val sessionCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            syncFromController(activeController, fromLiveCallback = true)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            syncFromController(activeController, fromLiveCallback = true)
        }

        override fun onSessionDestroyed() {
            val component = ComponentName(this@MediaListenerService, MediaListenerService::class.java)
            try {
                pickAndBindController(sessionManager?.getActiveSessions(component))
            } catch (_: SecurityException) {
                pickAndBindController(null)
            }
        }
    }

    private val activeSessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            pickAndBindController(controllers)
        }

    private var proximitySensorManager: SensorManager? = null
    private var proximityListener: SensorEventListener? = null
    private val proximityTimeoutRunnable = Runnable {
        unregisterOneShotProximity()
        launchLockScreenIfReady()
    }

    private fun unregisterOneShotProximity() {
        handler.removeCallbacks(proximityTimeoutRunnable)
        proximityListener?.let { l ->
            runCatching { proximitySensorManager?.unregisterListener(l) }
        }
        proximityListener = null
    }

    private fun launchLockScreenIfReady() {
        if (WidgetState.isEndedUntilMusicPlays(this@MediaListenerService)) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (pm?.isInteractive == true &&
            km?.isKeyguardLocked == true &&
            WidgetState.isLockScreenPlayerEnabled(this@MediaListenerService) &&
            hasPlayableMedia(this@MediaListenerService)
        ) {
            launchLockScreenPlayer()
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_USER_PRESENT) {
                unregisterOneShotProximity()
                handler.removeCallbacks(screenSleepCleanupRunnable)
                handler.removeCallbacks(screenWakeRunnable)
                LockScreenPlayerActivity.closeIfRunning()
                if (!isActivelyPlayingMedia(this@MediaListenerService)) {
                    if (!WidgetState.isEndedUntilMusicPlays(this@MediaListenerService)) {
                        enterEndedStandby(this@MediaListenerService)
                        handler.postDelayed({
                            android.os.Process.killProcess(android.os.Process.myPid())
                        }, 200L)
                    }
                    return
                }
                if (WidgetState.isPlaying && MusicWidgetProvider.hasAnyWidgets(this@MediaListenerService)) {
                    startVisualizerLoop()
                }
                return
            }
            if (!WidgetState.isLockScreenPlayerEnabled(this@MediaListenerService)) {
                if (action == Intent.ACTION_SCREEN_OFF) {
                    unregisterOneShotProximity()
                    handler.removeCallbacks(screenWakeRunnable)
                    stopVisualizerLoop()
                }
                return
            }
            if (!hasPlayableMedia(this@MediaListenerService)) {
                unregisterOneShotProximity()
                handler.removeCallbacks(screenWakeRunnable)
                LockScreenPlayerActivity.closeIfRunning()
                if (action == Intent.ACTION_SCREEN_OFF) stopVisualizerLoop()
                return
            }

            if (action == Intent.ACTION_SCREEN_OFF) {
                stopVisualizerLoop()
                unregisterOneShotProximity()
                handler.removeCallbacks(screenWakeRunnable)
                // Close after sleep completes so keyguard returns un-occluded before next wake.
                handler.postDelayed(screenSleepCleanupRunnable, 300L)
            } else if (action == Intent.ACTION_SCREEN_ON) {
                handler.removeCallbacks(screenSleepCleanupRunnable)
                handler.removeCallbacks(screenWakeRunnable)
                handler.postDelayed(screenWakeRunnable, 350L)
            }
        }
    }

    private val screenSleepCleanupRunnable = Runnable {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm?.isInteractive == false) {
            LockScreenPlayerActivity.closeIfRunning()
        }
    }

    private val screenWakeRunnable = Runnable {
        if (WidgetState.isEndedUntilMusicPlays(this@MediaListenerService)) return@Runnable
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (pm?.isInteractive != true ||
            km?.isKeyguardLocked != true ||
            !WidgetState.isLockScreenPlayerEnabled(this@MediaListenerService) ||
            !hasPlayableMedia(this@MediaListenerService)
        ) {
            return@Runnable
        }
        val sm = proximitySensorManager ?: (getSystemService(Context.SENSOR_SERVICE) as? SensorManager)
        proximitySensorManager = sm
        val prox = sm?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        if (prox == null) {
            launchLockScreenIfReady()
            return@Runnable
        }
        unregisterOneShotProximity()
        val threshold = minOf(prox.maximumRange, 3f)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                unregisterOneShotProximity()
                val dist = event.values.firstOrNull() ?: threshold
                if (dist >= threshold) {
                    launchLockScreenIfReady()
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        proximityListener = listener
        if (sm.registerListener(listener, prox, SensorManager.SENSOR_DELAY_FASTEST, handler)) {
            handler.postDelayed(proximityTimeoutRunnable, 180L)
        } else {
            proximityListener = null
            launchLockScreenIfReady()
        }
    }

    private fun launchLockScreenPlayer() {
        if (WidgetState.isEndedUntilMusicPlays(this)) return
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km?.isKeyguardLocked != true) return
        val i = Intent(this, LockScreenPlayerActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
        }
        startActivity(i)
    }

    @Suppress("DEPRECATION")
    private val routeCallback = object : MediaRouter.SimpleCallback() {
        override fun onRouteSelected(router: MediaRouter?, type: Int, info: MediaRouter.RouteInfo?) {
            MusicWidgetProvider.updateAllWidgets(this@MediaListenerService)
        }

        override fun onRouteChanged(router: MediaRouter?, info: MediaRouter.RouteInfo?) {
            MusicWidgetProvider.updateAllWidgets(this@MediaListenerService)
        }
    }

    private val mr2RouteCallback = object : RouteCallback() {}

    private val mr2ControllerCallback = object : ControllerCallback() {
        override fun onControllerUpdated(controller: MediaRouter2.RoutingController) {
            MusicWidgetProvider.updateAllWidgets(this@MediaListenerService)
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            MusicWidgetProvider.updateAllWidgets(this@MediaListenerService)
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            MusicWidgetProvider.updateAllWidgets(this@MediaListenerService)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instanceRef = java.lang.ref.WeakReference(this)
        scheduleSleepWatchdogInternal()
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.registerAudioDeviceCallback(audioDeviceCallback, handler)
            @Suppress("DEPRECATION")
            val mr = getSystemService(Context.MEDIA_ROUTER_SERVICE) as? MediaRouter
            @Suppress("DEPRECATION")
            mr?.addCallback(MediaRouter.ROUTE_TYPE_LIVE_AUDIO, routeCallback)
            val mr2 = MediaRouter2.getInstance(this)
            mr2.registerRouteCallback(
                { it.run() },
                mr2RouteCallback,
                RouteDiscoveryPreference.Builder(emptyList(), false).build()
            )
            mr2.registerControllerCallback({ it.run() }, mr2ControllerCallback)
        } catch (_: Exception) {
        }
        val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        sessionManager = manager
        val component = ComponentName(this, MediaListenerService::class.java)
        try {
            manager.addOnActiveSessionsChangedListener(activeSessionsListener, component)
            pickAndBindController(manager.getActiveSessions(component))
        } catch (_: SecurityException) {
        }
    }

    override fun onListenerDisconnected() {
        try {
            unregisterReceiver(screenReceiver)
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.unregisterAudioDeviceCallback(audioDeviceCallback)
            @Suppress("DEPRECATION")
            val mr = getSystemService(Context.MEDIA_ROUTER_SERVICE) as? MediaRouter
            @Suppress("DEPRECATION")
            mr?.removeCallback(routeCallback)
            val mr2 = MediaRouter2.getInstance(this)
            mr2.unregisterRouteCallback(mr2RouteCallback)
            mr2.unregisterControllerCallback(mr2ControllerCallback)
        } catch (_: Exception) {
        }
        stopVisualizerLoop()
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
        activeController?.unregisterCallback(sessionCallback)
        activeController = null
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(activeSessionsListener)
        } catch (_: Exception) {
        }
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val extras = sbn?.notification?.extras
        val hasMediaToken = extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true
        val activePkg = activeController?.packageName
        if (activeController != null && !hasMediaToken && sbn?.packageName != activePkg) {
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastNotifCheckMs < 900L && !hasMediaToken) return
        lastNotifCheckMs = now

        val component = ComponentName(this, MediaListenerService::class.java)
        try {
            val controllers = sessionManager?.getActiveSessions(component)
            if (controllers != null) {
                pickAndBindController(controllers)
            }
        } catch (_: SecurityException) {
        }
    }

    private fun pickAndBindController(controllers: List<MediaController>?) {
        val playable = controllers?.filter { isPlayableController(it) }.orEmpty()
        if (playable.isEmpty()) {
            activeController?.unregisterCallback(sessionCallback)
            activeController = null
            WidgetState.isPlaying = false
            stopVisualizerLoop()
            LockScreenPlayerActivity.closeIfRunning()
            MusicWidgetProvider.updateAllWidgets(this)
            return
        }

        val currentToken = activeController?.sessionToken
        val preferred = playable.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: playable.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_BUFFERING
        } ?: playable.firstOrNull {
            currentToken != null && it.sessionToken == currentToken
        } ?: playable.first()

        if (activeController?.sessionToken != preferred.sessionToken) {
            activeController?.unregisterCallback(sessionCallback)
            activeController = preferred
            preferred.registerCallback(sessionCallback, handler)
            lastSyncedWidgetKey = ""
        }
        syncFromController(preferred)
    }

    private val sleepWatchdogRunnable = object : Runnable {
        override fun run() {
            if (!WidgetState.isTimerEnabled(this@MediaListenerService)) return
            if (!SleepTimerController.checkAndExpireIfDue(this@MediaListenerService)) {
                val rem = (WidgetState.getTimerEndMs(this@MediaListenerService) - System.currentTimeMillis())
                    .coerceIn(1_000L, 15_000L)
                handler.postDelayed(this, rem)
            }
        }
    }

    private fun scheduleSleepWatchdogInternal() {
        handler.removeCallbacks(sleepWatchdogRunnable)
        if (!WidgetState.isTimerEnabled(this)) return
        if (!SleepTimerController.checkAndExpireIfDue(this)) {
            val rem = (WidgetState.getTimerEndMs(this) - System.currentTimeMillis())
                .coerceIn(500L, 15_000L)
            handler.postDelayed(sleepWatchdogRunnable, rem)
        }
    }

    private fun syncFromController(controller: MediaController?, fromLiveCallback: Boolean = false) {
        if (controller == null) return
        val stateVal = controller.playbackState?.state ?: PlaybackState.STATE_NONE
        if (WidgetState.isEndedUntilMusicPlays(this)) {
            if (fromLiveCallback && stateVal == PlaybackState.STATE_PLAYING) {
                WidgetState.setEndedUntilMusicPlays(this, false)
            } else {
                stopVisualizerLoop()
                return
            }
        }
        if (SleepTimerController.checkAndExpireIfDue(this)) return
        if (SleepTimerController.wasRecentlyExpired() &&
            (stateVal == PlaybackState.STATE_PLAYING || stateVal == PlaybackState.STATE_BUFFERING)
        ) {
            runCatching { controller.transportControls.pause() }
            return
        }
        syncFromControllerSnapshot(this, controller)

        LocalLyricsFinder.prefetchOfflineAsync(
            this,
            controller,
            WidgetState.artistName,
            WidgetState.songTitle
        )

        if (stateVal == PlaybackState.STATE_NONE || stateVal == PlaybackState.STATE_STOPPED) {
            WidgetState.isPlaying = false
            stopVisualizerLoop()
            if (!hasPlayableMedia(this)) {
                LockScreenPlayerActivity.closeIfRunning()
            }
            MusicWidgetProvider.updateAllWidgets(this)
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            if (km?.isKeyguardLocked != true) {
                if (LockScreenPlayerActivity.isRunning) {
                    LockScreenPlayerActivity.closeIfRunning()
                }
            } else {
                LockScreenPlayerActivity.notifyMediaChanged()
            }
            return
        }

        val playing = WidgetState.isPlaying
        if (playing) {
            startVisualizerLoop()
        } else {
            stopVisualizerLoop()
        }
        val widgetKey = "$stateVal|${WidgetState.songTitle}|${WidgetState.artistName}|$playing|${System.identityHashCode(WidgetState.albumArt)}"
        if (widgetKey != lastSyncedWidgetKey) {
            lastSyncedWidgetKey = widgetKey
            MusicWidgetProvider.updateAllWidgets(this, syncSession = false)
        }
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km?.isKeyguardLocked != true) {
            if (LockScreenPlayerActivity.isRunning) {
                LockScreenPlayerActivity.closeIfRunning()
            }
        } else {
            LockScreenPlayerActivity.notifyMediaChanged()
        }
    }

    private fun startVisualizerLoop() {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val canAnimate = !WidgetState.isEcoMode(this) &&
            MusicWidgetProvider.hasAnyWidgets(this) &&
            (pm?.isInteractive != false) &&
            (km?.isKeyguardLocked != true)
        if (!canAnimate) {
            stopVisualizerLoop()
            if (WidgetState.isEcoMode(this)) {
                WidgetState.eqBars = FloatArray(20) { 0.14f }
            }
            return
        }
        if (loopRunning) return
        loopRunning = true
        attachVisualizer()
        handler.post(tickRunnable)
    }

    private fun stopVisualizerLoop() {
        loopRunning = false
        handler.removeCallbacks(tickRunnable)
        releaseVisualizer()
    }

    private fun attachVisualizer() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return

        try {
            val vis = Visualizer(0).apply {
                captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(512)
                setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, samplingRate: Int) {}
                    override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                        if (fft == null || fft.size < 8) return
                        hasLiveFft = true
                        val bars = fftBarsBuffer
                        val bins = fft.size / 2
                        for (b in bars.indices) {
                            val startBin = (1 + (b * b * (bins - 2)) / (bars.size * bars.size)).coerceIn(1, bins - 1)
                            val endBin = (1 + ((b + 1) * (b + 1) * (bins - 2)) / (bars.size * bars.size))
                                .coerceIn(startBin, bins - 1)
                            var sum = 0f
                            var count = 0
                            for (k in startBin..endBin) {
                                val re = fft[2 * k].toFloat()
                                val im = fft[2 * k + 1].toFloat()
                                sum += hypot(re, im)
                                count++
                            }
                            val avg = if (count > 0) sum / count else 0f
                            val normalized = (ln(1f + avg) / 4.2f).coerceIn(0.10f, 1.0f)
                            bars[b] = (WidgetState.eqBars[b] * 0.35f + normalized * 0.65f)
                        }
                        WidgetState.eqBars = bars
                    }
                }, (Visualizer.getMaxCaptureRate() / 2).coerceAtMost(2000), false, true)
                enabled = true
            }
            visualizer = vis
        } catch (_: Exception) {
            hasLiveFft = false
        }
    }

    private fun releaseVisualizer() {
        try {
            visualizer?.enabled = false
            visualizer?.release()
        } catch (_: Exception) {
        }
        visualizer = null
        hasLiveFft = false
    }

    override fun onDestroy() {
        unregisterOneShotProximity()
        handler.removeCallbacks(screenWakeRunnable)
        handler.removeCallbacks(screenSleepCleanupRunnable)
        handler.removeCallbacks(sleepWatchdogRunnable)
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var instanceRef: java.lang.ref.WeakReference<MediaListenerService>? = null

        @Volatile
        private var pendingArtUriKey: String = ""

        fun syncFromControllerSnapshot(context: Context, controller: MediaController?): Boolean {
            if (controller == null) return false
            val metadata = controller.metadata
            val state = controller.playbackState

            val prevTitle = WidgetState.songTitle
            val prevArtist = WidgetState.artistName
            val prevArt = WidgetState.albumArt
            val prevPlaying = WidgetState.isPlaying

            WidgetState.saveLastPackageName(context, controller.packageName)

            val newTitle = (
                metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                    ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                )?.takeIf { it.isNotBlank() } ?: "Unknown Track"

            val newArtist = (
                metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                    ?: metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
                )?.takeIf { it.isNotBlank() } ?: "EQUILIBRIUM MUSIC"

            val trackChanged = newTitle != prevTitle || newArtist != prevArtist
            WidgetState.songTitle = newTitle
            WidgetState.artistName = newArtist

            val art = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            if (art != null) {
                pendingArtUriKey = ""
                WidgetState.albumArt = art
            } else {
                val artUriStr = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
                    ?: metadata?.getString(MediaMetadata.METADATA_KEY_ART_URI)
                    ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
                if (!artUriStr.isNullOrBlank()) {
                    val uriKey = "$newTitle|$newArtist|$artUriStr"
                    if (uriKey != pendingArtUriKey) {
                        pendingArtUriKey = uriKey
                        if (trackChanged) {
                            WidgetState.albumArt = null
                        }
                        val appCtx = context.applicationContext
                        kotlin.concurrent.thread(name = "AlbumArtLoader") {
                            val bmp = runCatching {
                                val uri = android.net.Uri.parse(artUriStr)
                                appCtx.contentResolver.openInputStream(uri)?.use { stream ->
                                    android.graphics.BitmapFactory.decodeStream(stream)
                                }
                            }.getOrNull()
                            if (bmp != null && pendingArtUriKey == uriKey) {
                                WidgetState.albumArt = bmp
                                Handler(Looper.getMainLooper()).post {
                                    MusicWidgetProvider.updateAllWidgets(appCtx)
                                    val km = appCtx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                                    if (km?.isKeyguardLocked == true) {
                                        LockScreenPlayerActivity.notifyMediaChanged()
                                    } else if (LockScreenPlayerActivity.isRunning) {
                                        LockScreenPlayerActivity.closeIfRunning()
                                    }
                                }
                            }
                        }
                    }
                } else if (trackChanged) {
                    pendingArtUriKey = ""
                    WidgetState.albumArt = null
                }
            }

            val stateVal = state?.state ?: PlaybackState.STATE_NONE
            WidgetState.isPlaying = stateVal == PlaybackState.STATE_PLAYING

            return prevTitle != WidgetState.songTitle ||
                prevArtist != WidgetState.artistName ||
                prevArt !== WidgetState.albumArt ||
                prevPlaying != WidgetState.isPlaying
        }

        fun refreshFromActiveSession(context: Context): MediaController? {
            val controller = getActiveController(context)
            if (controller != null) {
                syncFromControllerSnapshot(context, controller)
            }
            return controller
        }

        fun getActiveNotificationExtras(packageName: String?): Bundle? {
            if (packageName.isNullOrBlank()) return null
            val svc = instanceRef?.get() ?: return null
            return try {
                svc.activeNotifications
                    ?.firstOrNull { it.packageName == packageName }
                    ?.notification
                    ?.extras
            } catch (_: Exception) {
                null
            }
        }

        fun enterEndedStandby(context: Context) {
            val appCtx = context.applicationContext
            WidgetState.setEndedUntilMusicPlays(appCtx, true)
            instanceRef?.get()?.let { svc ->
                svc.handler.removeCallbacks(svc.screenWakeRunnable)
                svc.handler.removeCallbacks(svc.screenSleepCleanupRunnable)
                svc.unregisterOneShotProximity()
                svc.stopVisualizerLoop()
            }
            LockScreenPlayerActivity.closeIfRunning()
        }

        fun syncSleepTimerWatchdog(context: Context) {
            val svc = instanceRef?.get() ?: return
            svc.handler.post { svc.scheduleSleepWatchdogInternal() }
        }

        fun syncEcoState(context: Context) {
            val svc = instanceRef?.get() ?: return
            svc.handler.post {
                if (WidgetState.isEcoMode(context) || !WidgetState.isPlaying) {
                    svc.stopVisualizerLoop()
                    WidgetState.eqBars = FloatArray(20) { 0.14f }
                } else {
                    svc.startVisualizerLoop()
                }
                MusicWidgetProvider.updateAllWidgets(svc)
            }
        }

        fun isEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            val component = ComponentName(context, MediaListenerService::class.java).flattenToString()
            return flat.contains(component)
        }

        fun isPlayableController(controller: MediaController): Boolean {
            val st = controller.playbackState?.state ?: return false
            val validState = st == PlaybackState.STATE_PLAYING ||
                st == PlaybackState.STATE_PAUSED ||
                st == PlaybackState.STATE_BUFFERING
            if (!validState) return false
            val title = controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            return !title.isNullOrBlank()
        }

        fun hasPlayableMedia(context: Context): Boolean {
            if (!isEnabled(context)) return false
            val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
                ?: return false
            val component = ComponentName(context, MediaListenerService::class.java)
            return try {
                manager.getActiveSessions(component).any { isPlayableController(it) }
            } catch (_: SecurityException) {
                false
            }
        }

        fun isActivelyPlayingMedia(context: Context): Boolean {
            if (isEnabled(context)) {
                val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
                val component = ComponentName(context, MediaListenerService::class.java)
                val sessionPlaying = try {
                    manager?.getActiveSessions(component)?.any { c ->
                        val st = c.playbackState?.state
                        st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING
                    } == true
                } catch (_: SecurityException) {
                    false
                }
                if (sessionPlaying) return true
            }
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            return am?.isMusicActive == true
        }

        fun getActiveController(context: Context): MediaController? {
            if (!isEnabled(context)) return null
            val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
                ?: return null
            val component = ComponentName(context, MediaListenerService::class.java)
            return try {
                val list = manager.getActiveSessions(component).filter { isPlayableController(it) }
                list.firstOrNull {
                    it.playbackState?.state == PlaybackState.STATE_PLAYING
                } ?: list.firstOrNull {
                    it.playbackState?.state == PlaybackState.STATE_BUFFERING
                } ?: list.firstOrNull()
            } catch (_: SecurityException) {
                null
            }
        }
    }
}
