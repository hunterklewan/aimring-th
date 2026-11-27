package com.aimbuddy

/**
 * A source of screen frames for the detector.
 *
 * There are two ways to mirror the screen, and the assist does not care which one it got: the
 * ordinary one, which needs the player's permission and shows a recording chip, and the hidden
 * one, which needs Shizuku and shows nothing. Both follow this contract so that starting, turning
 * the display, and stopping are written once in [AssistService].
 */
interface ScreenCapture {
    /** The size of the images produced now, or 0 by 0 when nothing is being captured. */
    val imageSize: Pair<Int, Int>

    /** Starts the mirror. Returns the size of the images produced. */
    fun start(displayWidth: Int, displayHeight: Int): Pair<Int, Int>

    /** Changes the size of the mirror after the display changed shape. Returns the new image size. */
    fun resize(displayWidth: Int, displayHeight: Int): Pair<Int, Int>

    /** Ends the capture and releases everything. Safe to call more than once. */
    fun stop()
}
