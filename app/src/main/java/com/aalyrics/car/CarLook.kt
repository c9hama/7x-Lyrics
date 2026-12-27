package com.aalyrics.car

import android.content.Context
import android.content.res.Configuration

/**
 * Day or night for the car screens (lyrics, video bar, 7x Browser): the driver's choice in the
 * app, or under "auto" the car's own state. That state is Android Auto's, the one maps follow:
 * by default the car's light sensor or headlights, unless fixed in Android Auto's settings.
 */
object CarLook {
    /** Shared with the phone app's chooser and the lyrics screen's Look button. */
    const val PREFS = "lyrics_view"
    const val KEY_THEME = "theme"
    const val AUTO = "auto"
    const val LIGHT = "light"
    const val DARK = "dark"

    fun isNight(config: Configuration) =
        config.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_NO

    fun setting(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_THEME, AUTO) ?: AUTO

    /** Whether a car screen with this [config] should use the light look. */
    fun isLight(context: Context, config: Configuration) = when (setting(context)) {
        LIGHT -> true
        DARK -> false
        else -> !isNight(config)
    }
}
