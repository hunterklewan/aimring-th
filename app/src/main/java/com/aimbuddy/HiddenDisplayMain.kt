package com.aimbuddy

import android.graphics.PixelFormat
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Handler
import android.os.Looper
import android.view.Surface
import java.io.BufferedOutputStream
import java.io.OutputStream

/**
 * Runs **as the shell user**, in a Java process started by Shizuku with `app_process` from this
 * app's own APK (see [HiddenPipeMirror]). Shell holds CAPTURE_VIDEO_OUTPUT, so the hidden
 * `DisplayManager.createVirtualDisplay(name, width, height, mirrorDisplay, surface)` overload is
 * allowed here: the screen is mirrored with no capture dialog and no recording indicator.
 *
 * The frames go back over a local socket (`argv[2]`), because a Surface cannot be handed to another
 * process without a binder transaction.
 *
 * Protocol, little endian: int magic (0x41494D52 "AIMR"), int width, int height, then for every
 * frame an int length followed by that many bytes of RGBA, rows tightly packed.
 */
object HiddenDisplayMain {

    private const val MAGIC = 0x41494D52

    @JvmStatic
    fun main(args: Array<String>) {
        val width = args.getOrNull(0)?.toIntOrNull() ?: 0
        val height = args.getOrNull(1)?.toIntOrNull() ?: 0
        val socketName = args.getOrNull(2)
        if (width <= 1 || height <= 1 || socketName.isNullOrEmpty()) {
            System.err.println("usage: HiddenDisplayMain <width> <height> <socket>")
            return
        }
        Looper.prepareMainLooper()

        val socket = LocalSocket()
        val out: OutputStream
        try {
            socket.connect(LocalSocketAddress(socketName, LocalSocketAddress.Namespace.ABSTRACT))
            out = BufferedOutputStream(socket.outputStream, 1 shl 16)
        } catch (t: Throwable) {
            System.err.println("could not reach the app: ${t.message}")
            return
        }

        var reader: ImageReader? = null
        try {
            reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
            val create = Class.forName("android.hardware.display.DisplayManager").getMethod(
                "createVirtualDisplay",
                String::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Surface::class.java,
            )
            create.isAccessible = true
            // 0 mirrors the main display
            val display = create.invoke(null, "AimRingHidden", width, height, 0, reader.surface) as? VirtualDisplay
            if (display == null) {
                System.err.println("createVirtualDisplay returned null")
                return
            }
            writeInt(out, MAGIC)
            writeInt(out, width)
            writeInt(out, height)
            out.flush()

            val rowBytes = width * 4
            val packed = ByteArray(rowBytes * height)
            val theReader = reader
            theReader.setOnImageAvailableListener({ source ->
                val image = try {
                    source.acquireLatestImage()
                } catch (t: Throwable) {
                    null
                } ?: return@setOnImageAvailableListener
                try {
                    val plane = image.planes[0]
                    val buffer = plane.buffer.also { it.rewind() }
                    val stride = plane.rowStride
                    if (stride == rowBytes) {
                        buffer.get(packed, 0, rowBytes * height)
                    } else {
                        // The hardware pads the rows: pack them, so the app can draw a plain bitmap.
                        for (y in 0 until height) {
                            buffer.position(y * stride)
                            buffer.get(packed, y * rowBytes, rowBytes)
                        }
                    }
                    writeInt(out, packed.size)
                    out.write(packed, 0, packed.size)
                    out.flush()
                } catch (t: Throwable) {
                    // The app closed the socket: this process must not linger.
                    System.err.println("frame failed: ${t.message}")
                    System.exit(1)
                } finally {
                    runCatching { image.close() }
                }
            }, Handler(Looper.getMainLooper()))
            Looper.loop()
        } catch (t: Throwable) {
            System.err.println("hidden mirror failed: ${t.message}")
            runCatching { reader?.close() }
            runCatching { socket.close() }
        }
    }

    private fun writeInt(out: OutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }
}
