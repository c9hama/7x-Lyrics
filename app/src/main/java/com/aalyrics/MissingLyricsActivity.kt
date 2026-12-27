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
            setPadding((16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt(), (24 * dp).toInt())
            fitsSystemWindows = true
        }
        root.addView(TextView(this).apply {
            setText(R.string.missing_title)
            textSize = 22f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(getColor(R.color.content))
            setPadding((4 * dp).toInt(), 0, 0, 0)
        })
        root.addView(TextView(this).soft().apply { setText(R.string.missing_hint); textSize = 14f; setPadding((4 * dp).toInt(), (6 * dp).toInt(), 0, (12 * dp).toInt()) })
        // One card holding the rows, separated by hairlines.
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding((16 * dp).toInt(), (6 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt())
            showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
            dividerDrawable = getDrawable(R.drawable.divider)
        }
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
            list.addView(TextView(this).soft().apply { setText(R.string.missing_empty); textSize = 15f; setPadding(0, (12 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt()) })
            return
        }
        for (e in entries) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
            }
            val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            text.addView(TextView(this).apply {
                this.text = e.title
                textSize = 16f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(getColor(R.color.content))
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            })
            val kind = getString(if (e.hasText) R.string.missing_row_text else R.string.missing_row_none)
            text.addView(TextView(this).soft().apply {
                this.text = listOf(e.artist, getString(R.string.missing_plays, e.plays), kind).filter { it.isNotBlank() }.joinToString(" · ")
                textSize = 14f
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
