package com.aalyrics.source

import android.service.notification.NotificationListenerService

/**
 * Exists only so Android grants us notification access, which is what lets
 * MediaSessionManager hand us other apps' media sessions.
 */
class MediaListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        NowPlayingTracker.ensureStarted(this)
        // Android binds this after every phone restart, so the update check survives one.
        com.aalyrics.update.Updater.ensureRunning(this)
    }

    override fun onListenerDisconnected() {
        NowPlayingTracker.stop()
    }
}
