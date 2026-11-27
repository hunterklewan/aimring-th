package com.aimbuddy

import android.content.Context
import android.util.Log

/**
 * Keeps the detection rate at a fixed ceiling instead of following the phone's temperature.
 *
 * The original fork slowed down to 30 detections a second while the phone was warm and 15 while it was
 * hot. On a tablet that reads "warm" as soon as a game runs, that turned into a permanent slowdown in
 * the middle of a match. The ceiling here is a plain number of detections a second, chosen so the phone
 * is not pushed for frames nobody sees: the capture itself costs nothing when the detector skips a
 * frame, it is replaced by the next one.
 *
 * Use it from the main thread only.
 */
class ThermalGovernor(private val context: Context) {

    /** Detections a second at most. A phone with a 120 Hz screen gains nothing above this. */
    private val ceiling = SCAN_LIMIT_PER_SECOND

    fun start() {
        Log.i(TAG, "Detection ceiling set to $ceiling a second (the thermal slowdown is off)")
        NativeBridge.setDetectionRateLimit(ceiling)
    }

    /** Lifts the ceiling; the caller is shutting down. */
    fun stop() {
        NativeBridge.setDetectionRateLimit(0f)
    }

    private companion object {
        const val TAG = "ScanRate"

        /**
         * Detections a second, whichever screen the phone has. At roughly 15 ms of work per frame this
         * leaves the phone idle between frames, which is what keeps it cool, while still being faster
         * than the eye can follow a target across the screen.
         */
        const val SCAN_LIMIT_PER_SECOND = 60f
    }
}
