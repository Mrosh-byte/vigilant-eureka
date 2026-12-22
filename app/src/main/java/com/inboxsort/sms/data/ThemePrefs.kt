package com.inboxsort.sms.data

import android.content.Context

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
    LIQUID_GLASS("Liquid Glass")
}

enum class PalettePreset(val label: String, val accentHex: Long) {
    EMERALD("Emerald", 0xFF0F6B5E),
    OCEAN("Ocean", 0xFF1565C0),
    VIOLET("Violet", 0xFF6D4AFF),
    SUNSET("Sunset", 0xFFD84315),
    ROSE("Rose", 0xFFC2185B),
    SLATE("Slate", 0xFF455A64),
    CUSTOM("Custom", 0xFF00897B)
}

data class ThemeConfig(
    val mode: AppThemeMode = AppThemeMode.LIQUID_GLASS,
    val preset: PalettePreset = PalettePreset.EMERALD,
    val customAccentArgb: Int = 0xFF0F6B5E.toInt()
) {
    val activeAccentArgb: Int
        get() = if (preset == PalettePreset.CUSTOM) customAccentArgb else preset.accentHex.toInt()
}

class ThemePreferences(context: Context) {
    private val prefs = context.getSharedPreferences("inboxsort_theme", Context.MODE_PRIVATE)

    fun load(): ThemeConfig {
        val modeName = prefs.getString("mode", AppThemeMode.LIQUID_GLASS.name)
        val presetName = prefs.getString("preset", PalettePreset.EMERALD.name)
        val customArgb = prefs.getInt("custom_accent", 0xFF0F6B5E.toInt())

        val mode = runCatching { AppThemeMode.valueOf(modeName ?: "") }.getOrDefault(AppThemeMode.LIQUID_GLASS)
        val preset = runCatching { PalettePreset.valueOf(presetName ?: "") }.getOrDefault(PalettePreset.EMERALD)
        return ThemeConfig(mode = mode, preset = preset, customAccentArgb = customArgb)
    }

    fun save(config: ThemeConfig) {
        prefs.edit()
            .putString("mode", config.mode.name)
            .putString("preset", config.preset.name)
            .putInt("custom_accent", config.customAccentArgb)
            .apply()
    }
}
