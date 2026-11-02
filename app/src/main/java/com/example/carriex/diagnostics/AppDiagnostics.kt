package com.example.carriex.diagnostics

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.PowerManager
import com.example.carriex.BuildConfig
import com.example.carriex.notifications.NotificationAccess
import com.example.carriex.notifications.NotificationPolling
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import okio.ByteString.Companion.decodeBase64

object AppDiagnostics {
    const val ENABLED = "diagnostic_logging"
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    fun initialize(context: Context) {
        if(AppLog.logger != null) return
        val prefs = NotificationPolling.preferences(context)
        val secret = context.getSharedPreferences("diagnostic_privacy", Context.MODE_PRIVATE)
        val encoded = secret.getString("reference_salt", null)
        val salt = encoded?.let { runCatching { it.decodeBase64()?.toByteArray() }.getOrNull() }
            ?.takeIf { it.size == 32 } ?: ByteArray(32).also {
                java.security.SecureRandom().nextBytes(it)
                secret.edit().putString("reference_salt", okio.ByteString.of(*it).base64()).commit()
            }
        val logger = DiagnosticLogger(File(context.filesDir,"diagnostics"),prefs.getBoolean(ENABLED,true))
        AppLog.configure(logger,salt)
        listener = SharedPreferences.OnSharedPreferenceChangeListener { settings,key -> if(key == ENABLED) {
            logger.enable(settings.getBoolean(ENABLED,true))
            AppLog.event("APP","LOGGING_ENABLED","enabled" to logger.enabled)
        } }.also { prefs.registerOnSharedPreferenceChangeListener(it) }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread,error ->
            try { logger.failure("APP","UNCAUGHT",error,listOf("thread_id" to thread.id),immediate=true) }
            catch(_: Throwable) { /* Preserve Android's normal crash handling. */ }
            finally {
                if(previous != null) previous.uncaughtException(thread,error)
                else { android.os.Process.killProcess(android.os.Process.myPid()); kotlin.system.exitProcess(10) }
            }
        }
        AppLog.event("APP","START","version" to "v${BuildConfig.VERSION_NAME}","code" to BuildConfig.VERSION_CODE)
    }

    fun filename(now: Date = Date()): String = "Carriex-${SimpleDateFormat("yyyy-MM-dd_HH-mm-ss",Locale.ROOT).format(now)}.log"

    fun report(context: Context, full: Boolean): String {
        val logger = AppLog.logger
        val prefs = NotificationPolling.preferences(context)
        val events = if(full) logger?.snapshot().orEmpty()
            else logger?.live()?.takeLast(40)?.joinToString("\n").orEmpty()
        fun scalar(value: String) = value.replace(Regex("[\\r\\n\\p{Cntrl}]")," ").take(100)
        return buildString {
            appendLine("Carriex diagnostics v1")
            appendLine("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}); ${BuildConfig.BUILD_TYPE}")
            appendLine("Android: SDK ${Build.VERSION.SDK_INT}; ${scalar(Build.VERSION.RELEASE)}")
            appendLine("Device: ${scalar(Build.MANUFACTURER)} ${scalar(Build.MODEL)}")
            appendLine("Language: ${scalar(context.resources.configuration.locales.toLanguageTags())}")
            appendLine("Logging enabled: ${logger?.enabled ?: prefs.getBoolean(ENABLED,true)}")
            appendLine("Notification access: ${NotificationAccess.allowed(context)}; battery exemption: ${context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)}")
            appendLine("Background checks: ${NotificationPolling.enabled(context)}; interval_ms: ${NotificationPolling.interval(context)}")
            appendLine("Notification servers selected: ${runCatching { NotificationPolling.servers(context).size }.getOrDefault(-1)}")
            appendLine("Log storage error: ${logger?.failure ?: "none"}; dropped events: ${logger?.droppedCount ?: 0}")
            appendLine("Times are UTC. Server/message references are anonymized per installation.")
            appendLine("Message contents, credentials, keys, contact names and raw addresses are excluded.")
            appendLine()
            append(events)
        }
    }
}
