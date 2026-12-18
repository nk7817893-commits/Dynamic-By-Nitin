package com.realme.livealerts.hyperos.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.realme.livealerts.hyperos.model.AlertStage
import com.realme.livealerts.hyperos.model.LiveAlertPayload
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Central low-overhead state bus bridging NotificationListenerService,
 * AccessibilityService overlay engine, Telephony/Media/Torch/Hotspot observers,
 * and MainActivity test panel.
 */
object AlertStateBus {

    interface StateListener {
        fun onActiveAlertChanged(alert: LiveAlertPayload?)
        fun onServiceStatusChanged() {}
        fun onPermissionsUpdated() {}
    }

    interface ActionDelegate {
        fun onMusicPrev()
        fun onMusicPlayPause()
        fun onMusicNext()
        fun onMusicSeekTo(positionMs: Long)
        fun onCallToggleSpeaker()
        fun onCallEnd()
        fun onTorchTurnOff(cameraId: String)
        fun onOpenHotspotSettings()
        fun onNavigationStop(key: String)
        fun onTimerStop(key: String)
        fun onOpenPackage(packageName: String?)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<StateListener>()

    private val DIALER_PACKAGES = setOf(
        "com.google.android.dialer",
        "com.android.incallui",
        "com.android.dialer",
        "com.xiaomi.incallui",
        "com.android.server.telecom"
    )

    @Volatile
    var isAccessibilityRunning: Boolean = false
        private set

    @Volatile
    var isNotificationListenerRunning: Boolean = false
        private set

    @Volatile
    var currentStage: AlertStage = AlertStage.IDLE

    var actionDelegate: ActionDelegate? = null

    private var realCall: LiveAlertPayload.CallAlert? = null
    private var realTelephonyCall: LiveAlertPayload.CallAlert? = null
    private var realNavigation: LiveAlertPayload.NavigationAlert? = null
    private var realTimer: LiveAlertPayload.TimerAlert? = null
    private var realTorch: LiveAlertPayload.TorchAlert? = null
    private var realMusic: LiveAlertPayload.MusicAlert? = null
    private var realHotspotBroadcast: LiveAlertPayload.HotspotAlert? = null
    private var realHotspotNotification: LiveAlertPayload.HotspotAlert? = null
    private var realCharging: LiveAlertPayload.ChargingAlert? = null

    private var simulatedAlert: LiveAlertPayload? = null
    private var simulatedExpiresAtMs: Long = 0L

    private val expireSimulatedRunnable = Runnable {
        simulatedAlert = null
        simulatedExpiresAtMs = 0L
        notifyAlertChanged()
    }

    private val expireChargingRunnable = Runnable {
        realCharging = null
        notifyAlertChanged()
    }

    fun registerListener(listener: StateListener) {
        listeners.add(listener)
        listener.onActiveAlertChanged(resolveTopAlert())
    }

    fun unregisterListener(listener: StateListener) {
        listeners.remove(listener)
    }

    fun setAccessibilityRunning(running: Boolean) {
        isAccessibilityRunning = running
        mainHandler.post { listeners.forEach { it.onServiceStatusChanged() } }
    }

    fun setNotificationListenerRunning(running: Boolean) {
        isNotificationListenerRunning = running
        mainHandler.post { listeners.forEach { it.onServiceStatusChanged() } }
    }

    fun notifyPermissionsUpdated() {
        mainHandler.post { listeners.forEach { it.onPermissionsUpdated() } }
    }

    fun updateTelephonyCall(call: LiveAlertPayload.CallAlert?) {
        realTelephonyCall = call
        notifyAlertChanged()
    }

    fun onTelephonyCallEnded() {
        realTelephonyCall = null
        if (realCall?.packageName in DIALER_PACKAGES) {
            realCall = null
        }
        notifyAlertChanged()
    }

    fun updateNotificationCall(call: LiveAlertPayload.CallAlert?) {
        realCall = call
        notifyAlertChanged()
    }

    fun updateNavigation(nav: LiveAlertPayload.NavigationAlert?) {
        realNavigation = nav
        notifyAlertChanged()
    }

    fun updateTimer(timer: LiveAlertPayload.TimerAlert?) {
        realTimer = timer
        notifyAlertChanged()
    }

    fun updateTorch(torch: LiveAlertPayload.TorchAlert?) {
        realTorch = torch
        notifyAlertChanged()
    }

    fun updateMusic(music: LiveAlertPayload.MusicAlert?) {
        realMusic = music
        notifyAlertChanged()
    }

    fun updateHotspotBroadcast(hotspot: LiveAlertPayload.HotspotAlert?) {
        realHotspotBroadcast = hotspot
        notifyAlertChanged()
    }

    fun updateNotificationHotspot(hotspot: LiveAlertPayload.HotspotAlert?) {
        realHotspotNotification = hotspot
        notifyAlertChanged()
    }

