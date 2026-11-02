package com.example.carriex.updates

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.*
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.example.carriex.R

/** IgnorantShuffle's bounded Markdown model, rendered using Carriex's native Views. */
class ReleaseNotesView(context: Context, notes: String) : LinearLayout(context) {
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun themeColor(attribute: Int) = android.util.TypedValue().also {
        context.theme.resolveAttribute(attribute, it, true)
    }.data

    private fun text(value: String, size: Float = 16f, heading: Boolean = false) = TextView(context).apply {
        textSize = size
        setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
        val styled = SpannableStringBuilder()
        ReleaseMarkdown.spans(value).forEach { span ->
            val start = styled.length
            styled.append(span.text)
            fun mark(style: Any) = styled.setSpan(style, start, styled.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if(span.bold) mark(StyleSpan(Typeface.BOLD))
            if(span.italic) mark(StyleSpan(Typeface.ITALIC))
            if(span.code) {
                mark(TypefaceSpan("monospace"))
                mark(BackgroundColorSpan(themeColor(com.google.android.material.R.attr.colorSurfaceContainerHigh)))
            }
            span.url?.let { url -> mark(object : URLSpan(url) {
                override fun onClick(widget: View) {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                }
            }) }
        }
        text = styled
        setTextIsSelectable(true)
        if(styled.getSpans(0, styled.length, URLSpan::class.java).isNotEmpty()) movementMethod = LinkMovementMethod.getInstance()
        setLinkTextColor(themeColor(androidx.appcompat.R.attr.colorPrimary))
        if(heading) { setTypeface(typeface, Typeface.BOLD); ViewCompat.setAccessibilityHeading(this, true) }
        setPadding(0, dp(4), 0, dp(4))
    }

    init {
        orientation = VERTICAL
        ReleaseMarkdown.blocks(notes).forEach { block -> when(block) {
            is MarkdownBlock.Line -> addView(text(block.text, when(block.heading) { 1 -> 24f; 2 -> 20f; in 3..6 -> 18f; else -> 16f }, block.heading > 0).apply {
                if(block.quote) {
                    setPadding(dp(16), dp(6), dp(8), dp(6))
                    setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
                }
            })
            is MarkdownBlock.Code -> addView(HorizontalScrollView(context).apply {
                addView(TextView(context).apply {
                    text = block.text; textSize = 14f; typeface = Typeface.MONOSPACE; setTextIsSelectable(true)
                    setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
                    setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurfaceContainerHigh))
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                })
            })
            is MarkdownBlock.Table -> addView(HorizontalScrollView(context).apply {
                addView(LinearLayout(context).apply {
                    orientation = VERTICAL
                    block.rows.forEachIndexed { index, cells ->
                        addView(LinearLayout(context).apply {
                            cells.forEach { cell -> addView(text(cell, 14f, index == 0).apply {
                                setPadding(dp(8), dp(8), dp(8), dp(8))
                            }, LayoutParams(dp(180), -2)) }
                        })
                        addView(divider())
                    }
                })
            })
            MarkdownBlock.Divider -> addView(divider())
            MarkdownBlock.Truncated -> addView(text(context.getString(R.string.ui_update_notes_truncated), 14f))
        } }
    }

    private fun divider() = View(context).apply {
        setBackgroundColor(themeColor(com.google.android.material.R.attr.colorOutlineVariant))
        layoutParams = LayoutParams(-1, dp(1)).apply { topMargin = dp(8); bottomMargin = dp(8) }
    }
}
