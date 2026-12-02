package com.aimbuddy

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import android.view.Surface
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * The app side of the hidden screen mirror: binds [HiddenCaptureService] through Shizuku, so the
 * mirror is created by a shell process and **no capture permission is needed**.
 *
 * Everything here is best effort: when Shizuku is missing, not allowed, or the user service cannot
 * start (some Transsion phones and Shizuku 13.6.0), [start] returns the reason and the caller falls
 * back to MediaProjection, which asks the player for permission as before.
 */
object HiddenCapture {

    private const val TAG = "HiddenCapture"
    private const val SERVICE_VERSION = 1

    @Volatile private var binder: IHiddenCapture? = null
    @Volatile private var bound = false
    private val holder = AtomicReference<CountDownLatch>()

    private var args: Shizuku.UserServiceArgs? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            binder = IHiddenCapture.Stub.asInterface(service)
            holder.get()?.countDown()
            Log.i(TAG, "shell mirror service connected")
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            binder = null
            bound = false
            Log.w(TAG, "shell mirror service disconnected")
        }
    }

    /** True when Shizuku may run a user service for us right now. */
    fun available(ctx: Context): Boolean = runCatching {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** Binds the shell side once. Returns an empty string on success, else the reason. */
    @Synchronized
    fun connect(ctx: Context): String {
        if (binder != null) return ""
        if (!available(ctx)) return "Shizuku is not running or AimRing TH is not allowed"
        return bind(ctx, "hidden") ?: "the shell side did not answer"
    }

    /**
     * One bind attempt. Returns null on success, else the reason. The first start of a shell process
     * has to load classes from a large APK, so the wait is generous.
     */
    private fun bind(ctx: Context, suffix: String): String? = try {
        val latch = CountDownLatch(1)
        holder.set(latch)
        val a = Shizuku.UserServiceArgs(ComponentName(ctx, HiddenCaptureService::class.java))
            .daemon(false)
            .processNameSuffix(suffix)
            .debuggable(false)
            .version(SERVICE_VERSION)
        args = a
        Shizuku.bindUserService(a, connection)
        bound = true
        if (latch.await(20, TimeUnit.SECONDS) && binder != null) null else "the shell side did not answer"
    } catch (t: Throwable) {
        Log.w(TAG, "bind failed: ${t.message}")
        t.message ?: t.toString()
    }

    /** A few lines about Shizuku and the shell side, written to the log so a failure can be read. */
    fun diagnose(ctx: Context): String = runCatching {
        val sb = StringBuilder()
        sb.append("shizukuVersion=").append(runCatching { Shizuku.getVersion() }.getOrElse { -1 })
        sb.append(" preV11=").append(runCatching { Shizuku.isPreV11() }.getOrElse { true })
        sb.append(" perm=").append(runCatching { Shizuku.checkSelfPermission() }.getOrElse { -1 })
        if (!available(ctx)) {
            sb.append(" -> Shizuku not usable")
            return sb.toString()
        }
        val started = System.currentTimeMillis()
        val why = connect(ctx)
        sb.append(" bind=").append(if (why.isEmpty()) "ok" else why)
        sb.append(" in ").append(System.currentTimeMillis() - started).append("ms")
        sb.toString()
    }.getOrElse { "diag failed: ${it.message}" }

    /** Starts (or restarts) the mirror into [surface]. Empty string = started. */
    fun start(ctx: Context, surface: Surface, width: Int, height: Int): String {
        val why = connect(ctx)
        if (why.isNotEmpty()) return why
        return try {
            binder?.start(surface, width, height) ?: "the shell side is gone"
        } catch (t: Throwable) {
            t.message ?: t.toString()
        }
    }

    fun stop() {
        runCatching { binder?.stop() }
        binder = null
        if (bound) {
            bound = false
            val a = args
            if (a != null) runCatching { Shizuku.unbindUserService(a, connection, true) }
            args = null
        }
    }
}
