package com.aalyrics

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.aalyrics.lyrics.Lyrics
import com.aalyrics.source.NowPlayingTracker
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Phone-side setup screen and a preview of what the car will show. */
class MainActivity : ComponentActivity() {
    private lateinit var accessCard: View
    private lateinit var source: TextView
    private lateinit var track: TextView
    private lateinit var status: TextView
    private lateinit var current: TextView
    private lateinit var next: TextView
    private lateinit var warningRow: View
    private lateinit var syncSection: View
    private lateinit var syncValue: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        accessCard = findViewById(R.id.access_card)
        source = findViewById(R.id.source)
        track = findViewById(R.id.track)
        status = findViewById(R.id.status)
        current = findViewById(R.id.current_line)
        next = findViewById(R.id.next_line)
        findViewById<Button>(R.id.grant_access).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        CrashLog.install(this)
        findViewById<TextView>(R.id.brand_link).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://7xdevs.com")))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        AppSettings.load(this)
        requestMicIfAsked(intent)
        setUpUpdates()
        findViewById<Button>(R.id.aa_install).setOnClickListener { AutoInstaller.reinstallForAndroidAuto(this) }
        findViewById<Button>(R.id.clear_error).setOnClickListener {
            CrashLog.clear()
            showLastError()
        }
        findViewById<Switch>(R.id.karaoke_switch).apply {
            isChecked = AppSettings.karaoke.value
            setOnCheckedChangeListener { _, checked -> AppSettings.setKaraoke(this@MainActivity, checked) }
        }
        // Car-screen look, shared with the renderer's preferences (it applies changes live).
        val viewPrefs = getSharedPreferences("lyrics_view", MODE_PRIVATE)
        val sizes = mapOf(R.id.size_small to 0.85f, R.id.size_medium to 1f, R.id.size_large to 1.2f)
        findViewById<RadioGroup>(R.id.lyrics_size).apply {
            val current = viewPrefs.getFloat("text_scale", 1f)
            check(sizes.minByOrNull { kotlin.math.abs(it.value - current) }!!.key)
            setOnCheckedChangeListener { _, id -> sizes[id]?.let { viewPrefs.edit().putFloat("text_scale", it).apply() } }
        }
        findViewById<Switch>(R.id.moving_background_switch).apply {
            isChecked = viewPrefs.getBoolean("moving_background", true)
            setOnCheckedChangeListener { _, on -> viewPrefs.edit().putBoolean("moving_background", on).apply() }
        }
        findViewById<Button>(R.id.open_sync_editor).setOnClickListener {
            startActivity(Intent(this, SyncEditorActivity::class.java))
        }
        warningRow = findViewById(R.id.warning_row)
        syncSection = findViewById(R.id.sync_section)
        syncValue = findViewById(R.id.sync_value)
        findViewById<Button>(R.id.dismiss_warning).setOnClickListener { LyricsEngine.dismissTimingWarning() }
        findViewById<Button>(R.id.sync_earlier).setOnClickListener { LyricsEngine.nudge(LyricsEngine.SYNC_STEP_MS) }
        findViewById<Button>(R.id.sync_later).setOnClickListener { LyricsEngine.nudge(-LyricsEngine.SYNC_STEP_MS) }
        findViewById<Button>(R.id.sync_reset).setOnClickListener { LyricsEngine.resetOffset() }
        findViewById<Button>(R.id.other_lyrics).setOnClickListener { LyricsEngine.otherLyrics() }
        findViewById<Button>(R.id.missing_list).setOnClickListener { startActivity(Intent(this, MissingLyricsActivity::class.java)) }
        val globalValue = findViewById<TextView>(R.id.global_value)
        fun moveAll(deltaMs: Long) = AppSettings.setGlobalOffsetMs(this, AppSettings.globalOffsetMs.value + deltaMs)
        findViewById<Button>(R.id.global_earlier).setOnClickListener { moveAll(AppSettings.GLOBAL_OFFSET_STEP_MS) }
        findViewById<Button>(R.id.global_later).setOnClickListener { moveAll(-AppSettings.GLOBAL_OFFSET_STEP_MS) }
        lifecycleScope.launch {
            AppSettings.globalOffsetMs.collect { ms ->
                globalValue.text = when {
                    ms == 0L -> getString(R.string.global_timing_none)
                    ms > 0 -> getString(R.string.sync_shown_earlier, "%.1f".format(ms / 1000f))
                    else -> getString(R.string.sync_shown_later, "%.1f".format(-ms / 1000f))
                }
            }
        }

