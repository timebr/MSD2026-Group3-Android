package com.example.oweowe

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.oweowe.ui.components.decodeDownscaled
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImageDecodeTest {

    @Test
    fun decodeDownscaled_readsAFileUri() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "decode-test.png")
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val decoded = decodeDownscaled(context, Uri.fromFile(file))

        assertNotNull(decoded)
        file.delete()
    }

    @Test
    fun decodeDownscaled_returnsNullForAnUnreadableUri() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val missing = File(context.cacheDir, "does-not-exist.jpg")

        assertNull(decodeDownscaled(context, Uri.fromFile(missing)))
    }
}
