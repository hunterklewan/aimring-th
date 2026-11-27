package com.aimbuddy

import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A small trace file for a device that is not plugged into a computer: the app is started from a
 * phone or tablet, so a crash leaves nothing to read. Everything written here goes to
 * Android/media/<package>/trace.log, which any file manager can open, and the last crash is written
 * there too before the process goes away.
 */
object Trace {
    private const val MAX_BYTES = 512L * 1024L
    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private var file: File? = null
    private var ready = false

    fun init(context: Context) {
        if (ready) return
        ready = true
        val dir = File("/sdcard/Android/media/${context.packageName}")
        file = try {
            dir.mkdirs()
            val f = File(dir, "trace.log")
            if (f.length() > MAX_BYTES) f.delete()
            f
        } catch (e: Throwable) {
            null
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            log("CRASH in ${thread.name}: ${error.javaClass.name}: ${error.message}")
            for (line in error.stackTrace) log("    at $line")
            val cause = error.cause
            if (cause != null) {
                log("  caused by ${cause.javaClass.name}: ${cause.message}")
                for (line in cause.stackTrace) log("    at $line")
            }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                Process.killProcess(Process.myPid())
            }
        }
        log("=== app started, Android ${Build.VERSION.SDK_INT}, version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ===")
    }

    fun log(message: String) {
        val target = file ?: return
        synchronized(this) {
            try {
                target.appendText("${stamp.format(Date())}  $message\n")
            } catch (e: Throwable) {
                // A trace that cannot be written must never break the assist.
            }
        }
    }
}
