package com.realme.livealerts.hyperos.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.snackbar.Snackbar
import com.realme.livealerts.hyperos.R
import com.realme.livealerts.hyperos.data.ColorPreset
import com.realme.livealerts.hyperos.data.PrefsManager
import com.realme.livealerts.hyperos.databinding.ActivityMainBinding
import com.realme.livealerts.hyperos.engine.AlertStateBus
import com.realme.livealerts.hyperos.util.HyperOsHelper

/**
 * Setup, Live Test Panel, and Real-Time Calibration UI.
 * Marked android:excludeFromRecents="true" so clearing Recent Apps never stops the background engine.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefsManager: PrefsManager
    private val uiHandler = Handler(Looper.getMainLooper())
    private var suppressSliderCallbacks = false

    private val phonePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        AlertStateBus.notifyPermissionsUpdated()
        refreshDashboardStatus()
    }

    private val statusRefreshRunnable = object : Runnable {
        override fun run() {
            refreshTestCountdownAndRam()
            uiHandler.postDelayed(this, 500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefsManager = PrefsManager(this)
        bindSetupDashboardButtons()
        bindLiveTestButtons()
        bindSliders()
        bindColorControls()
        syncUiFromPrefs()
    }

    override fun onResume() {
        super.onResume()
        refreshDashboardStatus()
        uiHandler.post(statusRefreshRunnable)
    }

    override fun onPause() {
        uiHandler.removeCallbacks(statusRefreshRunnable)
        super.onPause()
    }

    private fun bindSetupDashboardButtons() {
        binding.btnSetupAccessibility.setOnClickListener {
            HyperOsHelper.openAccessibilitySettings(this)
        }
        binding.btnSetupNotification.setOnClickListener {
            HyperOsHelper.openNotificationListenerSettings(this)
        }
        binding.btnSetupAutostart.setOnClickListener {
            HyperOsHelper.openXiaomiAutostart(this)
        }
        binding.btnSetupBattery.setOnClickListener {
            HyperOsHelper.openBatteryUnrestricted(this)
        }
        binding.btnSetupPhone.setOnClickListener {
            phonePermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_PHONE_STATE,
                    Manifest.permission.ANSWER_PHONE_CALLS,
                    Manifest.permission.READ_CALL_LOG
                )
            )
        }
    }

    private fun bindLiveTestButtons() {
        binding.btnTestMusic.setOnClickListener {
            if (ensureAccessibilityReady()) {
                AlertStateBus.triggerSimulatedMusic(10_000L)
                refreshTestCountdownAndRam()
            }
        }
        binding.btnTestCall.setOnClickListener {
            if (ensureAccessibilityReady()) {
                AlertStateBus.triggerSimulatedCall(10_000L)
                refreshTestCountdownAndRam()
            }
        }
        binding.btnTestLocation.setOnClickListener {
            if (ensureAccessibilityReady()) {
                AlertStateBus.triggerSimulatedLocation(10_000L)
                refreshTestCountdownAndRam()
            }
        }
    }

    private fun ensureAccessibilityReady(): Boolean {
        if (HyperOsHelper.isAccessibilityServiceEnabled(this)) return true
        Snackbar.make(
            binding.root,
            "Enable Accessibility Service first so the overlay can render over the notch.",
            Snackbar.LENGTH_LONG
        ).setAction("Enable") {
            HyperOsHelper.openAccessibilitySettings(this)
        }.show()
        return false
    }

    private fun bindSliders() {
        binding.sliderWidth.addOnChangeListener { _, value, fromUser ->
            val v = value.toInt()
            binding.tvWidthLabel.text = "Width: $v dp"
            if (fromUser && !suppressSliderCallbacks) prefsManager.setPillWidthDp(v)
        }
        binding.sliderHeight.addOnChangeListener { _, value, fromUser ->
            val v = value.toInt()
            binding.tvHeightLabel.text = "Height: $v dp"
            if (fromUser && !suppressSliderCallbacks) prefsManager.setPillHeightDp(v)
        }
        binding.sliderOffsetX.addOnChangeListener { _, value, fromUser ->
            val v = value.toInt()
            binding.tvOffsetXLabel.text = "X Offset: $v dp"
            if (fromUser && !suppressSliderCallbacks) prefsManager.setOffsetXDp(v)
        }
        binding.sliderOffsetY.addOnChangeListener { _, value, fromUser ->
            val v = value.toInt()
            binding.tvOffsetYLabel.text = "Y Offset: $v dp"
            if (fromUser && !suppressSliderCallbacks) prefsManager.setOffsetYDp(v)
        }
        binding.sliderRadius.addOnChangeListener { _, value, fromUser ->
            val v = value.toInt()
            binding.tvRadiusLabel.text = "Corner Radius: $v dp"
            if (fromUser && !suppressSliderCallbacks) prefsManager.setCornerRadiusDp(v)
        }
        binding.btnResetDefaults.setOnClickListener {
            prefsManager.resetPocoM4Defaults()
            syncUiFromPrefs()
            Snackbar.make(binding.root, "Restored POCO M4 5G notch defaults", Snackbar.LENGTH_SHORT).show()
        }
    }

    private fun bindColorControls() {
        binding.switchAdaptivePalette.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressSliderCallbacks) prefsManager.setAdaptivePalette(isChecked)
        }
        binding.switchChargingAlert.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressSliderCallbacks) prefsManager.setShowCharging(isChecked)
        }

        binding.chipGroupPresets.setOnCheckedStateChangeListener { _, checkedIds ->
            if (suppressSliderCallbacks) return@setOnCheckedStateChangeListener
            val preset = when (checkedIds.firstOrNull()) {
                R.id.chipOled -> ColorPreset.PURE_OLED_BLACK
                R.id.chipCharcoal -> ColorPreset.CHARCOAL
                R.id.chipNeonGreen -> ColorPreset.NEON_GREEN
                R.id.chipCyberBlue -> ColorPreset.CYBER_BLUE
                R.id.chipWhiteBorder -> ColorPreset.WHITE_BORDER
                else -> ColorPreset.PURE_OLED_BLACK
            }
            prefsManager.setColorPreset(preset)
        }
    }

    private fun syncUiFromPrefs() {
        suppressSliderCallbacks = true
        val cfg = prefsManager.getConfig()

        binding.sliderWidth.value = cfg.pillWidthDp.toFloat()
        binding.tvWidthLabel.text = "Width: ${cfg.pillWidthDp} dp"

        binding.sliderHeight.value = cfg.pillHeightDp.toFloat()
        binding.tvHeightLabel.text = "Height: ${cfg.pillHeightDp} dp"

        binding.sliderOffsetX.value = cfg.offsetXDp.toFloat()
        binding.tvOffsetXLabel.text = "X Offset: ${cfg.offsetXDp} dp"

        binding.sliderOffsetY.value = cfg.offsetYDp.toFloat()
        binding.tvOffsetYLabel.text = "Y Offset: ${cfg.offsetYDp} dp"

        binding.sliderRadius.value = cfg.cornerRadiusDp.toFloat()
        binding.tvRadiusLabel.text = "Corner Radius: ${cfg.cornerRadiusDp} dp"

        binding.switchAdaptivePalette.isChecked = cfg.adaptivePalette
        binding.switchChargingAlert.isChecked = cfg.showCharging

        val chipId = when (cfg.colorPreset) {
            ColorPreset.PURE_OLED_BLACK -> R.id.chipOled
            ColorPreset.CHARCOAL -> R.id.chipCharcoal
            ColorPreset.NEON_GREEN -> R.id.chipNeonGreen
            ColorPreset.CYBER_BLUE -> R.id.chipCyberBlue
            ColorPreset.WHITE_BORDER -> R.id.chipWhiteBorder
        }
        binding.chipGroupPresets.check(chipId)
        suppressSliderCallbacks = false
    }

    private fun refreshDashboardStatus() {
        val accEnabled = HyperOsHelper.isAccessibilityServiceEnabled(this)
        val notifEnabled = HyperOsHelper.isNotificationListenerEnabled(this)
        val batteryOk = HyperOsHelper.isIgnoringBatteryOptimizations(this)
        val phoneOk = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ANSWER_PHONE_CALLS) ==
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED

        val green = ContextCompat.getColor(this, R.color.accent_green)
        val amber = ContextCompat.getColor(this, R.color.accent_amber)

        binding.tvStatusAccessibility.text = if (accEnabled) "Active • Overlay Ready" else "Inactive • Tap Open"
        binding.tvStatusAccessibility.setTextColor(if (accEnabled) green else amber)
        binding.btnSetupAccessibility.text = if (accEnabled) "Active" else "Enable"

        binding.tvStatusNotification.text = if (notifEnabled) "Active • Smart Filter On" else "Inactive • Tap Open"
        binding.tvStatusNotification.setTextColor(if (notifEnabled) green else amber)
        binding.btnSetupNotification.text = if (notifEnabled) "Active" else "Enable"

        binding.tvStatusBattery.text = if (batteryOk) "Unrestricted • HyperOS Safe" else "Restricted • Tap Allow"
        binding.tvStatusBattery.setTextColor(if (batteryOk) green else amber)
        binding.btnSetupBattery.text = if (batteryOk) "Done" else "Allow"

        binding.tvStatusPhone.text = if (phoneOk) {
            "Granted • Real Incoming/Outgoing & End Call Active"
        } else {
            "Required for Real Call Detection & End Call"
        }
        binding.tvStatusPhone.setTextColor(if (phoneOk) green else amber)
        binding.btnSetupPhone.text = if (phoneOk) "Phone & Call Permissions Granted" else "Grant Phone & Call Permission"

        if (accEnabled && notifEnabled) {
            binding.tvEngineStatusPill.text = "Engine: Running (90Hz)"
            binding.tvEngineStatusPill.setTextColor(green)
        } else {
            binding.tvEngineStatusPill.text = "Engine: Setup Needed"
            binding.tvEngineStatusPill.setTextColor(amber)
        }

        refreshTestCountdownAndRam()
    }

    private fun refreshTestCountdownAndRam() {
        val ramMb = HyperOsHelper.getAppRamUsageMb()
        binding.tvRamUsagePill.text = "RAM: ${"%.1f".format(ramMb)} MB"

        val remSec = AlertStateBus.getSimulatedRemainingSec()
        binding.tvTestCountdown.text = if (remSec > 0) {
            "Live Test: ${remSec}s"
        } else {
            "Stage: ${AlertStateBus.currentStage.name}"
        }
    }
}
