package com.aalyrics

import com.aalyrics.car.CarLook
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
open class MainActivity : ComponentActivity() {
    private lateinit var accessCard: View
    private lateinit var source: TextView
    private lateinit var status: TextView
    private lateinit var preview: CarPreviewView
    private lateinit var settingsPreview: CarPreviewView
    private lateinit var wash: View
    private var tab = TAB_HOME
    private var accessGranted = false
    private var washColor = 0
    private var washKey: Any? = null
    private lateinit var warningRow: View
    private lateinit var syncSection: View
    private lateinit var syncValue: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        accessCard = findViewById(R.id.access_card)
        source = findViewById(R.id.source)
        status = findViewById(R.id.status)
        preview = findViewById(R.id.car_preview)
        // In Settings: a whole 800dp-wide car screen scaled down, to watch while changing its look.
        settingsPreview = findViewById<CarPreviewView>(R.id.settings_preview).apply {
            asCarOf = 800
            interactive = false
        }
        wash = findViewById(R.id.home_wash)
        setUpTabs(savedInstanceState?.getInt(STATE_TAB, TAB_HOME) ?: intent.getIntExtra(EXTRA_TAB, TAB_HOME).coerceIn(TAB_HOME, TAB_SETTINGS))
        // The car opens videos in its own browser; here the phone's YouTube does it better.
        preview.onVideo = {
            LyricsEngine.display.value.track?.let { t ->
                val query = android.net.Uri.encode("${t.title} ${t.artist}".trim())
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/results?search_query=$query"))) }
            }
        }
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
        findViewById<Button>(R.id.home_install).setOnClickListener { AutoInstaller.reinstallForAndroidAuto(this) }
        findViewById<Button>(R.id.clear_error).setOnClickListener {
            CrashLog.clear()
            showLastError()
        }
        findViewById<Switch>(R.id.karaoke_switch).apply {
            isChecked = AppSettings.karaoke.value
            setOnCheckedChangeListener { _, checked -> AppSettings.setKaraoke(this@MainActivity, checked) }
        }
        lifecycleScope.launch { AppSettings.karaoke.collect { preview.setKaraoke(it); settingsPreview.setKaraoke(it) } }
        lifecycleScope.launch { com.aalyrics.car.LyricsView.onCar.collect { showHeadline() } }
        // Car-screen look, shared with the renderer's preferences (it applies changes live).
        val viewPrefs = getSharedPreferences("lyrics_view", MODE_PRIVATE)
        val sizes = mapOf(R.id.size_small to 0.85f, R.id.size_medium to 1f, R.id.size_large to 1.2f)
        findViewById<RadioGroup>(R.id.lyrics_size).apply {
            val current = viewPrefs.getFloat("text_scale", 1f)
            check(sizes.minByOrNull { kotlin.math.abs(it.value - current) }!!.key)
            setOnCheckedChangeListener { _, id -> sizes[id]?.let { viewPrefs.edit().putFloat("text_scale", it).apply() } }
        }
        val themes = mapOf(
            R.id.theme_auto to CarLook.AUTO,
            R.id.theme_light to CarLook.LIGHT,
            R.id.theme_dark to CarLook.DARK,
        )
        findViewById<RadioGroup>(R.id.car_theme).apply {
            val current = viewPrefs.getString(CarLook.KEY_THEME, CarLook.AUTO)
            check(themes.entries.firstOrNull { it.value == current }?.key ?: R.id.theme_auto)
            setOnCheckedChangeListener { _, id -> themes[id]?.let { viewPrefs.edit().putString(CarLook.KEY_THEME, it).apply() } }
        }
        findViewById<Switch>(R.id.moving_background_switch).apply {
            isChecked = viewPrefs.getBoolean("moving_background", true)
            setOnCheckedChangeListener { _, on -> viewPrefs.edit().putBoolean("moving_background", on).apply() }
        }
        findViewById<Switch>(R.id.cover_side_switch).apply {
            isChecked = viewPrefs.getBoolean("cover_side", true)
            setOnCheckedChangeListener { _, on -> viewPrefs.edit().putBoolean("cover_side", on).apply() }
        }
        findViewById<Switch>(R.id.floating_switch).apply {
            isChecked = viewPrefs.getBoolean("floating_card", true)
            setOnCheckedChangeListener { _, on -> viewPrefs.edit().putBoolean("floating_card", on).apply() }
        }
        findViewById<View>(R.id.open_sync_editor).setOnClickListener {
            startActivity(Intent(this, SyncEditorActivity::class.java))
        }
        warningRow = findViewById(R.id.warning_row)
        syncSection = findViewById(R.id.sync_section)
        syncValue = findViewById(R.id.sync_value)
        findViewById<Button>(R.id.dismiss_warning).setOnClickListener { LyricsEngine.dismissTimingWarning() }
        findViewById<Button>(R.id.sync_earlier).setOnClickListener { LyricsEngine.nudge(LyricsEngine.SYNC_STEP_MS) }
        findViewById<Button>(R.id.sync_later).setOnClickListener { LyricsEngine.nudge(-LyricsEngine.SYNC_STEP_MS) }
        findViewById<Button>(R.id.sync_reset).setOnClickListener { LyricsEngine.resetOffset() }
        findViewById<View>(R.id.other_lyrics).setOnClickListener { LyricsEngine.otherLyrics() }
        findViewById<View>(R.id.missing_list).setOnClickListener { startActivity(Intent(this, MissingLyricsActivity::class.java)) }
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
                // Debug builds can show made-up songs instead (README screenshots); see DemoMode.
                com.aalyrics.car.DemoMode.wrap(this@MainActivity,
                    combine(NowPlayingTracker.state, LyricsEngine.display, ::Pair)).collect { (src, display) ->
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
        if (intent.getBooleanExtra(com.aalyrics.update.Updater.EXTRA_SHOW_UPDATE, false)) {
            com.aalyrics.update.Updater.known(this)?.let(::showUpdate)
            showTab(TAB_SETTINGS, animate = false)
        }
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

    // Only the preview of the tab on show is drawn, and only while this screen is.
    override fun onStart() {
        super.onStart()
        startPreviews()
    }

    override fun onStop() {
        preview.stop()
        settingsPreview.stop()
        super.onStop()
    }

    override fun onDestroy() {
        preview.release()
        settingsPreview.release()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_TAB, tab)
    }

