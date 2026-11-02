package com.example.carriex.notifications

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.os.Build
import android.os.PowerManager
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
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.FixMethodOrder
import org.junit.runners.MethodSorters

@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class NotificationSetupAndroidTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val automation get() = instrumentation.uiAutomation
    private val context get() = instrumentation.targetContext
    private val prefs get() = NotificationPolling.preferences(context)
    private lateinit var saved: Map<String, *>
    private lateinit var savedLock: Map<String, *>
    private var wasGranted = false
    private var wasExempt = false

    private fun shell(command: String) {
        automation.executeShellCommand(command).use { descriptor ->
            java.io.FileInputStream(descriptor.fileDescriptor).use { it.readBytes() }
        }
    }
    private fun await(condition: () -> Boolean) {
        val end = System.nanoTime() + 12_000_000_000L
        while(!condition()) { assertTrue("Android UI did not reach expected state", System.nanoTime() < end); Thread.sleep(40) }
    }
    private fun node(vararg ids: String): AccessibilityNodeInfo? = automation.rootInActiveWindow?.let { root ->
        ids.firstNotNullOfOrNull { root.findAccessibilityNodeInfosByViewId(it).firstOrNull() }
    }
    private fun permissionButton(allow: Boolean) {
        val id = if(allow) "permission_allow_button" else "permission_deny_button"
        await { node("com.android.permissioncontroller:id/$id", "com.google.android.permissioncontroller:id/$id") != null }
        assertTrue(node("com.android.permissioncontroller:id/$id", "com.google.android.permissioncontroller:id/$id")!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }
    private fun batteryButton(allow: Boolean) {
        val id = if(allow) "android:id/button1" else "android:id/button2"
        await { node(id) != null }
        assertTrue(node(id)!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }
    private fun descendants(view: View): List<View> = listOf(view) + if(view is ViewGroup)
        (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
    private fun click(activity: MainActivity, id: Int) = descendants(activity.window.decorView).filterIsInstance<TextView>()
        .single { it.text.toString() == activity.getString(id) }.performClick()

    @Before fun prepare() {
        saved = prefs.all
        savedLock = context.getSharedPreferences("app_lock", Context.MODE_PRIVATE).all
        context.getSharedPreferences("app_lock", Context.MODE_PRIVATE).edit().clear().commit()
        wasGranted = NotificationAccess.runtimeGranted(context)
        wasExempt = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        if(Build.VERSION.SDK_INT >= 33) {
            runCatching { automation.revokeRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS) }
            shell("pm clear-permission-flags ${context.packageName} android.permission.POST_NOTIFICATIONS user-set user-fixed")
        }
        shell("cmd deviceidle whitelist -${context.packageName}")
        automation.serviceInfo = automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS }
        prefs.edit().clear().putInt("setup_active_revision", SetupProgress.REVISION).putInt("setup_step", 2)
            .putBoolean("update_automatic", false).putBoolean("startup_suggestion_seen", true).commit()
    }

    @After fun restore() {
        fun restore(name: String, values: Map<String, *>) {
            val edit = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
            values.forEach { (key, value) -> when(value) {
                is String -> edit.putString(key,value)
                is Boolean -> edit.putBoolean(key,value)
                is Int -> edit.putInt(key,value)
                is Long -> edit.putLong(key,value)
                is Float -> edit.putFloat(key,value)
                is Set<*> -> edit.putStringSet(key,value.filterIsInstance<String>().toSet())
            } }
            edit.commit()
        }
        restore("chat_settings", saved); restore("app_lock", savedLock)
        // Revoking our own newly granted permission can terminate instrumentation.
        // These dialog tests run on a disposable emulator; uninstall resets grants.
        if(Build.VERSION.SDK_INT >= 33 && wasGranted)
            automation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        shell("cmd deviceidle whitelist ${if(wasExempt) "+" else "-"}${context.packageName}")
    }

    @Test fun denyingSetupKeepsRecoveryButtonsAndDoesNotRepeatAfterRecreation() {
        org.junit.Assume.assumeTrue(Build.VERSION.SDK_INT >= 33)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            permissionButton(false)
            await { prefs.getBoolean("notification_setup_battery_offered", false) }
            batteryButton(false)
            await { automation.rootInActiveWindow?.packageName?.toString() == context.packageName }
            assertFalse(NotificationAccess.runtimeGranted(context))
            scenario.recreate()
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertEquals(context.packageName, automation.rootInActiveWindow?.packageName?.toString())
                assertTrue(prefs.getBoolean("notification_setup_permission_offered", false))
                assertTrue(prefs.getBoolean("notification_setup_battery_offered", false))
                assertTrue(descendants(activity.window.decorView).filterIsInstance<TextView>().any { it.text.toString() == activity.getString(R.string.ui_notification_permission_channels) })
                assertTrue(click(activity, R.string.ui_finish_setup))
                activity.supportFragmentManager.fragments.filterIsInstance<NavHostFragment>().first()
                    .childFragmentManager.fragments.filterIsInstance<ChatScreen>().first().showNotificationSettings()
                assertTrue(click(activity, R.string.ui_notification_permission_channels))
            }
            await { automation.rootInActiveWindow?.packageName?.toString() == "com.android.settings" }
            automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            await { automation.rootInActiveWindow?.packageName?.toString() == context.packageName }
            scenario.onActivity { activity -> assertTrue(click(activity, R.string.ui_battery_settings)) }
            batteryButton(false)
        }
    }

    @Test fun grantingSystemDialogsCompletesWithoutChangingNotificationPreferences() {
        org.junit.Assume.assumeTrue(Build.VERSION.SDK_INT >= 33)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            permissionButton(true)
            batteryButton(true)
            await { NotificationAccess.runtimeGranted(context) && context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) }
            await { automation.rootInActiveWindow?.packageName?.toString() == context.packageName }
            scenario.onActivity { activity -> assertTrue(click(activity, R.string.ui_finish_setup)) }
            assertTrue(SetupProgress.completed(prefs))
            assertTrue(NotificationPolling.enabled(context))
        }
    }
}
