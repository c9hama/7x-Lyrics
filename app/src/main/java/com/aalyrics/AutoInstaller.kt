package com.aalyrics

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * Re-installs this app through Android's own package installer, tagged with the Play Store as
 * installer, the way AAAD does. Real cars only show sideloaded car screens when the install looks
 * like it came through the normal installer for the Play Store, not from adb.
 */
object AutoInstaller {
    private const val PLAY_STORE = "com.android.vending"

    /**
     * The app Android recorded as this install's installer. Real cars only show the car screen
     * when it's the Play Store; some phones (Samsung, Xiaomi/HyperOS, Pixel on Android 17)
     * ignore our request for that, and only adb or Shizuku can set it there.
     */
    fun recordedInstaller(context: android.content.Context): String? = runCatching {
        context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
    }.getOrNull()

    fun looksLikePlayStore(context: android.content.Context) = recordedInstaller(context) == PLAY_STORE

    fun reinstallForAndroidAuto(activity: Activity) {
        if (!canInstall(activity)) return
        // Our own installed APK, copied somewhere the installer can read via a content URI.
        val apk = File(activity.cacheDir, "updates/self.apk").apply { parentFile?.mkdirs() }
        File(activity.applicationInfo.sourceDir).copyTo(apk, overwrite = true)
        install(activity, apk)
    }

    /** Android asks once to allow this app to install apps; false (and opens that screen) until it's allowed. */
    fun canInstall(activity: Activity): Boolean {
        if (activity.packageManager.canRequestPackageInstalls()) return true
        activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
        return false
    }

    /** Installs [apk] (in the app cache) the same way, so an update also keeps the car showing the app. */
    fun install(activity: Activity, apk: File) {
        if (!canInstall(activity)) return
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", apk)

        @Suppress("DEPRECATION") // still the only way to pass the installer package name
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .putExtra(Intent.EXTRA_INSTALLER_PACKAGE_NAME, PLAY_STORE)
            .putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
        activity.startActivity(intent)
    }
}
