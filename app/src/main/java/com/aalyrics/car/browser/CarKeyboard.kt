package com.aalyrics.car.browser

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * On-screen keyboard for the car screen (the phone's keyboard never appears there).
 * English, Arabic and Kurdish (Sorani) layouts; the globe key cycles between them.
 * Keys go to [onKey]; [onBackspace] and [onDone] for the editing keys.
 */
class CarKeyboard(context: Context) : LinearLayout(context) {
    var onKey: (String) -> Unit = {}
    var onBackspace: () -> Unit = {}
    var onDone: () -> Unit = {}

    private val layouts = listOf(
        "EN" to listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"),
        "عربي" to listOf("ضصثقفغعهخحج", "شسيبلاتنمكط", "ئءؤرىةوزظد"),
        "کوردی" to listOf("قوەرتیێۆپڕ", "اسدفگهژکلڵ", "زخجڤبنمچشعغح"),
    )
    private var layoutIndex = 0

    /** Light keys for daytime; set by the browser, which follows the car's day and night. */
    var light = false
        set(value) {
            if (field == value) return
            field = value
            setBackgroundColor(panelColor())
            build()
        }

    private fun panelColor() = if (light) Color.rgb(0xE9, 0xED, 0xF5) else Color.rgb(11, 20, 40)
    private val density = resources.displayMetrics.density

    init {
        orientation = VERTICAL
        setBackgroundColor(panelColor())
        val pad = (6 * density).toInt()
        setPadding(pad, pad, pad, pad)
        build()
    }

    private fun build() {
        removeAllViews()
        val (name, rows) = layouts[layoutIndex]
        addRow("1234567890".map { it.toString() })
        rows.forEach { addRow(it.map { c -> c.toString() }) }
        addRow(listOf("🌐 $name", ".", "/", "-", ".com", "space", "⌫", "Go"))
    }

    private fun addRow(keys: List<String>) {
        val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        for (k in keys) {
            val weight = when (k) {
                "space" -> 3f
                "Go", ".com" -> 1.5f
                "⌫" -> 1.3f
                else -> if (k.startsWith("🌐")) 1.8f else 1f
            }
            row.addView(key(k), LayoutParams(0, (40 * density).toInt(), weight).apply {
                val m = (2.5f * density).toInt()
                setMargins(m, m, m, m)
            })
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun key(label: String): View = TextView(context).apply {
        text = if (label == "space") "" else label
        textSize = if (label.length > 2) 14f else 19f
        setTextColor(if (label == "Go" || light) Color.rgb(20, 33, 61) else Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            cornerRadius = 8 * density
            setColor(
                when {
                    label == "Go" -> Color.rgb(245, 165, 36) // 7X amber
                    label.length > 1 -> if (light) Color.rgb(0xD3, 0xDA, 0xE8) else Color.rgb(42, 55, 86)
                    else -> if (light) Color.WHITE else Color.rgb(34, 48, 90)
                }
            )
        }
        setOnClickListener {
            when {
                label == "⌫" -> onBackspace()
                label == "Go" -> onDone()
                label == "space" -> onKey(" ")
                label.startsWith("🌐") -> {
                    layoutIndex = (layoutIndex + 1) % layouts.size
                    build()
                }
                else -> onKey(label)
            }
        }
    }
}
