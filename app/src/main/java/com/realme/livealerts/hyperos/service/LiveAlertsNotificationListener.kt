package com.realme.livealerts.hyperos.service

import android.app.Notification
import android.graphics.Color
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.realme.livealerts.hyperos.engine.AlertStateBus
import com.realme.livealerts.hyperos.engine.SmartNotificationFilter
import com.realme.livealerts.hyperos.model.AlertCategory
import com.realme.livealerts.hyperos.model.LiveAlertPayload
import java.lang.ref.WeakReference

/**
 * Smart Notification Filter service.
 * Strictly ignores chats/WhatsApp/SMS/social notifications and surfaces ONLY
 * active Calls (CallStyle / CATEGORY_CALL / Dialer), Live Navigation/Tracking,
 * active Timers, and ongoing Personal Hotspot status.
 * Also provides the NotificationListener ComponentName required by MediaSessionManager.
 */
class LiveAlertsNotificationListener : NotificationListenerService() {

    private var activeCallKey: String? = null
    private var activeNavKey: String? = null
    private var activeTimerKey: String? = null
    private var activeHotspotKey: String? = null
    private val suppressedKeys = HashSet<String>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        instanceRef = WeakReference(this)
        AlertStateBus.setNotificationListenerRunning(true)
        syncExistingNotifications()
    }

    override fun onListenerDisconnected() {
        AlertStateBus.setNotificationListenerRunning(false)
        AlertStateBus.updateNotificationCall(null)
        AlertStateBus.updateNavigation(null)
        AlertStateBus.updateTimer(null)
        AlertStateBus.updateNotificationHotspot(null)
        instanceRef = null
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.key in suppressedKeys) return

        val match = SmartNotificationFilter.evaluateNotification(sbn) ?: run {
            handleKeyRemoved(sbn.key)
            return
        }

        val pendingIntent = sbn.notification?.contentIntent
        when (match.category) {
            AlertCategory.CALL -> {
                activeCallKey = sbn.key
                val isIncoming = (sbn.notification.flags and Notification.FLAG_INSISTENT) != 0 ||
                    match.subtitle.contains("incoming", ignoreCase = true) ||
                    match.subtitle.contains("ringing", ignoreCase = true)
                AlertStateBus.updateNotificationCall(
                    LiveAlertPayload.CallAlert(
                        callerName = match.title,
                        statusText = match.subtitle,
                        startTimeElapsedMs = android.os.SystemClock.elapsedRealtime(),
                        isIncoming = isIncoming,
                        isSpeakerOn = false,
                        packageName = sbn.packageName,
                        contentIntent = pendingIntent
                    )
                )
            }
            AlertCategory.NAVIGATION -> {
                activeNavKey = sbn.key
                AlertStateBus.updateNavigation(
                    LiveAlertPayload.NavigationAlert(
                        key = sbn.key,
                        title = match.title,
                        subtitle = match.subtitle,
                        statusChip = match.statusChip,
                        packageName = sbn.packageName,
                        accentColor = Color.parseColor("#38BDF8"),
                        contentIntent = pendingIntent
                    )
                )
            }
            AlertCategory.TIMER -> {
                activeTimerKey = sbn.key
                AlertStateBus.updateTimer(
                    LiveAlertPayload.TimerAlert(
                        key = sbn.key,
                        label = match.title,
                        baseElapsedRealtimeMs = match.baseChronometerMs,
                        isCountdown = match.isCountdown,
                        packageName = sbn.packageName,
                        contentIntent = pendingIntent
                    )
                )
            }
            AlertCategory.HOTSPOT -> {
                activeHotspotKey = sbn.key
                AlertStateBus.updateNotificationHotspot(
                    LiveAlertPayload.HotspotAlert(
                        title = "Hotspot ON",
                        subtitle = match.subtitle,
                        key = sbn.key,
                        contentIntent = pendingIntent
                    )
                )
            }
            else -> Unit
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        suppressedKeys.remove(sbn.key)
        handleKeyRemoved(sbn.key)
    }

    private fun handleKeyRemoved(key: String) {
        if (key == activeCallKey) {
            activeCallKey = null
            AlertStateBus.updateNotificationCall(null)
        }
        if (key == activeNavKey) {
            activeNavKey = null
            AlertStateBus.updateNavigation(null)
        }
        if (key == activeTimerKey) {
            activeTimerKey = null
            AlertStateBus.updateTimer(null)
        }
        if (key == activeHotspotKey) {
            activeHotspotKey = null
            AlertStateBus.updateNotificationHotspot(null)
        }
    }

    private fun syncExistingNotifications() {
        try {
            activeNotifications?.forEach { onNotificationPosted(it) }
        } catch (_: Throwable) {
        }
    }

    fun dismissKey(key: String) {
        suppressedKeys.add(key)
        handleKeyRemoved(key)
        try {
            cancelNotification(key)
        } catch (_: Throwable) {
        }
    }

    companion object {
        @Volatile
        private var instanceRef: WeakReference<LiveAlertsNotificationListener>? = null

        fun dismissTrackedNotification(key: String) {
            instanceRef?.get()?.dismissKey(key)
        }
    }
}
