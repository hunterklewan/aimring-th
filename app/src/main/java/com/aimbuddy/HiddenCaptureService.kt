package com.aimbuddy

import android.app.Service
import android.content.Intent
import android.hardware.display.VirtualDisplay
import android.os.IBinder
import android.util.Log
import android.view.Surface

/**
 * The shell side of the hidden screen mirror.
 *
 * Shizuku starts this service in a process of its own as the shell user, which holds
 * CAPTURE_VIDEO_OUTPUT, so the hidden `DisplayManager.createVirtualDisplay(name, w, h, mirror
 * display, surface)` overload works here where it would be refused inside the app. The app passes
 * the surface of its own ImageReader, so the frames go straight to the detector and the system
 * never shows the capture dialog or the recording indicator.
 *
 * The same approach as the "ultra" capture mode of the user's AiMai project.
 */
class HiddenCaptureService : Service() {

    private var display: VirtualDisplay? = null
    @Volatile private var frameCount = 0

    private val binder = object : IHiddenCapture.Stub() {
        override fun start(surface: Surface?, width: Int, height: Int): String {
            if (surface == null) return "no surface"
            return try {
                releaseDisplay()
                val dm = Class.forName("android.hardware.display.DisplayManager")
                val method = dm.getMethod(
                    "createVirtualDisplay",
                    String::class.java,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Surface::class.java,
                )
                method.isAccessible = true
                // 0 = mirror the main display
                display = method.invoke(null, "AimRingTHHidden", width, height, 0, surface) as? VirtualDisplay
                val ok = display != null
                Log.i(TAG, "hidden mirror ${width}x$height: ${if (ok) "started" else "refused"}")
                if (ok) "" else "createVirtualDisplay returned null"
            } catch (t: Throwable) {
                Log.w(TAG, "hidden mirror failed: ${t.message}")
                releaseDisplay()
                t.message ?: t.toString()
            }
        }

        override fun stop() {
            releaseDisplay()
        }

        override fun frames(): Int = frameCount

        private fun releaseDisplay() {
            runCatching { display?.release() }
            display = null
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        runCatching { display?.release() }
        display = null
        super.onDestroy()
    }

    private companion object {
        const val TAG = "HiddenCapture"
    }
}
