package com.example.carriex.auth

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.journeyapps.barcodescanner.BarcodeEncoder
import org.junit.Assert.*
import org.junit.Test

class ContactShareTest {
    @Test fun sharedPngScansToTheCaptionId() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "0123456789abcdef".repeat(4)
        val qr = BarcodeEncoder().encodeBitmap(ContactQr.encode(id), BarcodeFormat.QR_CODE, 640, 640)
        val share = contactShareIntent(context, id, qr)
        assertEquals(Intent.ACTION_SEND, share.action)
        assertEquals("image/png", share.type)
        assertEquals(id, share.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, share.flags)
        val uri = share.clipData!!.getItemAt(0).uri!!
        assertEquals("content", uri.scheme)
        assertEquals(uri, share.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))
        val bitmap = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it)!! }
        val pixels = IntArray(640 * 640)
        bitmap.getPixels(pixels, 0, 640, 0, 0, 640, 640)
        val source = RGBLuminanceSource(640, 640, pixels)
        val decoded = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)))
        assertEquals(id, ContactQr.parse(decoded.text))
    }
}
