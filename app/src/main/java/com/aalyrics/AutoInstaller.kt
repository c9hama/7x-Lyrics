package com.aalyrics

import android.app.Activity
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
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

    fun reinstallForAndroidAuto(activity: ComponentActivity) {
        if (!ShizukuInstaller.running() && !canInstall(activity)) return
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

    /**
     * Installs [apk] (in the app cache) so the car keeps showing the app: through Shizuku when
     * it's running (the Play Store is then really recorded as installer), else through Android's
     * package installer with that request.
     */
    fun install(activity: ComponentActivity, apk: File) {
        activity.lifecycleScope.launch {
            if (ShizukuInstaller.running() && ShizukuInstaller.ensurePermission()) {
                Toast.makeText(activity, R.string.shizuku_installing, Toast.LENGTH_SHORT).show()
                // Replacing ourselves ends this process on success, so a toast may never show.
                val error = ShizukuInstaller.install(apk) ?: run {
                    Toast.makeText(activity, R.string.shizuku_installed, Toast.LENGTH_LONG).show()
                    return@launch
                }
                Toast.makeText(activity, activity.getString(R.string.shizuku_failed, error), Toast.LENGTH_LONG).show()
            }
            systemInstall(activity, apk)
        }
    }

    private fun systemInstall(activity: Activity, apk: File) {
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
