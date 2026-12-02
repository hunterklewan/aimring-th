package com.aimbuddy

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.util.Date

/**
 * Writes what happened to a file that can be read from a terminal without root or adb:
 *
 *   /storage/emulated/0/Download/aimring-log.txt
 *
 * Download is a MediaStore folder, so the app may write there without any storage permission, and
 * Termux can open the result. If MediaStore refuses, the app's own folder is used instead. A "boot"
 * line is written at the very start of `MainActivity.onCreate`, which tells whether the app even
 * got that far.
 */
object CrashLog {

    private const val DISPLAY_NAME = "aimring-log.txt"
    private var installed = false
    private var uri: Uri? = null

    private fun append(ctx: Context, text: String) {
        runCatching {
            val target = uri ?: find(ctx) ?: create(ctx)
            if (target == null) {
                fallback(ctx, text)
                return@runCatching
            }
            uri = target
            ctx.contentResolver.openOutputStream(target, "wa")?.use {
                it.write(text.toByteArray())
                it.flush()
            } ?: fallback(ctx, text)
        }.onFailure { fallback(ctx, text) }
    }

    /** Not written where a terminal can read it, but better than losing it. */
    private fun fallback(ctx: Context, text: String) {
        runCatching {
            File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, DISPLAY_NAME).appendText(text)
        }
    }

    private fun find(ctx: Context): Uri? = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        ctx.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=?",
            arrayOf(DISPLAY_NAME),
            null,
        )?.use { c -> if (c.moveToFirst()) {
            Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0).toString())
        } else null }
    }.getOrNull()

    private fun create(ctx: Context): Uri? = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, DISPLAY_NAME)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Downloads.RELATIVE_PATH, "Download")
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
        }
        ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
    }.getOrNull()

    private const val MAX_BYTES = 120_000L

    /** Adds a line to the log. [truncate] deletes the old file and starts a fresh one. */
    fun mark(ctx: Context, what: String, truncate: Boolean = false) {
        var fresh = truncate
        if (!fresh) {
            // Kept across runs, so a run can still be read after the app was opened again; only a
            // file that has grown too big is replaced.
            val current = uri ?: find(ctx)
            val size = current?.let { u ->
                runCatching { ctx.contentResolver.openFileDescriptor(u, "r")?.use { it.statSize } }.getOrNull()
            } ?: 0L
            if (size > MAX_BYTES) fresh = true
        }
        if (fresh) {
            val old = uri ?: find(ctx)
            if (old != null) runCatching { ctx.contentResolver.delete(old, null, null) }
            uri = null
        }
        append(ctx, "${Date()} $what\n")
    }

    /** Catches everything thrown on any thread from here on. */
    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            append(app, "${Date()} CRASH on ${thread.name}\n${Log.getStackTraceString(error)}\n\n")
            previous?.uncaughtException(thread, error)
        }
    }
}
