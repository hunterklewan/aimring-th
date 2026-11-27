package com.aimbuddy

import android.content.Context

/**
 * Which capture the assist starts with.
 *
 * [HIDDEN] is the mirror Shizuku creates: no permission dialog and no recording chip. It is the
 * default, and it is used only while Shizuku is running and has allowed AimRing TH. When it cannot
 * be used, the assist falls back to [STANDARD] and remembers that, so the next start asks for the
 * ordinary permission instead of failing again.
 */
object CaptureMode {
    const val HIDDEN = "hidden"
    const val STANDARD = "standard"

    private const val PREFS = "aimring_capture"
    private const val KEY = "mode"

    /** The mode to try first. */
    fun read(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, HIDDEN) ?: HIDDEN

    fun write(context: Context, mode: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, mode).apply()
    }

    /** Whether the hidden capture can be started now: the player's choice, and Shizuku able to carry it. */
    fun useHidden(context: Context): Boolean = read(context) == HIDDEN && ShellDisplay.isUsable()
}
