package com.aimbuddy

import android.content.Context
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/**
 * Whether the hidden mirror can be tried at all: Shizuku has to be running and to have allowed this
 * app. The mirror itself is [HiddenPipeMirror], which runs [HiddenDisplayMain] as the shell user.
 */
object ShizukuCapture {

    fun available(ctx: Context): Boolean = runCatching {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** A few lines about Shizuku, written to the log so a mirror that will not start can be read. */
    fun diagnose(ctx: Context): String = runCatching {
        val version = runCatching { Shizuku.getVersion() }.getOrElse { -1 }
        val preV11 = runCatching { Shizuku.isPreV11() }.getOrElse { true }
        val perm = runCatching { Shizuku.checkSelfPermission() }.getOrElse { -1 }
        "shizukuVersion=$version preV11=$preV11 perm=$perm usable=${available(ctx)} apk=${ctx.applicationInfo.sourceDir}"
    }.getOrElse { "diag failed: ${it.message}" }
}
