package com.aalyrics

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import java.io.File

/**
 * Debug builds only: the phone app's main screen, shown over the lock screen so its layout can be
 * checked while the phone is locked, in either appearance without touching the phone's setting:
 *   adb shell am start -n com.aalyrics.view/com.aalyrics.MainPreviewActivity [--ei tab 1]
 *   adb shell run-as com.aalyrics.view touch files/preview_light     (light; remove the file for the phone's own)
 */
class MainPreviewActivity : MainActivity() {
    override fun attachBaseContext(newBase: Context) {
        val light = File(newBase.filesDir, "preview_light").exists()
        val dark = File(newBase.filesDir, "preview_dark").exists()
        if (!light && !dark) return super.attachBaseContext(newBase)
        val config = Configuration(newBase.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                (if (light) Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES)
        }
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        super.onCreate(savedInstanceState)
    }
}
