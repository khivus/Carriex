package com.example.carriex.diagnostics

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import com.example.carriex.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch

/** IgnorantShuffle-style live/saved logs, search, error filtering and full export. */
class LogsScreen(context: Context, private val model: LogViewModel, export: () -> Unit, clear: () -> Unit) : LinearLayout(context) {
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun color(attr: Int) = android.util.TypedValue().also { context.theme.resolveAttribute(attr,it,true) }.data
    private fun label(size: Float = 14f) = TextView(context).apply {
        textSize = size; setTextColor(color(com.google.android.material.R.attr.colorOnSurface)); setPadding(dp(4),dp(4),dp(4),dp(4))
    }
    private fun button(title: Int, action: () -> Unit) = MaterialButton(context).apply {
        text = context.getString(title); isAllCaps = false; setOnClickListener { action() }
    }
    private fun row(vararg controls: View) = LinearLayout(context).apply {
        gravity = android.view.Gravity.CENTER_VERTICAL
        controls.forEachIndexed { index, control -> addView(control,LayoutParams(0,-2,1f).apply {
            if(index < controls.lastIndex) marginEnd = dp(6)
        }) }
    }
    private val enabled = MaterialSwitch(context).apply { text = context.getString(R.string.ui_logs_automatic) }
    private val notice = label()
    private val count = label(12f)
    private val entries = LinearLayout(context).apply { orientation = VERTICAL }
    private val search = EditText(context).apply {
        hint = context.getString(R.string.ui_logs_search); contentDescription = hint; setSingleLine(true)
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }
    private val filter = Spinner(context).apply {
        adapter = ArrayAdapter(context,android.R.layout.simple_spinner_dropdown_item,
            listOf(R.string.ui_logs_all,R.string.ui_logs_network,R.string.ui_logs_messaging,R.string.ui_logs_errors).map(context::getString))
        contentDescription = context.getString(R.string.ui_logs_filter)
    }
    private val exportButton = button(R.string.ui_logs_export,export)
    private val copyButton = button(R.string.ui_logs_copy,model::copy)
    private val clearButton = button(R.string.ui_logs_clear,clear)
    private val live = button(R.string.ui_logs_live) { model.refresh(false) }
    private val history = button(R.string.ui_logs_history) { model.refresh(true) }
    private var rendering = false
    private var signature: List<Any?>? = null

    init {
        orientation = VERTICAL
        addView(label().apply { text = context.getString(R.string.ui_logs_detail) })
        addView(enabled); addView(row(exportButton,copyButton,clearButton))
        addView(row(live,history)); addView(search); addView(filter); addView(notice); addView(count)
        addView(ScrollView(context).apply { addView(entries) },LayoutParams(-1,0,1f))
        enabled.setOnCheckedChangeListener { _,checked -> if(!rendering) model.enabled(checked) }
        search.doAfterTextChanged { renderEntries() }
        filter.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?,view: View?,position: Int,id: Long) { renderEntries() }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        render()
    }
    fun render() {
        rendering = true
        try {
            enabled.isChecked = model.enabled
            notice.text = model.storageFailure?.let { context.getString(R.string.ui_logs_storage_error,it) }
                ?: model.notice?.let(context::getString).orEmpty()
            notice.visibility = if(notice.text.isEmpty()) GONE else VISIBLE
            exportButton.isEnabled = !model.busy; copyButton.isEnabled = !model.busy; clearButton.isEnabled = !model.busy
            live.isEnabled = !model.busy; history.isEnabled = !model.busy
            listOf(live to !model.saved, history to model.saved).forEach { (control, selected) ->
                control.backgroundTintList = android.content.res.ColorStateList.valueOf(color(if(selected)
                    androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorSurfaceContainerHigh))
                control.setTextColor(color(if(selected) com.google.android.material.R.attr.colorOnPrimary
                    else com.google.android.material.R.attr.colorOnSurfaceVariant))
            }
            renderEntries()
        } finally { rendering = false }
    }
    private fun renderEntries() {
        val next = listOf(model.events,model.saved,search.text.toString(),filter.selectedItemPosition)
        if(signature == next) return
        signature = next
        val query = search.text.toString()
        val matches = model.events.asReversed().filter { line -> line.contains(query,true) && when(filter.selectedItemPosition) {
            1 -> listOf(" HTTP "," AUTH "," WS ").any(line::contains)
            2 -> listOf(" MESSAGE "," GROUP "," ACK "," POLICY ").any(line::contains)
            3 -> line.contains(" ERROR ") || line.contains(" WARN ")
            else -> true
        } }
        val shown = matches.take(200)
        count.text = context.getString(R.string.ui_logs_count,shown.size,matches.size)
        entries.removeAllViews()
        if(shown.isEmpty()) entries.addView(label().apply { text = context.getString(R.string.ui_logs_empty) })
        shown.forEach { line -> entries.addView(label(12f).apply {
            text = line; typeface = Typeface.MONOSPACE; setTextIsSelectable(true)
            setBackgroundColor(color(com.google.android.material.R.attr.colorSurfaceContainerLow))
            layoutParams = LayoutParams(-1,-2).apply { bottomMargin = dp(6) }
        }) }
    }
}
