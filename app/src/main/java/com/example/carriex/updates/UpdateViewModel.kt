package com.example.carriex.updates

import com.example.carriex.diagnostics.AppLog
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import com.example.carriex.BuildConfig
import com.example.carriex.R
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Public GitHub releases only. No account token or private-repository credential is shipped. */
class UpdateViewModel(application: Application) : AndroidViewModel(application) {
    private val worker = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = application.getSharedPreferences("chat_settings", Context.MODE_PRIVATE)
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).callTimeout(180, TimeUnit.SECONDS).build()
    @Volatile private var generation = 0
    var onChanged: (() -> Unit)? = null
    var release: ReleaseInfo? = null; private set
    var downloaded: File? = null; private set
    var checking = false; private set
    var downloading = false; private set
    var progress = 0; private set
    var error: String? = null; private set
    var checked = false; private set
    var visible = false; private set
    val automatic get() = prefs.getBoolean("update_automatic", true)
    val previews get() = prefs.getBoolean("update_previews", false)
    val screenState get() = UpdateScreenState(release, checking, downloading, progress, error, checked, downloaded != null, automatic, previews)
    val providerAuthority get() = "${BuildConfig.APPLICATION_ID}.updates"
    val releasesUrl get() = "https://github.com/${BuildConfig.UPDATE_REPOSITORY}/releases"

    fun check(manual: Boolean = false) {
        if(manual) open()
        if(checking || downloading || (!manual && (downloaded != null ||
                !UpdateSchedule.due(automatic, prefs.getLong("update_last_attempt", 0), System.currentTimeMillis())))) return
        prefs.edit().putLong("update_last_attempt", System.currentTimeMillis()).apply()
        val token = ++generation
        val allowPreviews = previews
        AppLog.event("UPDATE","CHECK","manual" to manual,"preview" to allowPreviews)
        checking = true; error = null; onChanged?.invoke()
        worker.execute {
            val result = runCatching {
                var newest: ReleaseInfo? = null
                for(page in 1..10) {
                    ensureActive(token)
                    val entries = client.newCall(Request.Builder().url("https://api.github.com/repos/${BuildConfig.UPDATE_REPOSITORY}/releases?per_page=100&page=$page")
                        .header("Accept", "application/vnd.github+json").header("X-GitHub-Api-Version", "2026-03-10")
                        .header("User-Agent", "Carriex/${BuildConfig.VERSION_NAME}").build()).execute().use { response ->
                        if(response.code == 404 && page == 1) return@use JSONArray()
                        check(response.isSuccessful) { getApplication<Application>().getString(R.string.ui_update_check_failed, response.code) }
                        check(response.body?.source()?.request(1_000_001) != true) { getApplication<Application>().getString(R.string.ui_update_response_large) }
                        JSONArray(response.body!!.string())
                    }
                    for(index in 0 until entries.length()) {
                        val candidate = ReleaseInfo.parse(entries.getJSONObject(index), BuildConfig.UPDATE_REPOSITORY, Build.SUPPORTED_ABIS.toList(), allowPreviews)
                        if(candidate != null && ReleaseInfo.newer(candidate.tag, BuildConfig.VERSION_NAME) &&
                            (newest == null || ReleaseInfo.newer(candidate.tag, newest.tag))) newest = candidate
                    }
                    if(entries.length() < 100) break
                    check(page < 10) { getApplication<Application>().getString(R.string.ui_update_scan_limit) }
                }
                newest
            }
            handler.post {
                if(token != generation) return@post
                checking = false; checked = true
                result.exceptionOrNull()?.let { AppLog.failure("UPDATE","CHECK",it) }
                AppLog.event("UPDATE","CHECK_RESULT","outcome" to if(result.isSuccess) "COMPLETE" else "ERROR","count" to if(result.getOrNull() == null) 0 else 1)
                if(result.isSuccess) {
                    val next = result.getOrNull()
                    if(next != release) { downloaded?.delete(); downloaded = null }
                    release = next
                    if(next != null && (manual || prefs.getString("skipped_update", null) != next.tag)) visible = true
                } else error = result.exceptionOrNull()?.message
                onChanged?.invoke()
            }
        }
    }

    fun dismiss(skip: Boolean) {
        if(skip) prefs.edit().putString("skipped_update", release?.tag).apply()
        visible = false; onChanged?.invoke()
    }

    fun open() { visible = true; onChanged?.invoke() }

    fun preferences(automatic: Boolean, previews: Boolean) {
        if(checking || downloading) return
        prefs.edit().putBoolean("update_automatic", automatic).putBoolean("update_previews", previews).apply()
        if(!previews && release?.preview == true) { release = null; downloaded?.delete(); downloaded = null; checked = false }
        onChanged?.invoke()
    }

    fun cancel() {
        AppLog.event("UPDATE","CANCEL")
        ++generation; client.dispatcher.cancelAll()
        checking = false; downloading = false; error = null; progress = 0
        onChanged?.invoke()
    }

    private fun ensureActive(token: Int) {
        if(token != generation || Thread.currentThread().isInterrupted) throw java.io.IOException("Canceled")
    }

    fun download() {
        val update = release ?: return
        if(downloading || checking) return
        val token = ++generation
        AppLog.event("UPDATE","DOWNLOAD")
        downloading = true; error = null; progress = 0; onChanged?.invoke()
        worker.execute {
            val folder = File(getApplication<Application>().cacheDir, "updates").apply { mkdirs() }
            val id = java.util.UUID.randomUUID().toString()
            val partial = File(folder, "$id.part")
            val destination = File(folder, "$id.apk")
            val result = runCatching {
                ensureActive(token)
                client.newCall(Request.Builder().url(update.downloadUrl).build()).execute().use { response ->
                    check(response.isSuccessful) { getApplication<Application>().getString(R.string.ui_update_download_failed, response.code) }
                    response.body!!.byteStream().use { source -> partial.outputStream().use { output ->
                        val digest = MessageDigest.getInstance("SHA-256")
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        var lastProgress = -1
                        while(true) {
                            ensureActive(token)
                            val read = source.read(buffer)
                            if(read == -1) break
                            total += read
                            check(total <= update.size && total <= 300_000_000) { getApplication<Application>().getString(R.string.ui_update_size_mismatch) }
                            output.write(buffer, 0, read); digest.update(buffer, 0, read)
                            val value = (total * 100 / update.size).toInt()
                            if(value != lastProgress) { lastProgress = value; handler.post { if(token == generation) { progress = value; onChanged?.invoke() } } }
                        }
                        check(total == update.size) { getApplication<Application>().getString(R.string.ui_update_size_mismatch) }
                        val hash = digest.digest().joinToString("") { "%02x".format(it) }
                        check(update.sha256 == null || hash.equals(update.sha256, true)) { getApplication<Application>().getString(R.string.ui_update_hash_mismatch) }
                    } }
                }
                validatePackage(partial)
                ensureActive(token)
                check(partial.renameTo(destination)) { getApplication<Application>().getString(R.string.ui_update_download_unavailable) }
                destination
            }
            if(result.isFailure) partial.delete()
            handler.post {
                if(token != generation) { result.getOrNull()?.delete(); return@post }
                result.exceptionOrNull()?.let { AppLog.failure("UPDATE","DOWNLOAD",it) }
                AppLog.event("UPDATE","DOWNLOAD_RESULT","outcome" to if(result.isSuccess) "VERIFIED" else "ERROR")
                downloading = false; downloaded = result.getOrNull(); error = result.exceptionOrNull()?.message; onChanged?.invoke()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun validatePackage(file: File) {
        val app = getApplication<Application>()
        val pm = app.packageManager
        val flags = if(Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(file.path, flags)
        val installed = pm.getPackageInfo(app.packageName, flags)
        val newer = archive != null && (if(Build.VERSION.SDK_INT >= 28) archive.longVersionCode > installed.longVersionCode else archive.versionCode > installed.versionCode)
        check(archive?.packageName == app.packageName && newer && (archive.applicationInfo?.minSdkVersion ?: Int.MAX_VALUE) <= Build.VERSION.SDK_INT) {
            app.getString(R.string.ui_update_wrong_package)
        }
        fun signatures(info: android.content.pm.PackageInfo) = (if(Build.VERSION.SDK_INT >= 28)
            info.signingInfo?.apkContentsSigners else info.signatures).orEmpty().map { it.toCharsString() }.toSet()
        check(signatures(installed).isNotEmpty() && signatures(archive!!) == signatures(installed)) { app.getString(R.string.ui_update_wrong_signature) }
    }

    override fun onCleared() { ++generation; onChanged = null; client.dispatcher.cancelAll(); worker.shutdownNow() }
}
