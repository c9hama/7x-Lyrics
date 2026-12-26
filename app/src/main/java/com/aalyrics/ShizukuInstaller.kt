package com.aalyrics

import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.File
import kotlin.coroutines.resume

/**
 * Installs an APK through Shizuku as the shell, with the Play Store recorded as installer
 * (the same as `adb install -i com.android.vending -r`). Needed on phones whose package
 * installer ignores [AutoInstaller]'s request for that (Samsung, Xiaomi/HyperOS, Pixel on
 * Android 17), or real cars hide the app.
 */
object ShizukuInstaller {
    private const val TAG = "ShizukuInstaller"
    private const val PERMISSION_REQUEST = 7301

    /** Shizuku is installed and its service is running. */
    fun running(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    private fun granted(): Boolean =
        runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    /** Asks Shizuku (once) to let 7x Lyrics use it; true when allowed. */
    suspend fun ensurePermission(): Boolean {
        if (!running()) return false
        if (granted()) return true
        if (runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)) return false // denied for good
        return suspendCancellableCoroutine { cont ->
            val listener = object : Shizuku.OnRequestPermissionResultListener {
                override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                    if (requestCode != PERMISSION_REQUEST) return
                    Shizuku.removeRequestPermissionResultListener(this)
                    if (cont.isActive) cont.resume(grantResult == PackageManager.PERMISSION_GRANTED)
                }
            }
            Shizuku.addRequestPermissionResultListener(listener)
            cont.invokeOnCancellation { Shizuku.removeRequestPermissionResultListener(listener) }
            Shizuku.requestPermission(PERMISSION_REQUEST)
        }
    }

    /**
     * Streams [apk] into `cmd package install` run as the shell. Returns null on success,
     * or the error text. Replacing 7x Lyrics itself ends this process when the install commits.
     */
    suspend fun install(apk: File): String? = withContext(Dispatchers.IO) {
        try {
            val cmd = arrayOf("cmd", "package", "install", "-r", "-i", PLAY_STORE, "--user", "current", "-S", apk.length().toString())
            val process = newProcess(cmd)
            process.outputStream.use { out -> apk.inputStream().use { it.copyTo(out) } }
            val output = process.inputStream.bufferedReader().readText().trim()
            val errors = process.errorStream.bufferedReader().readText().trim()
            val code = process.waitFor()
            Log.i(TAG, "install exit=$code out=$output err=$errors")
            if (code == 0 && output.contains("Success")) null else (errors.ifEmpty { output }.ifEmpty { "exit code $code" })
        } catch (e: Exception) {
            Log.w(TAG, "install via Shizuku failed", e)
            e.message ?: e.javaClass.simpleName
        }
    }

    /** Shizuku keeps newProcess private in API 13 (it prefers user services); it still works for one command. */
    private fun newProcess(cmd: Array<String>): java.lang.Process {
        val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        return m.invoke(null, cmd, null, null) as java.lang.Process
    }

    private const val PLAY_STORE = "com.android.vending"
}
