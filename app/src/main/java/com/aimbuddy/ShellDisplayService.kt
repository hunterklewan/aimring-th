package com.aimbuddy

import android.hardware.display.VirtualDisplay
import android.os.Binder
import android.os.Parcel
import android.util.Log
import android.view.Surface

/**
 * The half of the hidden capture that runs in the shell user's process, which Shizuku starts.
 *
 * The shell user may create a display that mirrors the screen without a MediaProjection, so there
 * is no permission dialog, no recording chip in the status bar, and no "you are being recorded"
 * call to the app on screen. The display draws into a surface that the app hands over in a parcel;
 * the app then reads that surface with an ImageReader exactly as it reads the ordinary mirror.
 *
 * This class is started by Shizuku, not by AimRing TH: it needs a public no-argument constructor
 * and must not touch anything that belongs to the app.
 */
class ShellDisplayService : Binder() {

    private var display: VirtualDisplay? = null

    init {
        attachInterface(null, DESCRIPTOR)
        exemptHiddenApis()
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        when (code) {
            TRANSACTION_START -> {
                data.enforceInterface(DESCRIPTOR)
                val surface = if (data.readInt() != 0) Surface.CREATOR.createFromParcel(data) else null
                val width = data.readInt()
                val height = data.readInt()
                val name = data.readString() ?: DEFAULT_NAME
                val error = start(surface, width, height, name)
                reply?.writeNoException()
                reply?.writeInt(if (error == null) 1 else 0)
                reply?.writeString(error ?: "")
                return true
            }
            TRANSACTION_STOP -> {
                data.enforceInterface(DESCRIPTOR)
                stopDisplay()
                reply?.writeNoException()
                reply?.writeInt(1)
                return true
            }
            TRANSACTION_ALIVE -> {
                data.enforceInterface(DESCRIPTOR)
                reply?.writeNoException()
                reply?.writeInt(if (display != null) 1 else 0)
                return true
            }
        }
        return super.onTransact(code, data, reply, flags)
    }

    /** Creates the mirror, or returns why it could not. An error is a string so the app can log it. */
    private fun start(surface: Surface?, width: Int, height: Int, name: String): String? {
        if (surface == null) {
            return "no surface was sent"
        }
        if (width <= 0 || height <= 0) {
            return "bad size ${width}x$height"
        }
        stopDisplay()
        return try {
            // Hidden, and present on every Android this app runs on. The shell user is allowed to
            // create a display; an ordinary app is not, which is why the app asks Shizuku for it.
            val method = Class.forName("android.hardware.display.DisplayManager").getMethod(
                "createVirtualDisplay",
                String::class.java,
                Integer.TYPE,
                Integer.TYPE,
                Integer.TYPE,
                Surface::class.java,
            )
            method.isAccessible = true
            display = method.invoke(null, name, width, height, 0, surface) as? VirtualDisplay
            if (display == null) "the system returned no display" else null
        } catch (e: Throwable) {
            Log.e(TAG, "Could not create the hidden display", e)
            e.javaClass.simpleName + ": " + (e.message ?: "")
        }
    }

    private fun stopDisplay() {
        try {
            display?.release()
        } catch (e: Throwable) {
            Log.w(TAG, "Could not release the hidden display: ${e.message}")
        }
        display = null
    }

    /**
     * The method above is hidden from ordinary apps. This process runs as the shell user, for whom
     * the phone would most likely skip the check anyway; lifting it keeps the call working on
     * versions that check for every process.
     */
    private fun exemptHiddenApis() {
        try {
            val runtime = Class.forName("dalvik.system.VMRuntime").getDeclaredMethod("getRuntime").invoke(null)
            val exempt = Class.forName("dalvik.system.VMRuntime")
                .getDeclaredMethod("setHiddenApiExemptions", Array<String>::class.java)
            exempt.invoke(runtime, arrayOf("L"))
        } catch (e: Throwable) {
            Log.w(TAG, "Hidden API exemptions were not applied: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "ShellDisplayService"

        const val DESCRIPTOR = "com.aimbuddy.IShellDisplay"

        const val TRANSACTION_START = 1
        const val TRANSACTION_STOP = 2
        const val TRANSACTION_ALIVE = 3

        /** The name the display carries in the system. Neutral on purpose: it must not look like a part of the system. */
        const val DEFAULT_NAME = "AimRing"
    }
}
