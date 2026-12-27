package com.aalyrics

import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

// Looks shared by the screens that build their views in code. The defaults come from the theme
// (a quiet button, primary text); these mark the exceptions.

/** The one main action of a screen or step: amber. */
internal fun Button.primary() = apply {
    setBackgroundResource(R.drawable.btn_primary)
    setTextColor(context.getColor(R.color.on_accent))
}

/** A minor or risky action: no fill, just coloured text. */
internal fun Button.textOnly(colorRes: Int = R.color.accent_text) = apply {
    setBackgroundResource(R.drawable.btn_text)
    setTextColor(context.getColor(colorRes))
}

/** Explanations and secondary details: a softer colour that still reads clearly, not faded text. */
internal fun TextView.soft() = apply { setTextColor(context.getColor(R.color.content_soft)) }

/** Layout for buttons sharing a row: equal widths with a gap between them. */
internal fun rowCell(context: android.content.Context, first: Boolean) =
    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
        if (!first) marginStart = (8 * context.resources.displayMetrics.density).toInt()
    }
