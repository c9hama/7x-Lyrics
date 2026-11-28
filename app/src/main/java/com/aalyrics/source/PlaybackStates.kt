package com.aalyrics.source

import android.media.session.PlaybackState

/** The player is fetching audio (buffering, connecting, skipping): show it as loading, not paused. */
val PlaybackState?.isLoading: Boolean
    get() = when (this?.state) {
        PlaybackState.STATE_BUFFERING,
        PlaybackState.STATE_CONNECTING,
        PlaybackState.STATE_SKIPPING_TO_NEXT,
        PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
        PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> true
        else -> false
    }

/** Playing, or about to once loaded: the listener expects sound, so play/pause should pause. */
val PlaybackState?.wantsToPlay: Boolean
    get() = this?.state == PlaybackState.STATE_PLAYING || isLoading
