package com.example.carriex.updates

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.*
import com.example.carriex.BuildConfig
import com.example.carriex.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.materialswitch.MaterialSwitch

data class UpdateScreenState(val release: ReleaseInfo? = null, val checking: Boolean = false,
    val downloading: Boolean = false, val progress: Int = 0, val error: String? = null,
    val checked: Boolean = false, val ready: Boolean = false, val automatic: Boolean = true,
    val previews: Boolean = false) {
    val busy get() = checking || downloading
}

/** Same scrollable content and pinned actions as IgnorantShuffle's update screen. */
class UpdatesScreen(context: Context, check: () -> Unit, action: () -> Unit,
    close: (Boolean) -> Unit, cancel: () -> Unit,
    preferences: (Boolean, Boolean) -> Unit, browser: () -> Unit) : LinearLayout(context) {
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun color(attribute: Int) = android.util.TypedValue().also { context.theme.resolveAttribute(attribute, it, true) }.data
    private fun label(size: Float = 16f, secondary: Boolean = false) = TextView(context).apply {
        textSize = size
        setTextColor(color(if(secondary) com.google.android.material.R.attr.colorOnSurfaceVariant else com.google.android.material.R.attr.colorOnSurface))
        setPadding(0, dp(6), 0, dp(6))
    }
    private fun button(title: Int, action: () -> Unit) = MaterialButton(context).apply {
        text = context.getString(title); isAllCaps = false; setOnClickListener { action() }
        layoutParams = LayoutParams(-1, -2)
    }
    private fun textButton(title: Int, action: () -> Unit) = button(title, action).apply {
        backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
        setTextColor(color(androidx.appcompat.R.attr.colorPrimary))
    }
    private fun outlinedButton(title: Int, action: () -> Unit) = textButton(title, action).apply {
        strokeWidth = dp(1)
        strokeColor = android.content.res.ColorStateList.valueOf(color(com.google.android.material.R.attr.colorOutline))
    }
    private val title = label(28f).apply { setTypeface(typeface, Typeface.BOLD) }
    private val version = label(21f)
    private val progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
    private val progressLabel = label(14f)
    private val errorLabel = label(14f).apply { setTextColor(color(androidx.appcompat.R.attr.colorError)) }
    private val notes = LinearLayout(context).apply { orientation = VERTICAL }
    private val automatic = MaterialSwitch(context).apply { text = context.getString(R.string.ui_update_automatic) }
    private val previews = MaterialSwitch(context).apply { text = context.getString(R.string.ui_update_previews) }
    private val checkButton = outlinedButton(R.string.ui_check_updates, check)
    private val skip = MaterialCheckBox(context).apply { text = context.getString(R.string.ui_skip_version) }
    private val primary = button(R.string.ui_download_update, action)
    private val cancelButton = outlinedButton(R.string.ui_cancel, cancel)
    val skipVersion get() = skip.isChecked
    private var renderedRelease: ReleaseInfo? = null
    private var rendering = false

    init {
        orientation = VERTICAL
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label(22f).apply { text = context.getString(R.string.ui_updates) }, LayoutParams(0, -2, 1f))
            addView(textButton(R.string.ui_close) { close(false) }, LayoutParams(-2, -2))
        })
        addView(ScrollView(context).apply {
            isFillViewport = true
            addView(LinearLayout(context).apply {
                orientation = VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(16))
                addView(label(40f).apply { text = "↑"; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
                addView(title); addView(version)
                addView(label(13f, true).apply { text = context.getString(R.string.ui_update_installed, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE) })
                addView(progressBar, LayoutParams(-1, dp(8))); addView(progressLabel); addView(errorLabel)
                addView(notes)
                addView(textButton(R.string.ui_open_releases, browser))
                addView(automatic)
                addView(label(13f, true).apply { text = context.getString(R.string.ui_update_automatic_detail) })
                addView(previews)
                addView(label(13f, true).apply { text = context.getString(R.string.ui_update_previews_detail) })
                addView(checkButton)
            })
        }, LayoutParams(-1, 0, 1f))
        addView(LinearLayout(context).apply {
            orientation = VERTICAL; setPadding(dp(14), dp(6), dp(14), dp(4))
            addView(skip); addView(primary); addView(cancelButton)
            addView(textButton(R.string.ui_update_not_now) { close(skipVersion) })
        })
        automatic.setOnCheckedChangeListener { _, value -> if(!rendering) preferences(value, previews.isChecked) }
        previews.setOnCheckedChangeListener { _, value -> if(!rendering) preferences(automatic.isChecked, value) }
    }

    fun showError(value: String) { errorLabel.text = value; errorLabel.visibility = VISIBLE }

    fun render(state: UpdateScreenState) {
        rendering = true
        try {
            title.text = context.getString(when {
                state.release != null -> R.string.ui_update_available_title
                state.checking -> R.string.ui_checking_updates
                state.checked && state.error == null -> R.string.ui_no_updates
                else -> R.string.ui_updates_detail
            })
            version.text = state.release?.let { context.getString(R.string.ui_update_version, it.tag) +
                if(it.preview) " · ${context.getString(R.string.ui_update_preview)}" else "" }.orEmpty()
            version.visibility = if(state.release == null) GONE else VISIBLE
            if(renderedRelease != state.release) {
                renderedRelease = state.release; skip.isChecked = false; notes.removeAllViews()
                state.release?.let { release ->
                    notes.addView(label(22f).apply { text = context.getString(R.string.ui_update_whats_new); setTypeface(typeface, Typeface.BOLD) })
                    notes.addView(ReleaseNotesView(context, release.notes.ifBlank { context.getString(R.string.ui_no_release_notes) }))
                    notes.addView(label(13f, true).apply {
                        text = context.getString(R.string.ui_update_asset, release.assetName, release.size / 1_000_000.0)
                    })
                }
            }
            progressBar.visibility = if(state.busy) VISIBLE else GONE
            progressBar.isIndeterminate = state.checking; progressBar.progress = state.progress
            progressLabel.visibility = if(state.downloading) VISIBLE else GONE
            progressLabel.text = context.getString(R.string.ui_downloading_update, state.progress)
            errorLabel.text = state.error; errorLabel.visibility = if(state.error == null) GONE else VISIBLE
            skip.visibility = if(state.release != null && !state.busy && !state.ready) VISIBLE else GONE
            primary.visibility = if(state.release != null && !state.busy) VISIBLE else GONE
            primary.text = context.getString(when {
                state.ready -> R.string.ui_install_update
                state.error != null -> R.string.ui_update_retry_download
                else -> R.string.ui_download_update
            })
            cancelButton.visibility = if(state.busy) VISIBLE else GONE
            automatic.isChecked = state.automatic; previews.isChecked = state.previews
            automatic.isEnabled = !state.busy; previews.isEnabled = !state.busy
            checkButton.isEnabled = !state.busy
        } finally { rendering = false }
    }
}
