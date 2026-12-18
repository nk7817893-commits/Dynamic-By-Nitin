package com.realme.livealerts.hyperos

import android.app.Notification
import com.realme.livealerts.hyperos.data.ColorPreset
import com.realme.livealerts.hyperos.engine.SmartNotificationFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartNotificationFilterTest {

    @Test
    fun dialerOngoingCall_andCallStyle_areAccepted() {
        assertTrue(
            SmartNotificationFilter.isActiveCallNotification(
                packageName = "com.google.android.dialer",
                category = "",
                template = "",
                isOngoing = true,
                title = "Mom",
                text = "Ongoing call"
            )
        )
        assertTrue(
            SmartNotificationFilter.isActiveCallNotification(
                packageName = "com.android.incallui",
                category = Notification.CATEGORY_CALL,
                template = "android.app.Notification\$CallStyle",
                isOngoing = true,
                title = "Aarav",
                text = "00:15"
            )
        )
    }

    @Test
    fun missedCallNotification_isRejected() {
        assertFalse(
            SmartNotificationFilter.isActiveCallNotification(
                packageName = "com.google.android.dialer",
                category = Notification.CATEGORY_MISSED_CALL,
                template = "",
                isOngoing = false,
                title = "Missed call",
                text = "Mom"
            )
        )
    }

    @Test
    fun systemHotspotOngoingNotification_isAccepted() {
        assertTrue(
            SmartNotificationFilter.isHotspotNotification(
                packageName = "com.android.settings",
                isOngoing = true,
                title = "Portable hotspot is active",
                text = "1 device connected",
                subText = ""
            )
        )
    }

    @Test
    fun navigationPackageOngoing_isAccepted() {
        val accepted = SmartNotificationFilter.isNavigationOrTracking(
            packageName = "com.google.android.apps.maps",
            category = Notification.CATEGORY_NAVIGATION,
            isOngoing = true,
            title = "Turn right onto MG Road",
            text = "4 min away (1.2 km)",
            subText = ""
        )
        assertTrue(accepted)
    }

    @Test
    fun genericWhatsAppChat_isRejectedFromNavigation() {
        val accepted = SmartNotificationFilter.isNavigationOrTracking(
            packageName = "com.whatsapp",
            category = Notification.CATEGORY_MESSAGE,
            isOngoing = false,
            title = "Mom",
            text = "Call me when you reach",
            subText = ""
        )
        assertFalse(accepted)
    }

    @Test
    fun deliveryTrackingOngoing_isAccepted() {
        val accepted = SmartNotificationFilter.isNavigationOrTracking(
            packageName = "com.application.zomato",
            category = "",
            isOngoing = true,
            title = "Order is on the way",
            text = "Arriving in 12 mins",
            subText = ""
        )
        assertTrue(accepted)
    }

    @Test
    fun extractCompactNavChip_extractsEta() {
        val chip = SmartNotificationFilter.extractCompactNavChip(
            title = "MG Road",
            subtitle = "Turn right • 4 min away"
        )
        assertEquals("4 min", chip)
    }

    @Test
    fun colorPresetLookup_fallsBackToPureOled() {
        assertEquals(ColorPreset.PURE_OLED_BLACK, ColorPreset.fromId("unknown_id"))
        assertEquals(ColorPreset.NEON_GREEN, ColorPreset.fromId("neon_green"))
    }
}
