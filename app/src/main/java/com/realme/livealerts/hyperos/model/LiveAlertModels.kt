package com.realme.livealerts.hyperos.model

import android.app.PendingIntent
import android.graphics.Bitmap

enum class AlertStage {
    IDLE,
    MINI_PILL,
    COMPACT_BAR,
    EXPANDED_CARD
}

enum class AlertCategory(val priority: Int) {
    CALL(5),
    NAVIGATION(4),
    TIMER(3),
    MUSIC(2),
    CHARGING(1)
}

sealed class LiveAlertPayload(val category: AlertCategory) {

    data class MusicAlert(
        val title: String,
        val artist: String,
        val albumArt: Bitmap?,
        val isPlaying: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val positionTimestampMs: Long,
        val playbackSpeed: Float,
        val packageName: String?,
        val accentColor: Int,
        val isSimulated: Boolean = false
    ) : LiveAlertPayload(AlertCategory.MUSIC)

    data class CallAlert(
        val callerName: String,
        val statusText: String,
        val startTimeElapsedMs: Long,
        val isIncoming: Boolean,
        val isSpeakerOn: Boolean,
        val packageName: String?,
        val contentIntent: PendingIntent? = null,
        val isSimulated: Boolean = false
    ) : LiveAlertPayload(AlertCategory.CALL)

    data class NavigationAlert(
        val key: String,
        val title: String,
        val subtitle: String,
        val statusChip: String,
        val packageName: String?,
        val accentColor: Int,
        val contentIntent: PendingIntent? = null,
        val isSimulated: Boolean = false
    ) : LiveAlertPayload(AlertCategory.NAVIGATION)

    data class TimerAlert(
        val key: String,
        val label: String,
        val baseElapsedRealtimeMs: Long,
        val isCountdown: Boolean,
        val packageName: String?,
        val contentIntent: PendingIntent? = null,
        val isSimulated: Boolean = false
    ) : LiveAlertPayload(AlertCategory.TIMER)

    data class ChargingAlert(
        val batteryPct: Int,
        val isFastCharging: Boolean,
        val chargingLabel: String,
        val voltageMv: Int,
        val tempTenthsC: Int,
        val expiresAtElapsedMs: Long,
        val isSimulated: Boolean = false
    ) : LiveAlertPayload(AlertCategory.CHARGING)
}
