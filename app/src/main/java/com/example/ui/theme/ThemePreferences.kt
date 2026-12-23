package com.example.ui.theme

import android.content.Context
import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

data class ThemePreset(
    val name: String,
    val hue: Float,
    val saturation: Float,
    val value: Float
)

data class ThemeConfig(
    val hue: Float = DEFAULT_HUE,
    val saturation: Float = DEFAULT_SATURATION,
    val value: Float = DEFAULT_VALUE,
    val mode: ThemeMode = ThemeMode.SYSTEM
) {
    val accentColor: Color
        get() = hsvToColor(hue, saturation, value)

    val hexCode: String
        get() = colorToHex(accentColor)

    companion object {
        const val DEFAULT_HUE = 204f
        const val DEFAULT_SATURATION = 0.86f
        const val DEFAULT_VALUE = 0.96f

        val PRESETS = listOf(
            ThemePreset("Cyan Blue", 204f, 0.86f, 0.96f),
            ThemePreset("iOS Blue", 214f, 0.92f, 0.98f),
            ThemePreset("Indigo", 238f, 0.72f, 0.95f),
            ThemePreset("Emerald", 156f, 0.78f, 0.82f),
            ThemePreset("Sunset", 22f, 0.92f, 0.94f),
            ThemePreset("Rose", 342f, 0.82f, 0.95f),
            ThemePreset("Violet", 272f, 0.72f, 0.94f),
            ThemePreset("Amber", 40f, 0.90f, 0.96f)
        )
    }
}

fun hsvToColor(hue: Float, saturation: Float, value: Float): Color {
    val h = ((hue % 360f) + 360f) % 360f
    val s = saturation.coerceIn(0f, 1f)
    val v = value.coerceIn(0.2f, 1f)
    return Color(AndroidColor.HSVToColor(floatArrayOf(h, s, v)))
}

fun colorToHex(color: Color): String {
    val argb = color.toArgb() and 0xFFFFFF
    return "#%06X".format(argb)
}

class ThemePreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<ThemeConfig> = _config.asStateFlow()

    private fun loadConfig(): ThemeConfig {
        val hue = prefs.getFloat(KEY_HUE, ThemeConfig.DEFAULT_HUE).coerceIn(0f, 360f)
        val sat = prefs.getFloat(KEY_SAT, ThemeConfig.DEFAULT_SATURATION).coerceIn(0f, 1f)
        val value = prefs.getFloat(KEY_VAL, ThemeConfig.DEFAULT_VALUE).coerceIn(0.25f, 1f)
        val modeName = prefs.getString(KEY_MODE, ThemeMode.SYSTEM.name).orEmpty()
        val mode = runCatching { ThemeMode.valueOf(modeName) }.getOrDefault(ThemeMode.SYSTEM)
        return ThemeConfig(hue = hue, saturation = sat, value = value, mode = mode)
    }

    fun updateAccent(hue: Float, saturation: Float, value: Float) {
        val updated = _config.value.copy(
            hue = hue.coerceIn(0f, 360f),
            saturation = saturation.coerceIn(0f, 1f),
            value = value.coerceIn(0.25f, 1f)
        )
        _config.value = updated
        prefs.edit {
            putFloat(KEY_HUE, updated.hue)
            putFloat(KEY_SAT, updated.saturation)
            putFloat(KEY_VAL, updated.value)
        }
    }

    fun updateMode(mode: ThemeMode) {
        val updated = _config.value.copy(mode = mode)
        _config.value = updated
        prefs.edit { putString(KEY_MODE, mode.name) }
    }

    fun applyPreset(preset: ThemePreset) {
        updateAccent(preset.hue, preset.saturation, preset.value)
    }

    fun reset() {
        val default = ThemeConfig()
        _config.value = default
        prefs.edit {
            putFloat(KEY_HUE, default.hue)
            putFloat(KEY_SAT, default.saturation)
            putFloat(KEY_VAL, default.value)
            putString(KEY_MODE, default.mode.name)
        }
    }

    companion object {
        private const val PREFS_NAME = "mohasin_theme_prefs"
        private const val KEY_HUE = "accent_hue"
        private const val KEY_SAT = "accent_sat"
        private const val KEY_VAL = "accent_val"
        private const val KEY_MODE = "theme_mode"
    }
}
