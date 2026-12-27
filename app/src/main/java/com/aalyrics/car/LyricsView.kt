package com.aalyrics.car

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether the lyrics view is on the car screen, so the media card can stop repeating the lyric. */
object LyricsView {
    private val _isOpen = MutableStateFlow(false)
    val isOpen: StateFlow<Boolean> = _isOpen.asStateFlow()

    internal fun setOpen(open: Boolean) {
        _isOpen.value = open
    }

    private val _onCar = MutableStateFlow(false)
    /** Whether the lyrics screen is showing on a car right now, in either kind of car app. */
    val onCar: StateFlow<Boolean> = _onCar.asStateFlow()

    internal fun setOnCar(showing: Boolean) {
        _onCar.value = showing
    }
}
