package com.aimbuddy

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import kotlin.math.roundToInt

/**
 * Screen capture that shows nothing: a mirror created by the shell user through Shizuku, drawing
 * into an image reader owned by this app.
 *
 * The frames reach the detector exactly as the ordinary mirror's do. The difference is what the
 * phone and the app on screen see: no permission dialog, no recording chip, and no call to the
 * "a screen recording is running" API that Android 14 added. The flip side is that Shizuku must
 * stay connected; [isHealthy] asks the binder, and the assist watches it.
 */
class HiddenCaptureSession(private val densityDpi: Int) : ScreenCapture {

    private val thread = HandlerThread("aimring-hidden-capture").also { it.start() }
    private val handler = Handler(thread.looper)
    private var reader: ImageReader? = null
    private var stopped = false
    private var dumped = false

    override var imageSize: Pair<Int, Int> = 0 to 0
        private set

    override fun start(displayWidth: Int, displayHeight: Int): Pair<Int, Int> {
        val (width, height) = captureSize(displayWidth, displayHeight)
        val newReader = createReader(width, height)
        val error = ShellDisplay.startMirror(newReader.surface, width, height)
        if (error != null) {
            closeReader(newReader)
            throw IllegalStateException("the hidden capture did not start ($error)")
        }
        stopped = false
        reader = newReader
        imageSize = width to height
        Log.i(TAG, "Hidden capture at ${width}x$height")
        return imageSize
    }

    override fun resize(displayWidth: Int, displayHeight: Int): Pair<Int, Int> {
        if (stopped) {
            return imageSize
        }
        // The shell side holds the display, so a new size means a new display rather than a resize.
        ShellDisplay.stopMirror()
        closeReader(reader)
        reader = null
        return start(displayWidth, displayHeight)
    }

    /** True while the mirror is up and the shell process that owns it is still reachable. */
    fun isHealthy(): Boolean = !stopped && reader != null && ShellDisplay.isAlive()

    /**
     * Brings the mirror back after the shell process was restarted or the display was lost.
     * Throws when it cannot, so the caller can decide what to do instead.
     */
    fun restart(displayWidth: Int, displayHeight: Int): Pair<Int, Int> {
        val wasStopped = stopped
        stopped = false
        val size = try {
            resize(displayWidth, displayHeight)
        } catch (e: Exception) {
            stopped = wasStopped
            throw e
        }
        Log.i(TAG, "Hidden capture restarted at ${size.first}x${size.second}")
        return size
    }

    override fun stop() {
        if (stopped) {
            return
        }
        stopped = true
        ShellDisplay.stopMirror()
        closeReader(reader)
        reader = null
        imageSize = 0 to 0
        thread.quitSafely()
        Log.i(TAG, "Hidden capture stopped")
    }

    /** A reader of the given size whose frames go to the native detector as they arrive. */
    private fun createReader(width: Int, height: Int): ImageReader =
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, MAX_IMAGES).apply {
            setOnImageAvailableListener({ source -> handleFrame(source) }, handler)
        }

    /**
     * Closes a reader on the capture thread, where its frames are handled. Closed from any other
     * thread it could be closed while a frame from it is in use, and that frame would then fail
     * and take the app down whenever the display changed shape.
     */
    private fun closeReader(old: ImageReader?) {
        old ?: return
        old.setOnImageAvailableListener(null, null)
        handler.post { runCatching { old.close() } }
    }

    /** Passes the newest frame of `source` to the native detector. A frame that arrives as its reader closes is dropped. */
    private fun handleFrame(source: ImageReader) {
        try {
            val image = source.acquireLatestImage() ?: return
            try {
                if (!dumped) {
                    dumped = true
                    describe(image)
                }
                // Native code copies the detector's region before returning, so the buffer
                // can be handed straight back to the compositor afterwards.
                val buffer = image.hardwareBuffer
                if (buffer != null) {
                    try {
                        NativeBridge.onFrame(buffer, image.timestamp)
                    } finally {
                        buffer.close()
                    }
                }
            } finally {
                image.close()
            }
        } catch (e: IllegalStateException) {
            Log.d(TAG, "Dropped a frame from a reader that was closing: ${e.message}")
        }
    }

    /**
     * Records what the first frame really looks like and saves it as a picture, so a wrong aim point can be
     * traced to the frame (turned, padded, or a different size) instead of guessed at.
     */
    private fun describe(image: android.media.Image) {
        val plane = image.planes.firstOrNull()
        Trace.log(
            "hidden frame: image=${image.width}x${image.height} crop=${image.cropRect} " +
                "rowStride=${plane?.rowStride} pixelStride=${plane?.pixelStride} format=${image.format}"
        )
        try {
            val p = plane ?: return
            val pixelStride = p.pixelStride.coerceAtLeast(4)
            val rowPixels = p.rowStride / pixelStride
            val buffer = p.buffer
            buffer.rewind()
            val raw = Bitmap.createBitmap(rowPixels, image.height, Bitmap.Config.ARGB_8888)
            raw.copyPixelsFromBuffer(buffer)
            val shown = Bitmap.createBitmap(raw, 0, 0, image.width, image.height)
            val dir = java.io.File("/sdcard/Android/media/com.aimring.th")
            dir.mkdirs()
            java.io.File(dir, "frame-hidden.png").outputStream().use {
                shown.compress(Bitmap.CompressFormat.PNG, 90, it)
            }
            Trace.log("hidden frame saved to Android/media/com.aimring.th/frame-hidden.png")
            raw.recycle()
            shown.recycle()
        } catch (e: Throwable) {
            Trace.log("hidden frame could not be saved: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** Image size with the display's shape and a long edge of at most [MAX_LONG_EDGE]; both sides even. */
    private fun captureSize(displayWidth: Int, displayHeight: Int): Pair<Int, Int> {
        val scale = minOf(1f, MAX_LONG_EDGE.toFloat() / maxOf(displayWidth, displayHeight))
        val width = (displayWidth * scale).roundToInt() and 1.inv()
        val height = (displayHeight * scale).roundToInt() and 1.inv()
        return width to height
    }

    private companion object {
        const val TAG = "HiddenCaptureSession"

        // The detector looks at a region of at most 448 px, so a wider capture only costs the
        // phone GPU time without helping detection.
        const val MAX_LONG_EDGE = 1600

        // Two images are enough: each one is copied and closed inside the callback.
        const val MAX_IMAGES = 2
    }
}