        LyricsEngine.start(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(NowPlayingTracker.state, LyricsEngine.display, ::Pair).collect { (src, display) ->
                    render(src, display)
                }
            }
        }
    }

    private fun showLastError() {
        val text = CrashLog.read()
        findViewById<View>(R.id.error_section).visibility = if (text == null) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.error_text).text = text.orEmpty()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requestMicIfAsked(intent)
        if (intent.getBooleanExtra(com.aalyrics.update.Updater.EXTRA_SHOW_UPDATE, false)) com.aalyrics.update.Updater.known(this)?.let(::showUpdate)
    }

    // ---- Updates ----

    private var checking = false

    private fun setUpUpdates() {
        val status = findViewById<TextView>(R.id.update_status)
        status.text = getString(R.string.update_version, com.aalyrics.update.Updater.installedVersion(this))
        findViewById<Switch>(R.id.update_auto_switch).apply {
            isChecked = com.aalyrics.update.Updater.autoCheck(this@MainActivity)
            setOnCheckedChangeListener { _, on -> com.aalyrics.update.Updater.setAutoCheck(this@MainActivity, on) }
        }
        findViewById<Button>(R.id.update_check).setOnClickListener { checkForUpdate(force = true) }
        findViewById<Button>(R.id.update_button).setOnClickListener { startUpdate() }
        com.aalyrics.update.Updater.schedule(this)
        com.aalyrics.update.Updater.known(this)?.let(::showUpdate)
        if (com.aalyrics.update.Updater.autoCheck(this)) checkForUpdate(force = false)
    }

    private fun checkForUpdate(force: Boolean) {
        if (checking) return
        checking = true
        val status = findViewById<TextView>(R.id.update_status)
        val version = getString(R.string.update_version, com.aalyrics.update.Updater.installedVersion(this))
        if (force) status.text = getString(R.string.update_checking)
        lifecycleScope.launch {
            runCatching { com.aalyrics.update.Updater.check(this@MainActivity, force) }
                .onSuccess { release ->
                    if (release != null) {
                        showUpdate(release)
                        status.text = version
                    } else {
                        findViewById<View>(R.id.update_card).visibility = View.GONE
                        status.text = if (force) "$version · ${getString(R.string.update_latest)}" else version
                    }
                }
                .onFailure { if (force) status.text = getString(R.string.update_failed, it.message ?: it.javaClass.simpleName) }
            checking = false
        }
    }

    private var pendingRelease: com.aalyrics.update.Updater.Release? = null

    private fun showUpdate(release: com.aalyrics.update.Updater.Release) {
        pendingRelease = release
        findViewById<View>(R.id.update_card).visibility = View.VISIBLE
        findViewById<TextView>(R.id.update_title).text = getString(R.string.update_available, release.version)
        findViewById<TextView>(R.id.update_notes).text = release.notes
            .replace(Regex("(?m)^#+\\s*"), "").replace("**", "") + // plain text from the Markdown notes
            if (AutoInstaller.looksLikePlayStore(this) && AutoInstaller.recordedInstaller(this) != null) "\n\n" + getString(R.string.update_redo_note) else ""
    }

    /** One tap: download the release APK and hand it to Android's installer. */
    private fun startUpdate() {
        val release = pendingRelease ?: return
        // Android asks once to allow installing apps, unless Shizuku does the install.
        if (!ShizukuInstaller.running() && !AutoInstaller.canInstall(this)) return
        val button = findViewById<Button>(R.id.update_button)
        val status = findViewById<TextView>(R.id.update_status)
        button.isEnabled = false
        lifecycleScope.launch {
            runCatching {
                com.aalyrics.update.Updater.download(this@MainActivity, release) { f ->
                    status.text = getString(R.string.update_downloading, (f * 100).toInt())
                }
            }.onSuccess { apk ->
                status.text = getString(R.string.update_installing)
                AutoInstaller.install(this@MainActivity, apk)
            }.onFailure {
                status.text = it.message ?: getString(R.string.update_failed, it.javaClass.simpleName)
            }
            button.isEnabled = true
        }
    }

    /** Opened from 7x Browser's "allow the microphone" notification. */
    private fun requestMicIfAsked(intent: Intent?) {
        if (intent?.getBooleanExtra(com.aalyrics.car.browser.BrowserInput.EXTRA_REQUEST_MIC, false) != true) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
        }
    }

    override fun onResume() {
        super.onResume()
        showLastError()
        val granted = NowPlayingTracker.ensureStarted(this)
        accessCard.visibility = if (granted) View.GONE else View.VISIBLE
        showInstallerStatus()
    }

    /** Re-checked on every return, e.g. after "Install for Android Auto" or an update. */
    private fun showInstallerStatus() {
        val view = findViewById<TextView>(R.id.aa_install_status)
        if (AutoInstaller.looksLikePlayStore(this)) {
            view.text = getString(R.string.aa_install_ok)
            view.setOnClickListener(null)
        } else {
            val installer = AutoInstaller.recordedInstaller(this) ?: getString(R.string.aa_install_unknown)
            view.text = getString(R.string.aa_install_wrong, installer)
            view.setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(TROUBLESHOOTING_URL)))
            }
        }
    }

    private fun render(src: NowPlayingTracker.Source, display: LyricsEngine.Display) {
        source.text = src.controller?.packageName?.let { getString(R.string.source_format, it) }
            ?: getString(R.string.waiting_subtitle)
        track.text = display.track?.let { listOf(it.title, it.artist).filter(String::isNotBlank).joinToString(" · ") }.orEmpty()
        status.text = when (val s = display.status) {
            LyricsEngine.Status.Idle -> ""
            LyricsEngine.Status.Loading -> getString(R.string.status_loading)
            is LyricsEngine.Status.Failed -> getString(R.string.status_failed) + " (${s.message})"
            is LyricsEngine.Status.Ready -> when (s.lyrics) {
                is Lyrics.Synced -> when {
                    s.lyrics.estimated -> getString(R.string.status_estimated, display.source)
                    display.source.isNotEmpty() && display.choices > 0 ->
                        getString(R.string.options_choice, getString(R.string.status_synced_from, s.lyrics.lines.size, display.source), display.choice, display.choices)
                    display.source.isNotEmpty() -> getString(R.string.status_synced_from, s.lyrics.lines.size, display.source)
                    else -> getString(R.string.status_synced, s.lyrics.lines.size)
                }
                is Lyrics.Plain -> getString(R.string.status_unsynced)
                Lyrics.Instrumental -> getString(R.string.status_instrumental)
                Lyrics.NotFound -> getString(R.string.status_not_found)
            }
        }
        current.text = display.currentLine.orEmpty()
        next.text = display.nextLine.orEmpty()

        val hasSynced = (display.status as? LyricsEngine.Status.Ready)?.lyrics is Lyrics.Synced
        findViewById<View>(R.id.other_lyrics).visibility = if (display.track != null) View.VISIBLE else View.GONE
        warningRow.visibility = if (display.timingMayBeOff) View.VISIBLE else View.GONE
        syncSection.visibility = if (hasSynced) View.VISIBLE else View.GONE
        val seconds = kotlin.math.abs(display.offsetMs).let { if (it % 500L == 0L) "%.1f".format(it / 1000f) else "%.2f".format(it / 1000f) }
        syncValue.text = when {
            display.offsetMs == 0L -> getString(R.string.sync_in_sync)
            display.offsetMs > 0 -> getString(R.string.sync_shown_earlier, seconds)
            else -> getString(R.string.sync_shown_later, seconds)
        }
    }

    private companion object {
        const val TROUBLESHOOTING_URL = "https://github.com/c9hama/7x-Lyrics#car-doesnt-show-7x-lyrics"
    }
}
