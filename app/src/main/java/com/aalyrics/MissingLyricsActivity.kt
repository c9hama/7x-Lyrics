package com.aalyrics

import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.aalyrics.lyrics.MissLog
import com.aalyrics.source.NowPlayingTracker

/**
 * The songs that were played without synced lyrics, most played first: what's worth syncing
 * by hand. Tapping one asks YouTube Music to play it, ready for "Sync lyrics for this song".
 */
class MissingLyricsActivity : ComponentActivity() {
    private lateinit var list: LinearLayout
    private val log by lazy { MissLog(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dp = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * dp).toInt(), (24 * dp).toInt(), (24 * dp).toInt(), (24 * dp).toInt())
            fitsSystemWindows = true
        }
        root.addView(TextView(this).apply { setText(R.string.missing_title); textSize = 20f; typeface = Typeface.DEFAULT_BOLD })
        root.addView(TextView(this).apply { setText(R.string.missing_hint); textSize = 13f; alpha = 0.6f; setPadding(0, (6 * dp).toInt(), 0, (12 * dp).toInt()) })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val dp = resources.displayMetrics.density
        list.removeAllViews()
        val entries = log.list()
        if (entries.isEmpty()) {
            list.addView(TextView(this).apply { setText(R.string.missing_empty); textSize = 15f; alpha = 0.7f })
            return
        }
        for (e in entries) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, (10 * dp).toInt(), 0, (10 * dp).toInt())
            }
            val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            text.addView(TextView(this).apply {
                this.text = e.title
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            })
            val kind = getString(if (e.hasText) R.string.missing_row_text else R.string.missing_row_none)
            text.addView(TextView(this).apply {
                this.text = listOf(e.artist, getString(R.string.missing_plays, e.plays), kind).filter { it.isNotBlank() }.joinToString(" · ")
                textSize = 13f
                alpha = 0.65f
            })
            text.setOnClickListener { play(e) }
            row.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                setText(R.string.missing_remove)
                setOnClickListener {
                    log.remove(e.title, e.artist)
                    render()
                }
            })
            list.addView(row)
        }
    }

    private fun play(entry: MissLog.Entry) {
        val controls = NowPlayingTracker.state.value.controller?.transportControls
        if (controls == null) {
            Toast.makeText(this, R.string.missing_no_player, Toast.LENGTH_LONG).show()
            return
        }
        controls.playFromSearch("${entry.title} ${entry.artist}".trim(), null)
        Toast.makeText(this, R.string.missing_playing, Toast.LENGTH_SHORT).show()
    }
}
