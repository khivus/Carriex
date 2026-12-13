package com.example.carriex.auth

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import java.io.File

internal fun contactShareIntent(context: Context, id: String, bitmap: Bitmap): Intent {
    val directory = File(context.cacheDir, "contact-qr")
    check(directory.mkdirs() || directory.isDirectory)
    val image = File(directory, "Carriex-ID.png")
    // Replace atomically so a recipient never reads a partially written PNG.
    val temp = File.createTempFile("qr-", ".tmp", directory)
    try {
        temp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        check(temp.renameTo(image))
    } finally {
        temp.delete()
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", image)
    return Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_TEXT, id)
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newUri(context.contentResolver, "Carriex ID", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
