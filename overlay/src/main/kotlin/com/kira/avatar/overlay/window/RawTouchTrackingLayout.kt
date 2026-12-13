package com.kira.avatar.overlay.window

import android.content.Context
import android.view.MotionEvent
import android.widget.FrameLayout

/**
 * Root container of the overlay window that records the raw (screen-space) coordinates of the
 * touch event currently being dispatched, before Compose processes it.
 *
 * The overlay window itself moves while the avatar is dragged. Deriving drag deltas from
 * window-local positions combined with `getLocationOnScreen()` mixes coordinates sampled before
 * and after an asynchronous `updateViewLayout`, which on fast-input devices (e.g. Pixel at
 * 120 Hz) creates a positive feedback loop that flings the avatar off-screen. Raw coordinates are
 * independent of the window position, so deltas computed from them are always stable.
 */
internal class RawTouchTrackingLayout(context: Context) : FrameLayout(context) {

    /** Raw X of the event currently being dispatched (or the last one dispatched), in pixels. */
    var lastRawX: Float = 0f
        private set

    /** Raw Y of the event currently being dispatched (or the last one dispatched), in pixels. */
    var lastRawY: Float = 0f
        private set

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        lastRawX = ev.rawX
        lastRawY = ev.rawY
        return super.dispatchTouchEvent(ev)
    }
}
