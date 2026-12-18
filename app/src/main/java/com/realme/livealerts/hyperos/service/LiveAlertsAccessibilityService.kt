package com.realme.livealerts.hyperos.service

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.realme.livealerts.hyperos.data.PrefsManager
import com.realme.livealerts.hyperos.engine.AlertStateBus
import com.realme.livealerts.hyperos.engine.DynamicIslandOverlayController
import com.realme.livealerts.hyperos.model.LiveAlertPayload
import com.realme.livealerts.hyperos.util.HyperOsHelper

/**
 * Persistent Xiaomi HyperOS 1.0 AccessibilityService hosting the ENTIRE Dynamic Island engine:
 * - TYPE_ACCESSIBILITY_OVERLAY WindowManager controller (survives Recent Apps clear)
 * - MediaSessionManager playback & album art observer
 * - TelephonyCallback / PhoneStateListener call state & Telecom controls
 * - Power / Charging broadcast receiver
 */
class LiveAlertsAccessibilityService : AccessibilityService(),
    AlertStateBus.StateListener,
    AlertStateBus.ActionDelegate {

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var prefsManager: PrefsManager
    private lateinit var overlayController: DynamicIslandOverlayController

    private var mediaSessionManager: MediaSessionManager? = null
    private var activeMediaController: MediaController? = null
    private var isMediaListenerRegistered = false

    private var telephonyManager: TelephonyManager? = null
    private var telephonyCallback: Any? = null
    @Suppress("DEPRECATION")
    private var legacyPhoneListener: PhoneStateListener? = null
    private var callStartElapsedMs: Long = 0L

    private var cachedAlbumArt: Bitmap? = null
    private val clearPausedMusicRunnable = Runnable {
        AlertStateBus.updateMusic(null)
    }

    private val activeSessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            bindBestMediaController(controllers)
        }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            pushCurrentMusicState()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            pushCurrentMusicState()
        }

        override fun onSessionDestroyed() {
            mainHandler.removeCallbacks(clearPausedMusicRunnable)
            activeMediaController?.unregisterCallback(this)
            activeMediaController = null
            AlertStateBus.updateMusic(null)
        }
    }

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_POWER_CONNECTED -> publishChargingAlert(autoHide = true)
                Intent.ACTION_POWER_DISCONNECTED -> AlertStateBus.updateCharging(null, 0L)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefsManager = PrefsManager(this)
        overlayController = DynamicIslandOverlayController(this, prefsManager)
        overlayController.attach()

        AlertStateBus.actionDelegate = this
        AlertStateBus.registerListener(this)
        AlertStateBus.setAccessibilityRunning(true)

        initMediaSessionObserver()
        initTelephonyObserver()
        registerPowerReceiver()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally minimal: canRetrieveWindowContent="false" ensures zero 90Hz UI lag.
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(clearPausedMusicRunnable)
        unregisterPowerReceiver()
        unregisterTelephonyObserver()
        unregisterMediaObserver()
        AlertStateBus.unregisterListener(this)
        AlertStateBus.setAccessibilityRunning(false)
        if (AlertStateBus.actionDelegate === this) {
            AlertStateBus.actionDelegate = null
        }
        if (::overlayController.isInitialized) {
            overlayController.detach()
        }
        cachedAlbumArt = null
        super.onDestroy()
    }

    // --- AlertStateBus.StateListener ---

    override fun onActiveAlertChanged(alert: LiveAlertPayload?) {
        if (::overlayController.isInitialized) {
            overlayController.updateAlert(alert)
        }
    }

    override fun onServiceStatusChanged() {
        // Re-attempt MediaSession binding when Notification Listener becomes active
        if (!isMediaListenerRegistered && HyperOsHelper.isNotificationListenerEnabled(this)) {
            initMediaSessionObserver()
        }
    }

    // --- MediaSessionManager ---

    private fun initMediaSessionObserver() {
        if (isMediaListenerRegistered) return
        val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        mediaSessionManager = msm
        val listenerComponent = ComponentName(this, LiveAlertsNotificationListener::class.java)
        try {
            msm.addOnActiveSessionsChangedListener(activeSessionsListener, listenerComponent, mainHandler)
            isMediaListenerRegistered = true
            bindBestMediaController(msm.getActiveSessions(listenerComponent))
        } catch (_: SecurityException) {
            isMediaListenerRegistered = false
        } catch (_: Throwable) {
            isMediaListenerRegistered = false
        }
    }

    private fun unregisterMediaObserver() {
        try {
            activeMediaController?.unregisterCallback(mediaCallback)
            if (isMediaListenerRegistered) {
                mediaSessionManager?.removeOnActiveSessionsChangedListener(activeSessionsListener)
            }
        } catch (_: Throwable) {
        } finally {
            activeMediaController = null
            isMediaListenerRegistered = false
        }
    }

    private fun bindBestMediaController(controllers: List<MediaController>?) {
        val chosen = controllers?.firstOrNull {
            val state = it.playbackState?.state
            state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
        } ?: controllers?.firstOrNull()

        if (chosen?.sessionToken != activeMediaController?.sessionToken) {
            activeMediaController?.unregisterCallback(mediaCallback)
            activeMediaController = chosen
            chosen?.registerCallback(mediaCallback, mainHandler)
        }
        pushCurrentMusicState()
    }

    private fun pushCurrentMusicState() {
        val controller = activeMediaController
        val pb = controller?.playbackState
        if (controller == null || pb == null) {
            mainHandler.removeCallbacks(clearPausedMusicRunnable)
            AlertStateBus.updateMusic(null)
            return
        }

        val state = pb.state
        val isPlaying = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
        val isPaused = state == PlaybackState.STATE_PAUSED

        if (!isPlaying && !isPaused) {
            mainHandler.removeCallbacks(clearPausedMusicRunnable)
            AlertStateBus.updateMusic(null)
            return
        }

        val meta = controller.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
            ?: "Playing Media"
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
            ?: controller.packageName
        val duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L

        val rawArt = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val scaledArt = downscaleBitmap(rawArt, 128)
        cachedAlbumArt = scaledArt

        val alert = LiveAlertPayload.MusicAlert(
            title = title,
            artist = artist,
            albumArt = scaledArt,
            isPlaying = isPlaying,
            positionMs = pb.position.coerceAtLeast(0L),
            durationMs = duration,
            positionTimestampMs = pb.lastPositionUpdateTime.takeIf { it > 0L }
                ?: SystemClock.elapsedRealtime(),
            playbackSpeed = pb.playbackSpeed.takeIf { it > 0f } ?: 1.0f,
            packageName = controller.packageName,
            accentColor = Color.parseColor("#38BDF8")
        )
        AlertStateBus.updateMusic(alert)

        mainHandler.removeCallbacks(clearPausedMusicRunnable)
        if (isPaused) {
            // Keep brief grace window so user can tap Play again, then stay 100% idle hidden
            mainHandler.postDelayed(clearPausedMusicRunnable, 8_000L)
        }
    }

    private fun downscaleBitmap(src: Bitmap?, maxDim: Int): Bitmap? {
        if (src == null || src.isRecycled) return null
        val w = src.width
        val h = src.height
        if (w <= maxDim && h <= maxDim) return src
        val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
        val targetW = (w * ratio).toInt().coerceAtLeast(1)
        val targetH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, targetW, targetH, true)
    }

    // --- TelephonyCallback / Call Controls ---

    private fun initTelephonyObserver() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
        telephonyManager = tm

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        handleTelephonyState(state)
                    }
                }
                telephonyCallback = cb
                tm.registerTelephonyCallback(mainExecutor, cb)
            } else {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        handleTelephonyState(state)
                    }
                }
                legacyPhoneListener = listener
                @Suppress("DEPRECATION")
                tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            }
        } catch (_: SecurityException) {
        }
    }

    private fun unregisterTelephonyObserver() {
        val tm = telephonyManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (telephonyCallback as? TelephonyCallback)?.let { tm.unregisterTelephonyCallback(it) }
            } else {
                @Suppress("DEPRECATION")
                legacyPhoneListener?.let { tm.listen(it, PhoneStateListener.LISTEN_NONE) }
            }
        } catch (_: Throwable) {
        }
    }

    private fun handleTelephonyState(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                callStartElapsedMs = SystemClock.elapsedRealtime()
                AlertStateBus.updateTelephonyCall(
                    LiveAlertPayload.CallAlert(
                        callerName = "Incoming Call",
                        statusText = "Ringing",
                        startTimeElapsedMs = callStartElapsedMs,
                        isIncoming = true,
                        isSpeakerOn = isSpeakerActive(),
                        packageName = null
                    )
                )
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                if (callStartElapsedMs == 0L) {
                    callStartElapsedMs = SystemClock.elapsedRealtime()
                }
                AlertStateBus.updateTelephonyCall(
                    LiveAlertPayload.CallAlert(
                        callerName = "Active Call",
                        statusText = "In Call",
                        startTimeElapsedMs = callStartElapsedMs,
                        isIncoming = false,
                        isSpeakerOn = isSpeakerActive(),
                        packageName = null
                    )
                )
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                callStartElapsedMs = 0L
                AlertStateBus.updateTelephonyCall(null)
            }
        }
    }

    // --- Power / Charging Receiver ---

    private fun registerPowerReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(this, powerReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    private fun unregisterPowerReceiver() {
        try {
            unregisterReceiver(powerReceiver)
        } catch (_: Throwable) {
        }
    }

    private fun publishChargingAlert(autoHide: Boolean) {
        if (!prefsManager.getConfig().showCharging) return
        val status = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = ((level * 100f) / scale).toInt().coerceIn(0, 100)
        val plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val voltage = status.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val temp = status.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        val isFast = plugged == BatteryManager.BATTERY_PLUGGED_AC
        val label = if (isFast) "Fast Charging" else "Charging"

        AlertStateBus.updateCharging(
            LiveAlertPayload.ChargingAlert(
                batteryPct = pct,
                isFastCharging = isFast,
                chargingLabel = label,
                voltageMv = voltage,
                tempTenthsC = temp,
                expiresAtElapsedMs = SystemClock.elapsedRealtime() + 6500L
            ),
            autoHideAfterMs = if (autoHide) 6500L else 0L
        )
    }

    // --- AlertStateBus.ActionDelegate ---

    override fun onMusicPrev() {
        activeMediaController?.transportControls?.skipToPrevious()
    }

    override fun onMusicPlayPause() {
        val controller = activeMediaController ?: return
        val state = controller.playbackState?.state
        if (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING) {
            controller.transportControls.pause()
        } else {
            controller.transportControls.play()
        }
    }

    override fun onMusicNext() {
        activeMediaController?.transportControls?.skipToNext()
    }

    override fun onMusicSeekTo(positionMs: Long) {
        activeMediaController?.transportControls?.seekTo(positionMs)
    }

    override fun onCallToggleSpeaker() {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val turnOn = !isSpeakerActive()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (turnOn) {
                    val speaker = am.availableCommunicationDevices
                        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    if (speaker != null) {
                        am.setCommunicationDevice(speaker)
                    }
                } else {
                    am.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = turnOn
            }
        } catch (_: Throwable) {
        }
        val current = AlertStateBus.resolveTopAlert() as? LiveAlertPayload.CallAlert ?: return
        AlertStateBus.updateTelephonyCall(current.copy(isSpeakerOn = turnOn))
    }

    override fun onCallEnd() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ANSWER_PHONE_CALLS)
            == PackageManager.PERMISSION_GRANTED
        ) {
            val telecom = getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            try {
                @Suppress("DEPRECATION")
                telecom?.endCall()
            } catch (_: Throwable) {
            }
        } else {
            onOpenPackage(null)
        }
    }

    override fun onNavigationStop(key: String) {
        LiveAlertsNotificationListener.dismissTrackedNotification(key)
    }

    override fun onTimerStop(key: String) {
        LiveAlertsNotificationListener.dismissTrackedNotification(key)
    }

    override fun onOpenPackage(packageName: String?) {
        if (packageName.isNullOrBlank()) return
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(launchIntent)
        } catch (_: Throwable) {
        }
    }

    private fun isSpeakerActive(): Boolean {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.communicationDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        } else {
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn
        }
    }
}
