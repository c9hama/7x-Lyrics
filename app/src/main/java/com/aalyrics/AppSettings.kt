package com.aalyrics

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** User options set on the phone and read live by the car screen. */
object AppSettings {
    private const val PREFS = "app_settings"
    private const val KEY_KARAOKE = "karaoke_highlight"

    private val _karaoke = MutableStateFlow(false)
    /** Estimated word-by-word sweep on the current line. Off by default. */
    val karaoke: StateFlow<Boolean> = _karaoke.asStateFlow()

    private const val KEY_GLOBAL_OFFSET = "global_offset_ms"
    const val GLOBAL_OFFSET_STEP_MS = 100L
    private const val GLOBAL_OFFSET_MAX_MS = 3_000L

    private val _globalOffsetMs = MutableStateFlow(0L)
    /**
     * Timing adjustment for every song, e.g. for a car whose sound runs late: positive shows
     * lyrics earlier, negative later. Added to each song's own adjustment.
     */
    val globalOffsetMs: StateFlow<Long> = _globalOffsetMs.asStateFlow()

    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        _karaoke.value = prefs(context).getBoolean(KEY_KARAOKE, false)
        _globalOffsetMs.value = prefs(context).getLong(KEY_GLOBAL_OFFSET, 0L)
    }

    fun setKaraoke(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_KARAOKE, enabled) }
        _karaoke.value = enabled
    }

    fun setGlobalOffsetMs(context: Context, offsetMs: Long) {
        val clamped = offsetMs.coerceIn(-GLOBAL_OFFSET_MAX_MS, GLOBAL_OFFSET_MAX_MS)
        prefs(context).edit { putLong(KEY_GLOBAL_OFFSET, clamped) }
        _globalOffsetMs.value = clamped
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
