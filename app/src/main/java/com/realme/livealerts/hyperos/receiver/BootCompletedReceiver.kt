package com.realme.livealerts.hyperos.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.realme.livealerts.hyperos.data.PrefsManager

/**
 * Ensures preferences are initialized upon HyperOS boot / quick-boot / app update.
 * Enabled AccessibilityService & NotificationListenerService are automatically rebound
 * by Android once Xiaomi Autostart is enabled.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == "com.htc.intent.action.QUICKBOOT_POWERON"
        ) {
            PrefsManager(context).getConfig()
        }
    }
}
