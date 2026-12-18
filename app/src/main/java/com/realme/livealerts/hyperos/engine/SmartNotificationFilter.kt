package com.realme.livealerts.hyperos.engine

import android.app.Notification
import android.service.notification.StatusBarNotification
import com.realme.livealerts.hyperos.model.AlertCategory

/**
 * Strict Realme Live Alerts Smart Filter.
 *
 * Guarantees that regular chat / WhatsApp / SMS / email / social messages NEVER
 * appear in the Dynamic Bar. Allows ONLY:
 *  - Active / Incoming / Outgoing Calls (CallStyle, CATEGORY_CALL, Dialer/InCallUI)
 *  - Live Navigation / Location / Ride / Delivery tracking
 *  - Active Timers / Stopwatches
 *  - Ongoing Personal Hotspot / Tethering status
 */
object SmartNotificationFilter {

    data class MatchResult(
        val category: AlertCategory,
        val title: String,
        val subtitle: String,
        val statusChip: String,
        val isCountdown: Boolean = false,
        val baseChronometerMs: Long = 0L
    )

    private val BLOCKED_CHAT_PACKAGES = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.instagram.android",
        "com.facebook.orca",
        "com.facebook.katana",
        "com.snapchat.android",
        "com.discord",
        "com.Slack",
        "com.google.android.gm",
        "com.microsoft.teams",
        "com.xiaomi.mms"
    )

    private val DIALER_CALL_PACKAGES = setOf(
        "com.google.android.dialer",
        "com.android.incallui",
        "com.android.dialer",
        "com.xiaomi.incallui",
        "com.android.server.telecom"
    )

    private val NAVIGATION_TRACKING_PACKAGES = setOf(
        "com.google.android.apps.maps",
        "com.waze",
        "com.ubercab",
        "com.olacabs.customer",
        "com.rapido.passenger",
        "in.swiggy.android",
        "com.application.zomato",
        "com.grofers.customerapp",
        "com.zepto.android",
        "com.mapmyindia.myindia"
    )

    private val TIMER_PACKAGES = setOf(
        "com.android.deskclock",
        "com.google.android.deskclock",
        "com.sec.android.app.clockpackage",
        "com.xiaomi.deskclock",
        "com.oneplus.deskclock"
    )

    private val HOTSPOT_PACKAGES = setOf(
        "android",
        "com.android.settings",
        "com.xiaomi.tethering",
        "com.miui.securitycenter",
        "com.android.networkstack.tethering",
        "com.google.android.networkstack.tethering"
    )

    private val NAVIGATION_KEYWORDS = listOf(
        "min away", "mins away", "arriving", "eta", "on the way", "heading to",
        "turn left", "turn right", "keep left", "keep right", "continue on",
        "live location", "sharing location", "driver is", "ride", "pickup",
        "delivery", "out for delivery", "km away", "meters", "navigating"
    )

    private val TIMER_KEYWORDS = listOf(
        "timer", "stopwatch", "countdown", "remaining"
    )

    fun evaluateNotification(sbn: StatusBarNotification): MatchResult? {
        val notification = sbn.notification ?: return null
        val extras = notification.extras ?: return null
        val pkg = sbn.packageName.orEmpty()
        val category = notification.category.orEmpty()
        val template = extras.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0

        // 1. Reject group summary shells
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) {
            return null
        }

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()

        // 2. Active / Incoming / Outgoing Phone & VoIP Calls
        if (isActiveCallNotification(pkg, category, template, isOngoing, title, text)) {
            val caller = title.ifBlank { "Active Call" }
            val status = text.ifBlank { "Ongoing call" }
            return MatchResult(
                category = AlertCategory.CALL,
                title = caller,
                subtitle = status,
                statusChip = "Call"
            )
        }

        // 3. Strictly block all non-call messages/social/email notifications
        if (isBlockedMessageNotification(pkg, category, notification)) {
            return null
        }

        // 4. Ongoing Personal Hotspot / Tethering notifications
        if (isHotspotNotification(pkg, isOngoing, title, text, subText)) {
            return MatchResult(
                category = AlertCategory.HOTSPOT,
                title = title.ifBlank { "Hotspot ON" },
                subtitle = text.ifBlank { subText.ifBlank { "Personal Hotspot is active" } },
                statusChip = "Hotspot ON"
            )
        }

        // 5. Live Navigation / Location / Tracking
        if (isNavigationOrTracking(pkg, category, isOngoing, title, text, subText)) {
            val displayTitle = title.ifBlank { "Live Navigation" }
            val displaySub = text.ifBlank { subText.ifBlank { "Live tracking active" } }
            val chip = extractCompactNavChip(displayTitle, displaySub)
            return MatchResult(
                category = AlertCategory.NAVIGATION,
                title = displayTitle,
                subtitle = displaySub,
                statusChip = chip
            )
        }

        // 6. Active Timers / Stopwatches
        if (isActiveTimer(pkg, category, isOngoing, extras, title, text)) {
            val showChronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false)
            val isCountDown = extras.getBoolean("android.chronometerCountDown", false)
            val whenTime = notification.`when`
            val baseElapsed = if (showChronometer && whenTime > 0L) {
                val delta = whenTime - System.currentTimeMillis()
                android.os.SystemClock.elapsedRealtime() + delta
            } else {
                android.os.SystemClock.elapsedRealtime()
            }
            val displayLabel = title.ifBlank { "Timer" }
            return MatchResult(
                category = AlertCategory.TIMER,
                title = displayLabel,
                subtitle = text.ifBlank { "Active timer" },
                statusChip = "Timer",
                isCountdown = isCountDown,
                baseChronometerMs = baseElapsed
            )
        }

        return null
    }

    internal fun isActiveCallNotification(
        packageName: String,
        category: String,
        template: String,
        isOngoing: Boolean,
        title: String,
        text: String
    ): Boolean {
        val combined = "$title $text".lowercase()
        if (category == Notification.CATEGORY_MISSED_CALL ||
            combined.contains("missed call") ||
            combined.contains("voicemail")
        ) {
            return false
        }
        if (category == Notification.CATEGORY_CALL) {
            return true
        }
        if (template.contains("CallStyle", ignoreCase = true)) {
            return true
        }
        if (packageName in DIALER_CALL_PACKAGES && isOngoing) {
            return true
        }
        return false
    }

    internal fun isHotspotNotification(
        packageName: String,
        isOngoing: Boolean,
        title: String,
        text: String,
        subText: String
    ): Boolean {
        if (!isOngoing) return false
        val combined = "$title $text $subText".lowercase()
        val hasHotspotKeyword = combined.contains("hotspot") || combined.contains("tethering")
        if (!hasHotspotKeyword) return false
        return packageName in HOTSPOT_PACKAGES || combined.contains("personal hotspot") ||
            combined.contains("portable hotspot") || combined.contains("connected")
    }

    internal fun isBlockedMessageNotification(
        packageName: String,
        category: String,
        notification: Notification
    ): Boolean {
        if (category == Notification.CATEGORY_MESSAGE ||
            category == Notification.CATEGORY_SOCIAL ||
            category == Notification.CATEGORY_EMAIL
        ) {
            return true
        }
        val template = notification.extras?.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        if (template.contains("MessagingStyle", ignoreCase = true)) {
            return true
        }
        val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        if (packageName in BLOCKED_CHAT_PACKAGES && !isOngoing) {
            return true
        }
        if (packageName in BLOCKED_CHAT_PACKAGES) {
            val text = notification.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.lowercase().orEmpty()
            if (!text.contains("live location")) {
                return true
            }
        }
        return false
    }

    internal fun isNavigationOrTracking(
        packageName: String,
        category: String,
        isOngoing: Boolean,
        title: String,
        text: String,
        subText: String
    ): Boolean {
        if (category == Notification.CATEGORY_NAVIGATION) {
            return true
        }
        if (!isOngoing) {
            return false
        }
        if (packageName in NAVIGATION_TRACKING_PACKAGES) {
            return true
        }
        val combined = "$title $text $subText".lowercase()
        return NAVIGATION_KEYWORDS.any { combined.contains(it) }
    }

    internal fun isActiveTimer(
        packageName: String,
        category: String,
        isOngoing: Boolean,
        extras: android.os.Bundle,
        title: String,
        text: String
    ): Boolean {
        if (!isOngoing) return false
        val hasChronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false)
        if (packageName in TIMER_PACKAGES && (hasChronometer || category == Notification.CATEGORY_ALARM)) {
            return true
        }
        val combined = "$title $text".lowercase()
        return hasChronometer && TIMER_KEYWORDS.any { combined.contains(it) }
    }

    internal fun extractCompactNavChip(title: String, subtitle: String): String {
        val combined = "$title $subtitle"
        val etaRegex = Regex("""(\d+\s*(?:min|mins|hr|hrs|m|km))""", RegexOption.IGNORE_CASE)
        val match = etaRegex.find(combined)
        if (match != null) {
            return match.value.take(10)
        }
        return title.take(10).ifBlank { "Live" }
    }
}
