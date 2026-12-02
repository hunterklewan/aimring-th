package com.aimbuddy

import android.content.Context
import android.graphics.Bitmap
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.util.Log
import android.view.Surface
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Mirrors the screen without the capture permission: [HiddenDisplayMain] runs as the shell user
 * through Shizuku, creates the hidden VirtualDisplay there, and streams frames back over a local
 * socket. Each frame is drawn into the [surface] of the reader the detector already uses, so the
 * rest of the pipeline is untouched and the picture keeps the display's own shape: the mirror is
 * created at exactly the capture size, which is that shape scaled down.
 *
 * When anything fails, [start] throws with the reason and the caller falls back to asking for the
 * capture permission.
 */
internal class HiddenPipeMirror(
    private val context: Context,
    private val surface: Surface,
    private val width: Int,
    private val height: Int,
    private val onEnded: () -> Unit,
) {

    private var process: Process? = null
    private var server: LocalServerSocket? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    private var bitmap: Bitmap? = null

    /** Starts the shell side and waits for its first frame. Throws when it will not come. */
    fun start(waitMs: Long = 15_000) {
        val apk = context.applicationInfo.sourceDir ?: throw IllegalStateException("no apk path")
        val name = "aimring-hidden-${android.os.Process.myPid()}-${System.nanoTime()}"
        val local = try {
            LocalServerSocket(name)
        } catch (t: Throwable) {
            throw IllegalStateException("no socket: ${t.message}")
        }
        server = local
        val command = listOf(
            "/system/bin/sh", "-c",
            "CLASSPATH=$apk exec /system/bin/app_process /system/bin --nice-name=aimring-hidden " +
                "com.aimbuddy.HiddenDisplayMain $width $height $name",
        )
        val started = ShizukuProcess.start(command)
        process = started
        running = true
        val firstFrame = CountDownLatch(1)
        val errors = StringBuilder()

        val reader = Thread {
            var client: LocalSocket? = null
            try {
                client = local.accept()
                readLoop(client, started, firstFrame, errors)
            } catch (t: Throwable) {
                Log.w(TAG, "mirror stopped: ${t.message}")
            } finally {
                runCatching { client?.close() }
            }
            if (running) {
                running = false
                onEnded()
            }
        }
        thread = reader
        reader.start()

        if (!firstFrame.await(waitMs, TimeUnit.MILLISECONDS)) {
            val stderr = drain(started)
            stop()
            throw IllegalStateException(stderr.ifEmpty { "no frame from the shell side" })
        }
        Log.i(TAG, "Hidden mirror running at ${width}x$height")
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
        runCatching { process?.destroy() }
        process = null
        runCatching { thread?.join(500) }
        thread = null
        bitmap = null
    }

    private fun readLoop(
        client: LocalSocket,
        process: Process,
        firstFrame: CountDownLatch,
        errors: StringBuilder,
    ) {
        val data = DataInputStream(BufferedInputStream(client.inputStream, 1 shl 16))
        val magic = readInt(data)
        val w = readInt(data)
        val h = readInt(data)
        if (magic != MAGIC || w != width || h != height) {
            throw IllegalStateException("header magic=$magic ${w}x$h, wanted $MAGIC ${width}x$height")
        }
        val size = width * height * 4
        val bytes = ByteArray(size)
        val frame = bitmap ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap = it }
        val pixels = ByteBuffer.wrap(bytes)

        while (running) {
            val length = readInt(data)
            if (length != size) throw IllegalStateException("frame of $length bytes, wanted $size")
            data.readFully(bytes)
            pixels.rewind()
            frame.copyPixelsFromBuffer(pixels)
            draw(frame)
            if (firstFrame.count > 0) firstFrame.countDown()
        }
        errors.append(drain(process))
    }

    /** Draws one frame into the reader's surface, from which the detector reads. */
    private fun draw(frame: Bitmap) {
        val canvas = try {
            surface.lockCanvas(null)
        } catch (t: Throwable) {
            Log.w(TAG, "canvas unavailable: ${t.message}")
            return
        } ?: return
        try {
            canvas.drawBitmap(frame, 0f, 0f, null)
        } finally {
            runCatching { surface.unlockCanvasAndPost(canvas) }
        }
    }

    /** Whatever the shell side wrote to its error stream before it gave up. */
    private fun drain(process: Process): String = runCatching {
        val stream = process.errorStream ?: return ""
        val buffer = ByteArray(1024)
        val text = StringBuilder()
        val deadline = System.currentTimeMillis() + 300
        while (System.currentTimeMillis() < deadline) {
            if (stream.available() <= 0) break
            val n = stream.read(buffer)
            if (n <= 0) break
            text.append(String(buffer, 0, n))
        }
        text.toString().trim()
    }.getOrDefault("")

    private fun readInt(input: DataInputStream): Int {
        val b0 = input.read()
        val b1 = input.read()
        val b2 = input.read()
        val b3 = input.read()
        if (b0 < 0 || b1 < 0 || b2 < 0 || b3 < 0) throw IllegalStateException("stream ended")
        return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    }

    private companion object {
        const val TAG = "HiddenMirror"
        const val MAGIC = 0x41494D52
    }
}
