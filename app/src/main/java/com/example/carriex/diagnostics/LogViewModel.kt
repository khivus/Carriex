package com.example.carriex.diagnostics

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import com.example.carriex.R
import java.util.concurrent.Executors

class LogViewModel(application: Application) : AndroidViewModel(application) {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    var onChanged: (() -> Unit)? = null
    var events: List<String> = emptyList(); private set
    var saved = false; private set
    var busy = false; private set
    var notice: Int? = null; private set
    val enabled get() = AppLog.logger?.enabled ?: true
    val storageFailure get() = AppLog.logger?.failure
    private var refreshing = false
    private var pendingHistory: Boolean? = null

    fun enabled(value: Boolean) {
        com.example.carriex.notifications.NotificationPolling.preferences(getApplication())
            .edit().putBoolean(AppDiagnostics.ENABLED,value).apply()
        onChanged?.invoke()
    }
    fun refresh(history: Boolean = saved) {
        if(busy) return
        if(refreshing) { pendingHistory = history; return }
        saved = history; refreshing = true
        worker.execute {
            val lines = if(history) AppLog.logger?.snapshot().orEmpty().lineSequence().filter(String::isNotBlank).toList()
                else AppLog.logger?.live().orEmpty()
            main.post {
                refreshing = false; events = lines; onChanged?.invoke()
                pendingHistory?.let { next -> pendingHistory = null; if(next != saved) refresh(next) }
            }
        }
    }
    fun clear() = work(R.string.ui_logs_cleared) {
        AppLog.logger?.clear()
    }
    fun copy() = work(R.string.ui_logs_copied) {
        val application = getApplication<Application>()
        val text = AppDiagnostics.report(application,false)
        main.post { application.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(application.getString(R.string.ui_logs_title),text)) }
        AppLog.event("LOG","COPY_SUMMARY")
    }
    /** Rebuild from the persistent journal after the picker returns, including recreation. */
    fun export(uri: Uri) = work(R.string.ui_logs_exported) {
        val application = getApplication<Application>()
        AppLog.event("LOG","EXPORT_REQUESTED")
        val report = AppDiagnostics.report(application,true)
        requireNotNull(application.contentResolver.openOutputStream(uri,"wt")).bufferedWriter(Charsets.UTF_8).use { it.write(report) }
        AppLog.event("LOG","EXPORTED")
    }
    fun canceled() { notice = R.string.ui_logs_export_canceled; onChanged?.invoke() }
    fun exportFailed(error: Throwable) {
        AppLog.failure("LOG","PICKER",error); notice = R.string.ui_logs_operation_failed; onChanged?.invoke()
    }
    private fun work(success: Int, action: () -> Unit) {
        if(busy) return
        busy = true; notice = null; onChanged?.invoke()
        worker.execute {
            val result = runCatching(action)
            result.exceptionOrNull()?.let { AppLog.failure("LOG","OPERATION",it) }
            main.post { busy = false; notice = if(result.isSuccess) success else R.string.ui_logs_operation_failed; refresh(); onChanged?.invoke() }
        }
    }
    override fun onCleared() { onChanged = null; worker.shutdownNow() }
}