    private fun startPreviews() {
        if (tab == TAB_HOME) { settingsPreview.stop(); preview.start() } else { preview.stop(); settingsPreview.start() }
    }

    // ---- Tabs: a floating pill whose amber marker slides to the chosen one ----

    private fun setUpTabs(initial: Int) {
        val root = findViewById<View>(R.id.root)
        val pages = findViewById<View>(R.id.pages)
        val bar = findViewById<View>(R.id.tab_bar)
        val gap = (16 * resources.displayMetrics.density).toInt()
        // Edge to edge: the wash runs under the status bar; pages start below it; the bar floats above the system's.
        root.setOnApplyWindowInsetsListener { _, insets ->
            val top: Int
            val bottom: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                top = bars.top
                bottom = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                top = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                bottom = insets.systemWindowInsetBottom
            }
            pages.setPadding(0, top, 0, 0)
            (bar.layoutParams as android.view.ViewGroup.MarginLayoutParams).bottomMargin = bottom + gap
            bar.requestLayout()
            insets
        }
        findViewById<View>(R.id.tab_home).setOnClickListener { showTab(TAB_HOME, animate = true) }
        findViewById<View>(R.id.tab_settings).setOnClickListener { showTab(TAB_SETTINGS, animate = true) }
        // Back from Settings goes Home first.
        onBackPressedDispatcher.addCallback(this, backToHome)
        showTab(initial, animate = false)
    }

    private val backToHome = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = showTab(TAB_HOME, animate = true)
    }

    private fun showTab(index: Int, animate: Boolean) {
        val changed = index != tab
        tab = index
        val home = findViewById<View>(R.id.page_home)
        val settings = findViewById<View>(R.id.page_settings)
        val (incoming, outgoing) = if (index == TAB_HOME) home to settings else settings to home
        outgoing.animate().cancel()
        outgoing.visibility = View.GONE
        incoming.visibility = View.VISIBLE
        incoming.animate().cancel()
        val rise = 14 * resources.displayMetrics.density
        if (animate && changed) {
            incoming.alpha = 0f
            incoming.translationY = rise
            incoming.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        } else {
            incoming.alpha = 1f
            incoming.translationY = 0f
        }
        findViewById<View>(R.id.tab_home).isSelected = index == TAB_HOME
        findViewById<View>(R.id.tab_settings).isSelected = index == TAB_SETTINGS
        val marker = findViewById<View>(R.id.tab_marker)
        val slide = index * 126 * resources.displayMetrics.density
        marker.animate().cancel()
        if (animate && changed) marker.animate().translationX(slide).setDuration(260).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        else marker.translationX = slide
        // The cover's colour belongs to Home.
        wash.animate().cancel()
        if (animate && changed) wash.animate().alpha(if (index == TAB_HOME) 1f else 0f).setDuration(220).start() else wash.alpha = if (index == TAB_HOME) 1f else 0f
        backToHome.isEnabled = index != TAB_HOME
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) startPreviews()
    }

    override fun onResume() {
        super.onResume()
        showLastError()
        accessGranted = NowPlayingTracker.ensureStarted(this)
        showInstallerStatus()
        showSetup()
        showHeadline()
    }

    /** Home shows the setup steps only while one is missing, each with the one amber button. */
    private fun showSetup() {
        val installed = AutoInstaller.looksLikePlayStore(this)
        findViewById<View>(R.id.setup_card).visibility = if (accessGranted && installed) View.GONE else View.VISIBLE
        accessCard.visibility = if (accessGranted) View.GONE else View.VISIBLE
        // One step at a time: notification access first, then the install.
        findViewById<View>(R.id.home_install_step).visibility = if (accessGranted && !installed) View.VISIBLE else View.GONE
    }

    /** The big line on Home: what is going on right now. */
    private fun showHeadline() {
        val ready = accessGranted && AutoInstaller.looksLikePlayStore(this)
        val onCar = com.aalyrics.car.LyricsView.onCar.value
        findViewById<TextView>(R.id.headline).setText(when {
            !ready -> R.string.headline_todo
            onCar -> R.string.headline_car
            else -> R.string.headline_ready
        })
        findViewById<TextView>(R.id.subline).setText(when {
            !ready -> R.string.subline_todo
            onCar -> R.string.subline_car
            else -> R.string.subline_ready
        })
    }

    /**
     * Home takes on the playing cover's colour, as the car screen does: a wash that fades down into
     * the page, cross-fading from song to song. Without a cover it is the brand's amber or ink.
     */
    private fun showWash(art: android.graphics.Bitmap?) {
        if (art === washKey && washColor != 0) return
        washKey = art
        val night = com.aalyrics.car.CarLook.isNight(resources.configuration)
        val tones = art?.let {
            runCatching {
                val small = android.graphics.Bitmap.createScaledBitmap(it, 32, 32, true)
                val pixels = IntArray(32 * 32).also { p -> small.getPixels(p, 0, 32, 0, 0, 32, 32) }
                com.aalyrics.car.CoverTones.fromPixels(pixels)
            }.getOrNull()
        }
        val base = when {
            tones == null -> getColor(if (night) R.color.brand_ink_soft else R.color.brand_amber)
            night -> com.aalyrics.car.CoverTones.deep(tones.onLight)
            else -> tones.light
        }
        val target = (base and 0x00FFFFFF) or ((if (night) 0x99 else if (tones == null) 0x55 else 0xD9) shl 24)
        val from = if (washColor == 0) target and 0x00FFFFFF else washColor
        android.animation.ValueAnimator.ofArgb(from, target).apply {
            duration = 600
            addUpdateListener { a ->
                val c = a.animatedValue as Int
                washColor = c
                wash.background = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(c, (c and 0x00FFFFFF) or ((c ushr 24) * 55 / 100 shl 24), c and 0x00FFFFFF),
                )
            }
        }.start()
    }

    /** Re-checked on every return, e.g. after "Install for Android Auto" or an update. */
    private fun showInstallerStatus() {
        val view = findViewById<TextView>(R.id.aa_install_status)
        if (AutoInstaller.looksLikePlayStore(this)) {
            view.text = getString(R.string.aa_install_ok)
            view.setTextColor(getColor(R.color.good))
            view.setOnClickListener(null)
        } else {
            view.setTextColor(getColor(R.color.notice_text))
            val installer = AutoInstaller.recordedInstaller(this) ?: getString(R.string.aa_install_unknown)
            view.text = getString(R.string.aa_install_wrong, installer)
            view.setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(TROUBLESHOOTING_URL)))
            }
        }
    }

    private fun render(src: NowPlayingTracker.Source, display: LyricsEngine.Display) {
        preview.update(src, display)
        settingsPreview.update(src, display)
        showWash(src.metadata?.let {
            it.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART) ?: it.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART)
                ?: it.getBitmap(android.media.MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        })
        // Which app is followed, by its name ("YouTube Music"), not its package.
        // A song without a controller only happens with the debug demo songs.
        source.text = if (src.controller != null || src.metadata != null) {
            getString(R.string.source_format, src.player.label.ifEmpty { src.controller?.packageName.orEmpty() })
        } else getString(R.string.waiting_subtitle)
        status.text = when (val s = display.status) {
            LyricsEngine.Status.Idle -> getString(R.string.waiting_title)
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
        }.replaceFirstChar { it.uppercase() }

        val hasSynced = (display.status as? LyricsEngine.Status.Ready)?.lyrics is Lyrics.Synced
        // Tiles keep their place; the ones that need a song are just dimmed without one.
        for (id in intArrayOf(R.id.other_lyrics, R.id.open_sync_editor)) findViewById<View>(id).apply {
            isEnabled = display.track != null
            alpha = if (isEnabled) 1f else 0.45f
        }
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
        const val TAB_HOME = 0
        const val TAB_SETTINGS = 1
        const val STATE_TAB = "tab"
        /** Intent extra: 0 opens Home, 1 opens Settings. */
        const val EXTRA_TAB = "tab"
        const val TROUBLESHOOTING_URL = "https://github.com/c9hama/7x-Lyrics#car-doesnt-show-7x-lyrics"
    }
}
