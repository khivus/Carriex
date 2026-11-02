package com.example.carriex.updates

import android.content.Context
import android.graphics.Bitmap
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.URLSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.carriex.R
import com.example.carriex.app.MainActivity
import com.example.carriex.ui.chat.SetupProgress
import com.google.android.material.checkbox.MaterialCheckBox
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class UpdatesScreenAndroidTest {
    private fun descendants(view: View): List<View> = listOf(view) + if(view is ViewGroup)
        (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()

    @Test fun markdownAndPinnedActionsSurviveProgressAndReadyStates() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("chat_settings", Context.MODE_PRIVATE)
        val wasAuto = prefs.getBoolean("update_automatic", true)
        val previousRevision = prefs.getInt(SetupProgress.KEY, 0)
        prefs.edit().putBoolean("update_automatic", false).putInt(SetupProgress.KEY, SetupProgress.REVISION).commit()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                var actions = 0; var skipped = false
                lateinit var screen: UpdatesScreen
                val release = ReleaseInfo("v9.0", "## Changes\n**Reliable delivery** with *retries* and `code`.\n- Keep your history\n[Details](https://example.com)\n\n| Feature | Status |\n| --- | --- |\n| Messages | Improved |\n\n```\nplain <html>\n```", "Carriex-universal.apk", "https://example.com/app.apk", 12_345_678, null)
                scenario.onActivity { activity ->
                    screen = UpdatesScreen(activity, {}, { actions++ }, { skipped = it }, {}, { _, _ -> }, {})
                    screen.render(UpdateScreenState(release = release))
                    // Retain MainActivity's system-bar/keyboard inset container.
                    val host = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
                    host.removeAllViews(); host.addView(screen, ViewGroup.LayoutParams(-1, -1))
                    val texts = descendants(screen).filterIsInstance<TextView>()
                    assertTrue(texts.any { it.text.toString() == "Changes" })
                    assertTrue(texts.any { (it.text as? Spanned)?.getSpans(0, it.text.length, StyleSpan::class.java)?.isNotEmpty() == true })
                    assertTrue(texts.any { (it.text as? Spanned)?.getSpans(0, it.text.length, URLSpan::class.java)?.singleOrNull()?.url == "https://example.com" })
                }
                instrumentation.waitForIdleSync()
                val shot = instrumentation.uiAutomation.takeScreenshot()
                File(context.getExternalFilesDir(null), "updates-screen.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
                scenario.onActivity { activity ->
                    fun control(id: Int) = descendants(screen).filterIsInstance<TextView>().single { it.text.toString() == activity.getString(id) }
                    control(R.string.ui_download_update).apply { assertTrue(isShown); assertTrue(bottom <= screen.height); performClick() }
                    assertEquals(1, actions)
                    screen.render(UpdateScreenState(release = release, downloading = true, progress = 45))
                    assertTrue(control(R.string.ui_cancel).isShown)
                    screen.render(UpdateScreenState(release = release, ready = true))
                    assertTrue(control(R.string.ui_install_update).isShown)
                    screen.render(UpdateScreenState(release = release))
                    descendants(screen).filterIsInstance<MaterialCheckBox>().single().isChecked = true
                    control(R.string.ui_update_not_now).performClick()
                    assertTrue(skipped)
                }
            }
        } finally { prefs.edit().putBoolean("update_automatic", wasAuto).putInt(SetupProgress.KEY, previousRevision).commit() }
    }
}
