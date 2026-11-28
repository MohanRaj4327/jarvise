package com.jarvisassistant.data.actions

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileOutputStream

/**
 * Captures an Android screen snapshot only after explicit MediaProjection system consent.
 */
class AndroidScreenshotManager(context: Context) {

    private val appContext = context.applicationContext
    private val projectionManager =
        appContext.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

    @Volatile
    private var consentResultCode: Int? = null
    @Volatile
    private var consentDataIntent: Intent? = null

    fun createConsentIntent(): Intent = projectionManager.createScreenCaptureIntent()

    fun storeConsentResult(resultCode: Int, data: Intent?) {
        if (resultCode == Activity.RESULT_OK && data != null) {
            consentResultCode = resultCode
            consentDataIntent = data
        }
    }

    fun hasConsent(): Boolean = consentResultCode == Activity.RESULT_OK && consentDataIntent != null

    fun captureToFile(onComplete: (Result<File>) -> Unit) {
        val code = consentResultCode
        val data = consentDataIntent
        if (code != Activity.RESULT_OK || data == null) {
            onComplete(Result.failure(IllegalStateException("MediaProjection consent not granted.")))
            return
        }

        val metrics = appContext.resources.displayMetrics
        val width = metrics.widthPixels.coerceAtLeast(1)
        val height = metrics.heightPixels.coerceAtLeast(1)
        val density = metrics.densityDpi

        runCatching {
            val projection: MediaProjection = projectionManager.getMediaProjection(code, data)
                ?: throw IllegalStateException("Unable to obtain MediaProjection session.")
            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            val display = projection.createVirtualDisplay(
                "JarvisCapture",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                Handler(Looper.getMainLooper()),
            )
            reader.setOnImageAvailableListener({ r ->
                val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * width
                    val rawBmp = Bitmap.createBitmap(
                        width + rowPadding / pixelStride,
                        height,
                        Bitmap.Config.ARGB_8888,
                    )
                    rawBmp.copyPixelsFromBuffer(buffer)
                    val cropped = Bitmap.createBitmap(rawBmp, 0, 0, width, height)
                    val outDir = File(appContext.filesDir, "screenshots").apply { mkdirs() }
                    val outFile = File(outDir, "jarvis-screen-${System.currentTimeMillis()}.png")
                    FileOutputStream(outFile).use { fos ->
                        cropped.compress(Bitmap.CompressFormat.PNG, 95, fos)
                    }
                    rawBmp.recycle()
                    cropped.recycle()
                    onComplete(Result.success(outFile))
                } finally {
                    image.close()
                    display?.release()
                    reader.close()
                    projection.stop()
                    // Clear one-time token so future captures respect Android 14+ re-consent rules.
                    consentResultCode = null
                    consentDataIntent = null
                }
            }, Handler(Looper.getMainLooper()))
        }.onFailure { err ->
            onComplete(Result.failure(err))
        }
    }
}
