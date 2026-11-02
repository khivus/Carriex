package com.example.carriex.diagnostics

import android.content.Context
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.navigation.fragment.NavHostFragment
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.carriex.R
import com.example.carriex.app.MainActivity
import com.example.carriex.ui.chat.ChatScreen
import com.example.carriex.ui.chat.SetupProgress
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LogsAndroidTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val prefs get() = context.getSharedPreferences("chat_settings",Context.MODE_PRIVATE)
    private lateinit var saved: Map<String,*>
    private lateinit var lock: Map<String,*>
    private fun views(view: View): List<View> = listOf(view) + if(view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
    private fun open(activity: MainActivity) = activity.supportFragmentManager.fragments.filterIsInstance<NavHostFragment>().first()
        .childFragmentManager.fragments.filterIsInstance<ChatScreen>().first().showLogs()
    private fun click(activity: MainActivity,id: Int) = views(activity.window.decorView).filterIsInstance<MaterialButton>()
        .single { it.text.toString() == activity.getString(id) }.performClick()
    private fun await(message: String, condition: () -> Boolean) {
        val end = System.nanoTime()+15_000_000_000L
        while(!condition()) { assertTrue(message,System.nanoTime()<end); Thread.sleep(40) }
    }
    @Before fun prepare() {
        saved = prefs.all; lock = context.getSharedPreferences("app_lock",Context.MODE_PRIVATE).all
        context.getSharedPreferences("app_lock",Context.MODE_PRIVATE).edit().clear().commit()
        prefs.edit().putInt(SetupProgress.KEY,SetupProgress.REVISION).putBoolean("startup_suggestion_seen",true)
            .putBoolean("update_automatic",false).putBoolean("notifications_enabled",false).remove("auto_connect_server")
            .remove(AppDiagnostics.ENABLED).commit()
        AppLog.logger!!.enable(true)
        AppLog.event("MESSAGE","RETRY_TEST","retry_ms" to 30_000)
        AppLog.failure("APP","TEST_ERROR",IllegalStateException("SECRET_CHAT_BODY SECRET_TOKEN"))
    }
    @After fun restore() {
        fun restore(name: String,values: Map<String,*>) {
            val editor = context.getSharedPreferences(name,Context.MODE_PRIVATE).edit().clear()
            values.forEach { (key,value) -> when(value) {
                is String -> editor.putString(key,value)
                is Boolean -> editor.putBoolean(key,value)
                is Int -> editor.putInt(key,value)
                is Long -> editor.putLong(key,value)
                is Float -> editor.putFloat(key,value)
                is Set<*> -> editor.putStringSet(key,value.filterIsInstance<String>().toSet())
            } }
            editor.commit()
        }
        restore("chat_settings",saved); restore("app_lock",lock)
    }

    @Test fun enabledByDefaultCanBeDisabledAndHistoryAndCopyRemainAvailable() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                open(activity)
                val toggle = views(activity.window.decorView).filterIsInstance<MaterialSwitch>().single()
                assertTrue(toggle.isChecked); toggle.isChecked = false
            }
            AppLog.event("APP","DISABLED_TEST_EVENT")
            assertFalse(AppLog.logger!!.snapshot().contains("DISABLED_TEST_EVENT"))
            scenario.onActivity { activity ->
                val toggle = views(activity.window.decorView).filterIsInstance<MaterialSwitch>().single()
                toggle.isChecked = true
                assertTrue(click(activity,R.string.ui_logs_history))
            }
            scenario.recreate()
            instrumentation.waitForIdleSync()
            val screenshot = instrumentation.uiAutomation.takeScreenshot()
            java.io.File(context.getExternalFilesDir(null),"logs-screen.png").outputStream().use {
                screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
            }
            scenario.onActivity { activity ->
                assertTrue(views(activity.window.decorView).filterIsInstance<MaterialSwitch>().single().isChecked)
                assertTrue(click(activity,R.string.ui_logs_copy))
            }
            await("Summary copied") {
                context.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.contains("Carriex diagnostics v1") == true
            }
            val summary = context.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
            assertFalse(summary.contains("SECRET_CHAT_BODY")); assertFalse(summary.contains("SECRET_TOKEN"))
        }
    }

    private fun nodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> = listOf(root) +
        (0 until root.childCount).flatMap { root.getChild(it)?.let(::nodes).orEmpty() }

    @Test fun fullLogExportsThroughAndroidSaveAsWithLogExtension() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> open(activity); assertTrue(click(activity,R.string.ui_logs_export)) }
            val automation = instrumentation.uiAutomation
            await("Android Save As picker") { automation.rootInActiveWindow?.packageName?.toString()?.contains("documentsui") == true }
            var filename: String? = null
            var save: AccessibilityNodeInfo? = null
            await("Save action and .log name") {
                val tree = automation.rootInActiveWindow?.let(::nodes).orEmpty()
                filename = tree.firstNotNullOfOrNull { Regex("Carriex-[0-9_-]+\\.log").find(it.text?.toString().orEmpty())?.value }
                save = tree.firstOrNull { it.isEnabled && (it.text?.toString()?.equals("Save",true) == true || it.text?.toString() == "Сохранить") }
                filename != null && save != null
            }
            var button = save!!
            while(!button.isClickable && button.parent != null) button = button.parent
            assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await("Full log export completed") {
                var done = false
                scenario.onActivity { activity -> done = views(activity.window.decorView).filterIsInstance<TextView>().any { it.text.toString() == activity.getString(R.string.ui_logs_exported) } }
                done
            }
            assertTrue(filename!!.matches(Regex("Carriex-[0-9_-]+\\.log")))
            val descriptor = automation.executeShellCommand("cat /sdcard/Download/$filename")
            val report = ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use { it.readText() }
            assertTrue(report.contains("Carriex diagnostics v1")); assertTrue(report.contains("MESSAGE RETRY_TEST"))
            assertFalse(report.contains("SECRET_CHAT_BODY")); assertFalse(report.contains("SECRET_TOKEN"))
        }
    }
}