    fun updateCharging(charging: LiveAlertPayload.ChargingAlert?, autoHideAfterMs: Long = 6500L) {
        mainHandler.removeCallbacks(expireChargingRunnable)
        realCharging = charging
        if (charging != null && autoHideAfterMs > 0L) {
            mainHandler.postDelayed(expireChargingRunnable, autoHideAfterMs)
        }
        notifyAlertChanged()
    }

    fun triggerSimulatedMusic(durationMs: Long = 10_000L) {
        val art = createDemoAlbumArt()
        val now = SystemClock.elapsedRealtime()
        val alert = LiveAlertPayload.MusicAlert(
            title = "Midnight City (90Hz Live Mix)",
            artist = "Realme Sound Studio • POCO M4 5G",
            albumArt = art,
            isPlaying = true,
            positionMs = 42_000L,
            durationMs = 215_000L,
            positionTimestampMs = now,
            playbackSpeed = 1.0f,
            packageName = null,
            accentColor = Color.parseColor("#38BDF8"),
            isSimulated = true
        )
        setSimulatedAlert(alert, durationMs)
    }

    fun triggerSimulatedCall(durationMs: Long = 10_000L) {
        val alert = LiveAlertPayload.CallAlert(
            callerName = "Aarav Sharma",
            statusText = "HD Voice • 5G",
            startTimeElapsedMs = SystemClock.elapsedRealtime(),
            isIncoming = false,
            isSpeakerOn = false,
            packageName = null,
            isSimulated = true
        )
        setSimulatedAlert(alert, durationMs)
    }

    fun triggerSimulatedLocation(durationMs: Long = 10_000L) {
        val alert = LiveAlertPayload.NavigationAlert(
            key = "sim_nav",
            title = "MG Road • 4 min away",
            subtitle = "Turn right in 250 m onto Outer Ring Rd",
            statusChip = "4 min",
            packageName = null,
            accentColor = Color.parseColor("#38BDF8"),
            isSimulated = true
        )
        setSimulatedAlert(alert, durationMs)
    }

    fun clearSimulatedAlert() {
        mainHandler.removeCallbacks(expireSimulatedRunnable)
        simulatedAlert = null
        simulatedExpiresAtMs = 0L
        notifyAlertChanged()
    }

    fun getSimulatedRemainingSec(): Int {
        if (simulatedAlert == null) return 0
        val rem = simulatedExpiresAtMs - SystemClock.elapsedRealtime()
        return ((rem + 999L) / 1000L).toInt().coerceAtLeast(0)
    }

    private fun setSimulatedAlert(alert: LiveAlertPayload, durationMs: Long) {
        mainHandler.removeCallbacks(expireSimulatedRunnable)
        simulatedAlert = alert
        simulatedExpiresAtMs = SystemClock.elapsedRealtime() + durationMs
        mainHandler.postDelayed(expireSimulatedRunnable, durationMs)
        notifyAlertChanged()
    }

    fun handlePrev() {
        val sim = simulatedAlert
        if (sim is LiveAlertPayload.MusicAlert && sim.isSimulated) {
            setSimulatedAlert(
                sim.copy(
                    title = "Starlight Drive (Prev Track)",
                    positionMs = 0L,
                    positionTimestampMs = SystemClock.elapsedRealtime()
                ),
                10_000L
            )
        } else {
            actionDelegate?.onMusicPrev()
        }
    }

    fun handlePlayPause() {
        val sim = simulatedAlert
        if (sim is LiveAlertPayload.MusicAlert && sim.isSimulated) {
            val now = SystemClock.elapsedRealtime()
            val elapsed = if (sim.isPlaying) (now - sim.positionTimestampMs) else 0L
            setSimulatedAlert(
                sim.copy(
                    isPlaying = !sim.isPlaying,
                    positionMs = (sim.positionMs + elapsed).coerceAtMost(sim.durationMs),
                    positionTimestampMs = now
                ),
                10_000L
            )
        } else {
            actionDelegate?.onMusicPlayPause()
        }
    }

    fun handleNext() {
        val sim = simulatedAlert
        if (sim is LiveAlertPayload.MusicAlert && sim.isSimulated) {
            setSimulatedAlert(
                sim.copy(
                    title = "HyperOS Pulse (Next Track)",
                    positionMs = 0L,
                    positionTimestampMs = SystemClock.elapsedRealtime()
                ),
                10_000L
            )
        } else {
            actionDelegate?.onMusicNext()
        }
    }

    fun handleSeekTo(positionMs: Long) {
        val sim = simulatedAlert
        if (sim is LiveAlertPayload.MusicAlert && sim.isSimulated) {
            setSimulatedAlert(
                sim.copy(
                    positionMs = positionMs.coerceIn(0L, sim.durationMs),
                    positionTimestampMs = SystemClock.elapsedRealtime()
                ),
                10_000L
            )
        } else {
            actionDelegate?.onMusicSeekTo(positionMs)
        }
    }

