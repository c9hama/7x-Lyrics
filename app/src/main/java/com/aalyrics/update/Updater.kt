package com.aalyrics.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import com.aalyrics.MainActivity
import com.aalyrics.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks GitHub Releases for a newer 7x Lyrics, tells the user on the phone, and downloads the
 * APK for a one-tap update (installed through [com.aalyrics.AutoInstaller], so the car keeps
 * showing the app). No account or tracking: one public request, at most once a day.
 */
object Updater {
    private const val TAG = "Updater"
    private const val LATEST_URL = "https://api.github.com/repos/c9hama/7x-Lyrics/releases/latest"
    private const val USER_AGENT = "7xLyrics-updater (7xdevs.com)"
    private const val PREFS = "updates"
    private const val CHANNEL = "updates"
    private const val NOTIFY_ID = 7201
    private const val JOB_ID = 7201
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    const val EXTRA_SHOW_UPDATE = "show_update"

    data class Release(val version: String, val title: String, val notes: String, val apkUrl: String, val apkSize: Long, val pageUrl: String)

    fun installedVersion(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"

    private fun installedCode(context: Context): Long =
        context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

    fun autoCheck(context: Context) = prefs(context).getBoolean("auto", true)
    fun setAutoCheck(context: Context, on: Boolean) {
        prefs(context).edit { putBoolean("auto", on) }
        if (on) schedule(context) else context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
    }

    /** The newer release found by the last check, if any (kept so the app can show it offline). */
    fun known(context: Context): Release? {
        val json = prefs(context).getString("release", null) ?: return null
        return runCatching { parse(JSONObject(json)) }.getOrNull()
            ?.takeIf { isNewer(it.version, installedVersion(context)) && it.apkUrl.isNotEmpty() }
    }

    /**
     * Asks GitHub for the latest release. Returns it when it's newer than this install, else null.
     * Unless [force], does nothing if the last check was less than a day ago.
     */
    suspend fun check(context: Context, force: Boolean = false): Release? = withContext(Dispatchers.IO) {
        val p = prefs(context)
        val now = System.currentTimeMillis()
        if (!force && now - p.getLong("checked_at", 0) < DAY_MS) return@withContext known(context)
        val json = JSONObject(get(LATEST_URL))
        p.edit {
            putLong("checked_at", now)
            putString("release", json.toString())
        }
        val release = parse(json)
        Log.i(TAG, "latest ${release.version}, installed ${installedVersion(context)}")
        release.takeIf { isNewer(it.version, installedVersion(context)) && it.apkUrl.isNotEmpty() }
    }

    /** Phone notification for [release]; once per version. */
    fun notifyIfNew(context: Context, release: Release) {
        val p = prefs(context)
        if (p.getString("notified", null) == release.version) return
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = PendingIntent.getActivity(
            context, 3,
            Intent(context, MainActivity::class.java).putExtra(EXTRA_SHOW_UPDATE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_lyrics)
            .setContentTitle(context.getString(R.string.update_available, release.version))
            .setContentText(context.getString(R.string.update_tap))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFY_ID, n) }
            .onSuccess { Log.i(TAG, "notified about ${release.version}") }
            .onFailure { Log.w(TAG, "could not post the update notification", it) }
        p.edit { putString("notified", release.version) }
    }

    /**
     * Downloads the release APK into the app's cache and checks it really is a newer 7x Lyrics.
     * [progress] gets 0..1. Throws on network errors or a wrong file.
     */
    suspend fun download(context: Context, release: Release, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "updates/7x-Lyrics-${release.version}.apk").apply { parentFile?.mkdirs() }
        val conn = open(release.apkUrl)
        try {
            if (conn.responseCode != 200) throw IOException("Download failed (HTTP ${conn.responseCode})")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.apkSize
            conn.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) withContext(Dispatchers.Main) { progress((done.toFloat() / total).coerceAtMost(1f)) }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        val info = context.packageManager.getPackageArchiveInfo(file.path, 0)
            ?: throw IOException("The downloaded file isn't an app")
        if (info.packageName != context.packageName) throw IOException("The downloaded app isn't 7x Lyrics")
        if (info.longVersionCode <= installedCode(context)) throw IOException("You already have this version")
        file
    }

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val checking = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Called when the app's background parts start: the music listener (also after the phone
     * restarts) and a car connecting. Android drops the daily job when the phone restarts, and
     * people who only use the app in the car never open the phone app, which used to be the only
     * place the job was set up. This sets it up again and, when the last check is more than a day
     * old, checks right away.
     */
    fun ensureRunning(context: Context) {
        val app = context.applicationContext
        // A notification about a version that is installed by now is stale: take it away.
        if (known(app) == null) runCatching { NotificationManagerCompat.from(app).cancel(NOTIFY_ID) }
        if (!autoCheck(app)) return
        runCatching { schedule(app) }.onFailure { Log.w(TAG, "could not set up the daily check", it) }
        val sinceCheck = System.currentTimeMillis() - prefs(app).getLong("checked_at", 0)
        Log.i(TAG, "daily check in place; last check ${sinceCheck / 3_600_000} h ago")
        if (sinceCheck < DAY_MS) return
        if (!checking.compareAndSet(false, true)) return
        background.launch {
            runCatching { check(app) }
                .onSuccess { it?.let { release -> notifyIfNew(app, release) } }
                .onFailure { Log.w(TAG, "check at start failed", it) }
            checking.set(false)
        }
    }

    /** Daily background check while auto-check is on (needs internet; Android picks the time). */
    fun schedule(context: Context) {
        if (!autoCheck(context)) return
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (scheduler.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(DAY_MS)
            .build()
        scheduler.schedule(job)
    }

    // ---- helpers ----

    private fun parse(json: JSONObject): Release {
        val assets = json.optJSONArray("assets")
        var apkUrl = ""
        var apkSize = 0L
        for (i in 0 until (assets?.length() ?: 0)) {
            val a = assets!!.getJSONObject(i)
            if (a.optString("name").endsWith(".apk")) {
                apkUrl = a.optString("browser_download_url")
                apkSize = a.optLong("size")
                break
            }
        }
        return Release(
            version = json.optString("tag_name").removePrefix("v"),
            title = json.optString("name"),
            notes = json.optString("body").trim(),
            apkUrl = apkUrl,
            apkSize = apkSize,
            pageUrl = json.optString("html_url"),
        )
    }

    /** "0.0.10" > "0.0.9": compares the numbers part by part. */
    fun isNewer(candidate: String, installed: String): Boolean {
        fun parts(v: String) = v.split('.', '-').map { s -> s.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(installed)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 20_000
        instanceFollowRedirects = true // GitHub serves assets from a redirect
        setRequestProperty("User-Agent", USER_AGENT)
        setRequestProperty("Accept", "application/vnd.github+json")
    }

    private fun get(url: String): String {
        val conn = open(url)
        try {
            if (conn.responseCode != 200) throw IOException("GitHub answered HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Runs [Updater.check] in the background and notifies when there's a newer version. */
class UpdateJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            runCatching { Updater.check(this@UpdateJobService) }
                .onSuccess { it?.let { r -> Updater.notifyIfNew(this@UpdateJobService, r) } }
                .onFailure { Log.w("Updater", "background check failed", it) }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}
