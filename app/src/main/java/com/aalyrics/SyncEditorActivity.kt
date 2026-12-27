package com.aalyrics

import android.graphics.Typeface
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.aalyrics.lyrics.LrcLibClient
import com.aalyrics.lyrics.LrcParser
import com.aalyrics.lyrics.LyricLine
import com.aalyrics.lyrics.LyricsRepository
import com.aalyrics.lyrics.TrackCleaner
import com.aalyrics.lyrics.Lyrics
import com.aalyrics.source.NowPlayingTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tap-to-sync: for songs no source has synced lyrics for. Paste (or keep the pre-filled) text,
 * press Start, and tap once as each line begins; the song plays from the start while you tap.
 * The result is saved on the phone and used before any other source.
 */
class SyncEditorActivity : ComponentActivity() {
    private lateinit var title: String
    private lateinit var artist: String
    /** Timed entries so far: text lines in order, plus empty ones where a music break was marked. */
    private val entries = mutableListOf<LyricLine>()
    private val timedLines get() = entries.count { it.text.isNotEmpty() }
    private var lines: List<String> = emptyList()

    private lateinit var editStep: View
    private lateinit var tapStep: View
    private lateinit var textBox: EditText
    private lateinit var linkBox: EditText
    private lateinit var progress: TextView
    private lateinit var previousLine: TextView
    private lateinit var nextLine: TextView
    private lateinit var afterLine: TextView
    private lateinit var tapButton: Button
    private lateinit var breakButton: Button
    private lateinit var breakState: TextView
    private lateinit var saveButton: Button

    // Fixing single lines of lyrics that are already synced
    private lateinit var fixStep: LinearLayout
    private lateinit var fixList: LinearLayout
    private var fixLines = mutableListOf<LyricLine>()
    private var selected = -1