    fun handleToggleSpeaker() {
        val sim = simulatedAlert
        if (sim is LiveAlertPayload.CallAlert && sim.isSimulated) {
            setSimulatedAlert(sim.copy(isSpeakerOn = !sim.isSpeakerOn), 10_000L)
        } else {
            actionDelegate?.onCallToggleSpeaker()
        }
    }

    fun handleEndCall() {
        val sim = simulatedAlert
        if (sim is LiveAlertPayload.CallAlert && sim.isSimulated) {
            clearSimulatedAlert()
        } else {
            actionDelegate?.onCallEnd()
        }
    }

    fun handleTurnOffTorch(cameraId: String) {
        actionDelegate?.onTorchTurnOff(cameraId)
    }

    fun handleOpenHotspotSettings() {
        actionDelegate?.onOpenHotspotSettings()
    }

    fun dismissCurrentBySwipe(alert: LiveAlertPayload) {
        when (alert) {
            is LiveAlertPayload.MusicAlert -> {
                if (alert.isSimulated) {
                    clearSimulatedAlert()
                } else {
                    realMusic = null
                    notifyAlertChanged()
                }
            }
            is LiveAlertPayload.ChargingAlert -> {
                realCharging = null
                notifyAlertChanged()
            }
            is LiveAlertPayload.NavigationAlert -> if (alert.isSimulated) clearSimulatedAlert()
            is LiveAlertPayload.CallAlert -> if (alert.isSimulated) clearSimulatedAlert()
            else -> Unit
        }
    }

    fun handleStopTrackingOrTimer(alert: LiveAlertPayload) {
        if ((alert as? LiveAlertPayload.NavigationAlert)?.isSimulated == true) {
            clearSimulatedAlert()
            return
        }
        when (alert) {
            is LiveAlertPayload.NavigationAlert -> {
                realNavigation = null
                actionDelegate?.onNavigationStop(alert.key)
                notifyAlertChanged()
            }
            is LiveAlertPayload.TimerAlert -> {
                realTimer = null
                actionDelegate?.onTimerStop(alert.key)
                notifyAlertChanged()
            }
            is LiveAlertPayload.TorchAlert -> {
                actionDelegate?.onTorchTurnOff(alert.cameraId)
            }
            is LiveAlertPayload.HotspotAlert -> {
                realHotspotBroadcast = null
                realHotspotNotification = null
                notifyAlertChanged()
            }
            is LiveAlertPayload.ChargingAlert -> {
                realCharging = null
                notifyAlertChanged()
            }
            else -> Unit
        }
    }

    fun resolveTopAlert(): LiveAlertPayload? {
        simulatedAlert?.let { return it }

        val mergedCall = mergeCallSources()
        val mergedHotspot = mergeHotspotSources()
        val candidates = listOfNotNull(
            mergedCall,
            realNavigation,
            realTimer,
            realTorch,
            realMusic,
            mergedHotspot,
            realCharging
        )
        return candidates.maxByOrNull { it.category.priority }
    }

    private fun mergeCallSources(): LiveAlertPayload.CallAlert? {
        val notifCall = realCall
        val telCall = realTelephonyCall
        return when {
            telCall != null && notifCall != null -> notifCall.copy(
                isSpeakerOn = telCall.isSpeakerOn,
                isIncoming = telCall.isIncoming,
                startTimeElapsedMs = if (telCall.isIncoming) {
                    telCall.startTimeElapsedMs
                } else {
                    minOf(telCall.startTimeElapsedMs, notifCall.startTimeElapsedMs)
                }
            )
            telCall != null -> telCall
            else -> notifCall
        }
    }

    private fun mergeHotspotSources(): LiveAlertPayload.HotspotAlert? {
        return realHotspotNotification ?: realHotspotBroadcast
    }

    private fun notifyAlertChanged() {
        val top = resolveTopAlert()
        mainHandler.post {
            listeners.forEach { it.onActiveAlertChanged(top) }
        }
    }

    private fun createDemoAlbumArt(): Bitmap {
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, size.toFloat(), size.toFloat(),
            intArrayOf(
                Color.parseColor("#0EA5E9"),
                Color.parseColor("#6366F1"),
                Color.parseColor("#EC4899")
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        paint.shader = null
        paint.color = Color.argb(95, 255, 255, 255)
        canvas.drawCircle(size * 0.5f, size * 0.5f, size * 0.24f, paint)
        paint.color = Color.parseColor("#0B0D12")
        canvas.drawCircle(size * 0.5f, size * 0.5f, size * 0.08f, paint)
        return bmp
    }
}
