package com.aimbuddy;

import android.view.Surface;

/**
 * Runs in a process started by Shizuku as the shell user (see [HiddenCapture]). It mirrors the
 * display into a Surface the app hands over, without MediaProjection: no "start capturing" dialog
 * and no recording indicator.
 */
interface IHiddenCapture {
    /** Creates (or replaces) the hidden mirror. Returns an empty string on success, else the reason. */
    String start(in Surface surface, int width, int height);

    /** Releases the hidden mirror. */
    void stop();

    /** How many frames the mirror has produced, for the app's diagnostics. */
    int frames();
}