    // Sharing to LRCLIB
    private lateinit var shareStep: LinearLayout
    private lateinit var shareTitle: EditText
    private lateinit var shareArtist: EditText
    private lateinit var shareAlbum: EditText
    private lateinit var shareStatus: TextView
    private lateinit var publishButton: Button
    private var shareLines: List<LyricLine> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val track = LyricsEngine.display.value.track
        if (track == null) {
            Toast.makeText(this, R.string.sync_editor_no_song, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        title = track.title
        artist = track.artist
        setContentView(buildLayout())
        textBox.setText(initialText())
    }

    /** Unsynced text from a source, else the text of whatever synced lyrics exist. */
    private fun initialText(): String {
        LyricsEngine.repository.plainTextFor(title, artist)?.let { return it.trim() }
        val ready = (LyricsEngine.display.value.status as? LyricsEngine.Status.Ready)?.lyrics
        return when (ready) {
            is Lyrics.Plain -> ready.text.trim()
            is Lyrics.Synced -> ready.lines.map { it.text }.filter { it.isNotBlank() }.joinToString("\n")
            else -> ""
        }
    }

    /** Loads lyrics text from a pasted LyricsTranslate song link into the text box. */
    private fun loadLink() {
        val url = linkBox.text.toString().trim()
        if (url.isEmpty()) return
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { LyricsEngine.repository.lyricsTranslateFromLink(title, artist, url) }.getOrNull()
            }
            if (text == null) {
                Toast.makeText(this@SyncEditorActivity, R.string.sync_editor_link_failed, Toast.LENGTH_LONG).show()
            } else {
                textBox.setText(text)
                linkBox.setText("")
            }
        }
    }

    private fun startSyncing() {
        // Pasted .lrc lyrics already carry their timings: keep them instead of tapping.
        val pasted = LrcParser.parse(textBox.text.toString())
        if (pasted.size >= 3 && pasted.size >= textBox.text.lines().count { it.isNotBlank() } * 0.6) {
            LyricsEngine.repository.saveUserLyrics(title, artist, pasted)
            LyricsEngine.useOwnLyrics()
            Toast.makeText(this, R.string.sync_editor_lrc_saved, Toast.LENGTH_LONG).show()
            showShare(pasted)
            return
        }
        lines = textBox.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) {
            Toast.makeText(this, R.string.sync_editor_empty, Toast.LENGTH_SHORT).show()
            return
        }
        entries.clear()
        editStep.visibility = View.GONE
        tapStep.visibility = View.VISIBLE
        controls()?.seekTo(0)
        controls()?.play()
        render()
    }

    /** People tap a little after they hear something start; take that back off. */
    private fun stampNow() = (positionNow() - REACTION_MS).coerceAtLeast(entries.lastOrNull()?.timeMs ?: 0L)

    private fun tap() {
        val n = timedLines
        if (n >= lines.size) return
        entries += LyricLine(stampNow(), lines[n])
        render()
    }

    /** Marks where the singing stops for an instrumental part; shown as ♪ in the car. */
    private fun markBreak() {
        if (entries.isEmpty() || entries.last().text.isEmpty() || timedLines >= lines.size) return
        entries += LyricLine(stampNow(), "")
        render()
    }

    private fun undo() {
        if (entries.isEmpty()) return
        val removed = entries.removeAt(entries.lastIndex)
        // Replay from a few seconds before it so it can be tapped again.
        controls()?.seekTo((removed.timeMs - 3_000).coerceAtLeast(0))
        render()
    }

    private fun save() {
        LyricsEngine.repository.saveUserLyrics(title, artist, entries.toList())
        LyricsEngine.useOwnLyrics()
        Toast.makeText(this, R.string.sync_editor_saved, Toast.LENGTH_SHORT).show()
        showShare(entries.toList())
    }

    // ---- Fixing single lines ---------------------------------------------------------------

    private fun openFix() {
        fixLines = LyricsEngine.repository.userLines(title, artist).orEmpty().toMutableList()
        if (fixLines.isEmpty()) return
        selected = -1
        editStep.visibility = View.GONE
        fixStep.visibility = View.VISIBLE
        renderFix()
    }

    private fun renderFix() {
        val dp = resources.displayMetrics.density
        fixList.removeAllViews()
        fixLines.forEachIndexed { i, line ->
            fixList.addView(TextView(this).apply {
                text = "%d:%02d.%02d   %s".format(line.timeMs / 60_000, line.timeMs / 1000 % 60, line.timeMs / 10 % 100, line.text.ifBlank { "♪" })
                textSize = 16f
                textDirection = View.TEXT_DIRECTION_LTR
                typeface = if (i == selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(getColor(if (i == selected) R.color.content else R.color.content_soft))
                setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
                setOnClickListener {
                    selected = i
                    renderFix()
                }
            })
        }
    }

    /** Moves the selected line; it can't pass its neighbours. */
    private fun moveSelected(newTimeMs: Long) {
        val line = fixLines.getOrNull(selected) ?: return
        val min = fixLines.getOrNull(selected - 1)?.timeMs?.plus(50) ?: 0L
        val max = fixLines.getOrNull(selected + 1)?.timeMs?.minus(50) ?: Long.MAX_VALUE
        fixLines[selected] = line.copy(timeMs = newTimeMs.coerceIn(min, maxOf(min, max)))
        renderFix()
    }

    private fun saveFix() {
        LyricsEngine.repository.saveUserLyrics(title, artist, fixLines.sortedBy { it.timeMs })
        LyricsEngine.useOwnLyrics()
        Toast.makeText(this, R.string.sync_editor_saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    // ---- Sharing to LRCLIB -------------------------------------------------------------------

    private fun showShare(lines: List<LyricLine>) {
        shareLines = lines
        val track = LyricsEngine.display.value.track
        val clean = TrackCleaner.queries(title, artist).firstOrNull()
        shareTitle.setText(clean?.title ?: title)
        shareArtist.setText(clean?.artist ?: artist)
        shareAlbum.setText(track?.takeIf { it.title == title && it.artist == artist }?.album.orEmpty())
        shareStatus.text = ""
        editStep.visibility = View.GONE
        tapStep.visibility = View.GONE
        fixStep.visibility = View.GONE
        shareStep.visibility = View.VISIBLE
    }

    /** Uploads the synced lyrics to LRCLIB's public database; only on the user's tap. */
    private fun publish() {
        val track = LyricsEngine.display.value.track?.takeIf { it.title == title && it.artist == artist }
        val durationSec = ((track?.durationMs ?: 0L) / 1000).toInt()
        val t = shareTitle.text.toString().trim()
        val a = shareArtist.text.toString().trim()
        val album = shareAlbum.text.toString().trim()
        if (t.isEmpty() || a.isEmpty() || album.isEmpty() || durationSec <= 0 || shareLines.isEmpty()) {
            shareStatus.setText(R.string.share_need_details)
            return
        }
        val upload = LrcLibClient.Upload(
            t, a, album, durationSec,
            plainLyrics = shareLines.map { it.text }.filter { it.isNotBlank() }.joinToString("\n"),
            syncedLyrics = LyricsRepository.toLrc(shareLines),
        )
        publishButton.isEnabled = false
        shareStatus.setText(R.string.share_working)
        lifecycleScope.launch {
            val error = withContext(Dispatchers.Default) { runCatching { LrcLibClient().publish(upload) }.exceptionOrNull() }
            if (error == null) {
                Toast.makeText(this@SyncEditorActivity, R.string.share_done, Toast.LENGTH_LONG).show()
                finish()
            } else {
                shareStatus.text = getString(R.string.share_failed, error.message ?: error.javaClass.simpleName)
                publishButton.isEnabled = true
            }
        }
    }

    private fun render() {
        val n = timedLines
        progress.text = getString(R.string.sync_editor_progress, n, lines.size)
        previousLine.text = lines.getOrNull(n - 1).orEmpty()
        nextLine.text = lines.getOrNull(n) ?: getString(R.string.sync_editor_done)
        afterLine.text = lines.getOrNull(n + 1).orEmpty()
        tapButton.isEnabled = n < lines.size
        breakButton.isEnabled = n in 1 until lines.size && entries.last().text.isNotEmpty()
        breakState.visibility = if (entries.lastOrNull()?.text?.isEmpty() == true) View.VISIBLE else View.GONE
        saveButton.visibility = if (n == lines.size) View.VISIBLE else View.GONE
    }

    private fun controls() = NowPlayingTracker.state.value.controller?.transportControls

    private fun positionNow(): Long {
        val pb = NowPlayingTracker.state.value.playback ?: return 0L
        if (pb.state != PlaybackState.STATE_PLAYING) return pb.position
        return pb.position + ((SystemClock.elapsedRealtime() - pb.lastPositionUpdateTime) * pb.playbackSpeed).toLong()
    }

    private fun buildLayout(): View {
        val dp = resources.displayMetrics.density
        // [alpha] below 1 marks secondary text: a softer colour at a readable size, not faded text.
        fun text(size: Float, bold: Boolean = false, alpha: Float = 1f) = TextView(this).apply {
            textSize = if (alpha < 1f) maxOf(size, 14f) else size
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(getColor(if (alpha < 1f) R.color.content_soft else R.color.content))
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (16 * dp).toInt(), (20 * dp).toInt(), (20 * dp).toInt())
            fitsSystemWindows = true
        }
        root.addView(text(13f, alpha = 0.6f).apply { setText(R.string.sync_editor_title) })
        root.addView(text(20f, bold = true).apply { setText("$title · $artist") })

        // Step 1: the lyrics text, one line per row.
        editStep = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(14f, alpha = 0.7f).apply { setText(R.string.sync_editor_paste_hint); setPadding(0, (16 * dp).toInt(), 0, (8 * dp).toInt()) })
            textBox = EditText(context).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                gravity = Gravity.TOP or Gravity.START
                minLines = 10
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                // A card to type in, instead of a bare underline.
                setBackgroundResource(R.drawable.bg_card)
                setPadding((14 * dp).toInt(), (12 * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt())
                setTextColor(getColor(R.color.content))
                textSize = 16f
            }
            addView(textBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            // Fallback when no source found the text: paste the song's LyricsTranslate link.
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                linkBox = EditText(context).apply {
                    setHint(R.string.sync_editor_link_hint)
                    inputType = InputType.TYPE_TEXT_VARIATION_URI
                    isSingleLine = true
                }
                addView(linkBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(Button(context).apply { setText(R.string.sync_editor_link_load); setOnClickListener { loadLink() } })
            })
            addView(Button(context).primary().apply { setText(R.string.sync_editor_start); setOnClickListener { startSyncing() } })
            if (LyricsEngine.repository.hasUserLyrics(title, artist)) {
                addView(Button(context).apply { setText(R.string.sync_editor_fix); setOnClickListener { openFix() } })
                addView(Button(context).apply {
                    setText(R.string.share_button)
                    setOnClickListener { LyricsEngine.repository.userLines(title, artist)?.let(::showShare) }
                })
                addView(Button(context).textOnly(R.color.error_text).apply {
                    setText(R.string.sync_editor_delete)
                    setOnClickListener {
                        LyricsEngine.repository.deleteUserLyrics(title, artist)
                        LyricsEngine.useOwnLyrics()
                        finish()
                    }
                })
            }
        }
        root.addView(editStep, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Step 2: tap as each line starts.
        tapStep = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            progress = text(13f, alpha = 0.6f).apply { setPadding(0, (16 * dp).toInt(), 0, 0) }
            previousLine = text(16f, alpha = 0.4f).apply { setPadding(0, (24 * dp).toInt(), 0, 0) }
            addView(progress)
            addView(previousLine)
            addView(text(13f, alpha = 0.6f).apply { setText(R.string.sync_editor_tap_hint); setPadding(0, (16 * dp).toInt(), 0, 0) })
            nextLine = text(24f, bold = true)
            afterLine = text(16f, alpha = 0.5f).apply { setPadding(0, (8 * dp).toInt(), 0, 0) }
            addView(nextLine)
            addView(afterLine)
            addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
            breakState = text(14f, alpha = 0.7f).apply { setText(R.string.sync_editor_break_on); visibility = View.GONE }
            addView(breakState)
            breakButton = Button(context).apply { setText(R.string.sync_editor_break); setOnClickListener { markBreak() } }
            addView(breakButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (56 * dp).toInt()))
            tapButton = Button(context).primary().apply { setText(R.string.sync_editor_tap); textSize = 22f; setOnClickListener { tap() } }
            addView(tapButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (140 * dp).toInt()))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(Button(context).apply { setText(R.string.sync_editor_undo); setOnClickListener { undo() } }, rowCell(context, first = true))
                saveButton = Button(context).primary().apply { setText(R.string.sync_editor_save); visibility = View.GONE; setOnClickListener { save() } }
                addView(saveButton, rowCell(context, first = false))
            })
        }
        root.addView(tapStep, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Fixing single lines of already-synced lyrics.
        fixStep = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(text(14f, alpha = 0.7f).apply { setText(R.string.sync_editor_fix_hint); setPadding(0, (16 * dp).toInt(), 0, (8 * dp).toInt()) })
            fixList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            addView(ScrollView(context).apply { addView(fixList) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            fun row(vararg buttons: Pair<Int, () -> Unit>) = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                buttons.forEachIndexed { i, (label, action) ->
                    val button = Button(context).apply { setText(label); setOnClickListener { action() } }
                    if (label == R.string.sync_editor_save) button.primary()
                    addView(button, rowCell(context, first = i == 0))
                }
            }
            addView(row(
                R.string.fix_play to {
                    fixLines.getOrNull(selected)?.let { controls()?.seekTo((it.timeMs - 2_000).coerceAtLeast(0)); controls()?.play() }
                    Unit
                },
                R.string.fix_now to { moveSelected(positionNow() - REACTION_MS) },
            ))
            addView(row(
                R.string.fix_earlier to { fixLines.getOrNull(selected)?.let { moveSelected(it.timeMs - 250) }; Unit },
                R.string.fix_later to { fixLines.getOrNull(selected)?.let { moveSelected(it.timeMs + 250) }; Unit },
                R.string.sync_editor_save to { saveFix() },
            ))
        }
        root.addView(fixStep, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Sharing the synced lyrics with everyone through LRCLIB (only when the user taps Publish).
        shareStep = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(text(18f, bold = true).apply { setText(R.string.share_title); setPadding(0, (16 * dp).toInt(), 0, 0) })
            addView(text(14f, alpha = 0.7f).apply { setText(R.string.share_explain); setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt()) })
            fun field(hint: Int) = EditText(context).apply { setHint(hint); isSingleLine = true; textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
            shareTitle = field(R.string.share_track)
            shareArtist = field(R.string.share_artist)
            shareAlbum = field(R.string.share_album)
            addView(shareTitle)
            addView(shareArtist)
            addView(shareAlbum)
            shareStatus = text(14f, alpha = 0.8f).apply { setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt()) }
            addView(shareStatus)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(Button(context).apply { setText(R.string.share_skip); setOnClickListener { finish() } }, rowCell(context, first = true))
                publishButton = Button(context).primary().apply { setText(R.string.share_publish); setOnClickListener { publish() } }
                addView(publishButton, rowCell(context, first = false))
            })
        }
        root.addView(shareStep, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        return ScrollView(this).apply { isFillViewport = true; addView(root) }
    }

    private companion object {
        const val REACTION_MS = 200L
    }
}
