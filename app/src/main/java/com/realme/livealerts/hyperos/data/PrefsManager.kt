package com.realme.livealerts.hyperos.data

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color

enum class ColorPreset(
    val id: String,
    val label: String,
    val bgColor: Int,
    val borderColor: Int,
    val accentColor: Int,
    val borderWidthDp: Float
) {
    PURE_OLED_BLACK(
        id = "pure_oled_black",
        label = "Pure OLED Black",
        bgColor = Color.parseColor("#000000"),
        borderColor = Color.parseColor("#1E222A"),
        accentColor = Color.parseColor("#FFFFFF"),
        borderWidthDp = 1.0f
    ),
    CHARCOAL(
        id = "charcoal",
        label = "Charcoal",
        bgColor = Color.parseColor("#1A1C22"),
        borderColor = Color.parseColor("#323741"),
        accentColor = Color.parseColor("#E2E8F0"),
        borderWidthDp = 1.2f
    ),
    NEON_GREEN(
        id = "neon_green",
        label = "Neon Green",
        bgColor = Color.parseColor("#04120A"),
        borderColor = Color.parseColor("#00E676"),
        accentColor = Color.parseColor("#00E676"),
        borderWidthDp = 1.4f
    ),
    CYBER_BLUE(
        id = "cyber_blue",
        label = "Cyber Blue",
        bgColor = Color.parseColor("#040E1A"),
        borderColor = Color.parseColor("#00B0FF"),
        accentColor = Color.parseColor("#00B0FF"),
        borderWidthDp = 1.4f
    ),
    WHITE_BORDER(
        id = "white_border",
        label = "White Border",
        bgColor = Color.parseColor("#000000"),
        borderColor = Color.parseColor("#FFFFFF"),
        accentColor = Color.parseColor("#FFFFFF"),
        borderWidthDp = 1.5f
    );

    companion object {
        fun fromId(id: String?): ColorPreset =
            entries.firstOrNull { it.id == id } ?: PURE_OLED_BLACK
    }
}

data class OverlayConfig(
    val pillWidthDp: Int,
    val pillHeightDp: Int,
    val offsetXDp: Int,
    val offsetYDp: Int,
    val cornerRadiusDp: Int,
    val colorPreset: ColorPreset,
    val adaptivePalette: Boolean,
    val showCharging: Boolean
)

/**
 * Lightweight SharedPreferences wrapper calibrated for POCO M4 5G
 * (1080x2408 90Hz Waterdrop notch display on Xiaomi HyperOS 1.0).
 */
class PrefsManager(context: Context) {

    val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getConfig(): OverlayConfig = OverlayConfig(
        pillWidthDp = prefs.getInt(KEY_PILL_WIDTH_DP, DEFAULT_PILL_WIDTH_DP),
        pillHeightDp = prefs.getInt(KEY_PILL_HEIGHT_DP, DEFAULT_PILL_HEIGHT_DP),
        offsetXDp = prefs.getInt(KEY_OFFSET_X_DP, DEFAULT_OFFSET_X_DP),
        offsetYDp = prefs.getInt(KEY_OFFSET_Y_DP, DEFAULT_OFFSET_Y_DP),
        cornerRadiusDp = prefs.getInt(KEY_CORNER_RADIUS_DP, DEFAULT_CORNER_RADIUS_DP),
        colorPreset = ColorPreset.fromId(prefs.getString(KEY_COLOR_PRESET, ColorPreset.PURE_OLED_BLACK.id)),
        adaptivePalette = prefs.getBoolean(KEY_ADAPTIVE_PALETTE, true),
        showCharging = prefs.getBoolean(KEY_SHOW_CHARGING, true)
    )

    fun setPillWidthDp(value: Int) = prefs.edit().putInt(KEY_PILL_WIDTH_DP, value.coerceIn(120, 260)).apply()
    fun setPillHeightDp(value: Int) = prefs.edit().putInt(KEY_PILL_HEIGHT_DP, value.coerceIn(26, 48)).apply()
    fun setOffsetXDp(value: Int) = prefs.edit().putInt(KEY_OFFSET_X_DP, value.coerceIn(-40, 40)).apply()
    fun setOffsetYDp(value: Int) = prefs.edit().putInt(KEY_OFFSET_Y_DP, value.coerceIn(-10, 40)).apply()
    fun setCornerRadiusDp(value: Int) = prefs.edit().putInt(KEY_CORNER_RADIUS_DP, value.coerceIn(8, 30)).apply()
    fun setColorPreset(preset: ColorPreset) = prefs.edit().putString(KEY_COLOR_PRESET, preset.id).apply()
    fun setAdaptivePalette(enabled: Boolean) = prefs.edit().putBoolean(KEY_ADAPTIVE_PALETTE, enabled).apply()
    fun setShowCharging(enabled: Boolean) = prefs.edit().putBoolean(KEY_SHOW_CHARGING, enabled).apply()

    fun resetPocoM4Defaults() {
        prefs.edit()
            .putInt(KEY_PILL_WIDTH_DP, DEFAULT_PILL_WIDTH_DP)
            .putInt(KEY_PILL_HEIGHT_DP, DEFAULT_PILL_HEIGHT_DP)
            .putInt(KEY_OFFSET_X_DP, DEFAULT_OFFSET_X_DP)
            .putInt(KEY_OFFSET_Y_DP, DEFAULT_OFFSET_Y_DP)
            .putInt(KEY_CORNER_RADIUS_DP, DEFAULT_CORNER_RADIUS_DP)
            .putString(KEY_COLOR_PRESET, ColorPreset.PURE_OLED_BLACK.id)
            .putBoolean(KEY_ADAPTIVE_PALETTE, true)
            .putBoolean(KEY_SHOW_CHARGING, true)
            .apply()
    }

    companion object {
        const val PREFS_NAME = "realme_live_alerts_prefs"

        const val KEY_PILL_WIDTH_DP = "pill_width_dp"
        const val KEY_PILL_HEIGHT_DP = "pill_height_dp"
        const val KEY_OFFSET_X_DP = "offset_x_dp"
        const val KEY_OFFSET_Y_DP = "offset_y_dp"
        const val KEY_CORNER_RADIUS_DP = "corner_radius_dp"
        const val KEY_COLOR_PRESET = "color_preset"
        const val KEY_ADAPTIVE_PALETTE = "adaptive_palette"
        const val KEY_SHOW_CHARGING = "show_charging"

        // POCO M4 5G Waterdrop Notch Default Calibration (~34dp status bar, centered teardrop notch)
        const val DEFAULT_PILL_WIDTH_DP = 172
        const val DEFAULT_PILL_HEIGHT_DP = 34
        const val DEFAULT_OFFSET_X_DP = 0
        const val DEFAULT_OFFSET_Y_DP = 5
        const val DEFAULT_CORNER_RADIUS_DP = 18
    }
}
