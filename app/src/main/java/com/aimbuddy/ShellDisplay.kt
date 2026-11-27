package com.aimbuddy

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import android.view.Surface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import rikka.shizuku.Shizuku

/**
 * The app's side of the hidden capture: it asks Shizuku for the shell service, keeps its binder,
 * and sends it the surface to draw into.
 *
 * The binder is the only thing that proves the shell process is still there. When Shizuku stops or
 * the system kills the helper, the binder dies and [isAlive] turns false; [AssistService] watches
 * that and starts the mirror again, or falls back to the ordinary capture.
 */
object ShellDisplay {
    private const val TAG = "ShellDisplay"

    /** How long to wait for Shizuku to start the shell process. Starting it takes a moment on a cold Shizuku. */
    private const val BIND_TIMEOUT_MS = 6_000L

    /** Bumped when the shell side changes; Shizuku restarts a user service whose version differs. */
    private const val SERVICE_VERSION = 1

    private val lock = Any()
    private var binder: IBinder? = null
    private var waiting: CountDownLatch? = null
    private var boundArgs: Shizuku.UserServiceArgs? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            Log.i(TAG, "The shell display service is connected")
            synchronized(lock) {
                binder = service
                waiting?.countDown()
                waiting = null
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            Log.w(TAG, "The shell display service is gone")
            synchronized(lock) { binder = null }
        }
    }

    /** Whether Shizuku is running and has allowed AimRing TH. Changes nothing. */
    fun isUsable(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Throwable) {
        Log.w(TAG, "Shizuku could not say whether it can carry the hidden capture: ${e.message}")
        false
    }

    /** Whether the shell process that creates the mirror is still reachable. */
    fun isAlive(): Boolean = try {
        binder?.pingBinder() == true
    } catch (e: Throwable) {
        false
    }

    /**
     * Connects to the shell service, waiting for Shizuku to start it. Blocks the calling thread,
     * so it is called from the start work, never from the main thread.
     */
    fun bindBlocking(packageName: String): Boolean {
        if (isAlive()) {
            return true
        }
        if (!isUsable()) {
            Log.w(TAG, "Shizuku is not running or has not allowed the app")
            Trace.log("shell: Shizuku not usable")
            return false
        }
        val latch = CountDownLatch(1)
        synchronized(lock) {
            waiting?.countDown()
            waiting = latch
        }
        val args = Shizuku.UserServiceArgs(ComponentName(packageName, ShellDisplayService::class.java.name))
            .daemon(false)
            .processNameSuffix("display")
            .debuggable(false)
            .version(SERVICE_VERSION)
        boundArgs = args
        return try {
            Shizuku.bindUserService(args, connection)
            val connected = latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (!connected || !isAlive()) {
                Log.w(TAG, "Shizuku did not start the shell service in time")
            }
            Trace.log("shell: connected=$connected alive=${isAlive()}")
            connected && isAlive()
        } catch (e: Throwable) {
            Log.e(TAG, "Could not bind the shell service: ${e.message}", e)
            Trace.log("shell: bind failed ${e.javaClass.simpleName}: ${e.message}")
            false
        } finally {
            synchronized(lock) {
                if (waiting === latch) {
                    waiting = null
                }
            }
        }
    }

    /** Starts the mirror into [surface]. Returns null on success, or why it failed. */
    fun startMirror(surface: Surface, width: Int, height: Int): String? {
        val service = binder ?: return "the shell service is not connected"
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(ShellDisplayService.DESCRIPTOR)
            data.writeInt(1)
            surface.writeToParcel(data, 0)
            data.writeInt(width)
            data.writeInt(height)
            data.writeString(ShellDisplayService.DEFAULT_NAME)
            if (!service.transact(ShellDisplayService.TRANSACTION_START, data, reply, 0)) {
                return "the shell service refused the request"
            }
            reply.readException()
            val ok = reply.readInt() != 0
            if (ok) null else reply.readString()?.takeIf { it.isNotEmpty() } ?: "unknown error"
        } catch (e: Throwable) {
            val why = e.javaClass.simpleName + ": " + (e.message ?: "")
            Trace.log("shell: start mirror failed $why")
            why
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /** Releases the mirror in the shell process. Safe to call when nothing is running. */
    fun stopMirror() {
        val service = binder ?: return
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(ShellDisplayService.DESCRIPTOR)
            if (service.transact(ShellDisplayService.TRANSACTION_STOP, data, reply, 0)) {
                reply.readException()
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Could not stop the hidden display: ${e.message}")
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /** Lets the shell process go, so nothing of AimRing TH keeps running after the assist stops. */
    fun unbind() {
        val args = boundArgs
        boundArgs = null
        if (args != null) {
            try {
                Shizuku.unbindUserService(args, connection, true)
            } catch (e: Throwable) {
                Log.w(TAG, "Could not unbind the shell service: ${e.message}")
            }
        }
        synchronized(lock) {
            binder = null
            waiting?.countDown()
            waiting = null
        }
    }
}
