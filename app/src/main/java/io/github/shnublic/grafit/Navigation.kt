package io.github.shnublic.grafit

import android.view.MotionEvent
import android.view.MotionEvent.*
import kotlin.math.hypot

/** Own the entire two-finger stream, including a stylus landing mid-pinch.
 * A stylus started first keeps priority until all remaining palm contacts lift.
 */
internal class Navigation(private val page: Viewport, private val changed: () -> Unit) {
    var navigating = false; private set
    private var palm = false
    private var span = 0f
    private var cx = 0f
    private var cy = 0f

    fun consume(e: MotionEvent, penActive: Boolean, pending: Boolean): Boolean {
        val pair = e.pointerCount == 2 && e.getToolType(0) == TOOL_TYPE_FINGER &&
            e.getToolType(1) == TOOL_TYPE_FINGER
        return if (pair) route(e.actionMasked,penActive,pending,true,
            e.getX(0),e.getY(0),e.getX(1),e.getY(1))
        else route(e.actionMasked,penActive,pending,false)
    }

    fun route(action: Int, penActive: Boolean, pending: Boolean, pair: Boolean,
              x0: Float = 0f, y0: Float = 0f, x1: Float = 0f, y1: Float = 0f): Boolean {
        if (action == ACTION_DOWN || action == ACTION_CANCEL || action == ACTION_UP) {
            val wasGesture = navigating
            navigating = false
            palm = false
            span = 0f
            if (action != ACTION_DOWN) return wasGesture
        }
        if (penActive) palm = true
        if (palm) return false
        if (!pair || action == ACTION_POINTER_UP) {
            span = 0f
            return navigating
        }
        navigating = true
        if (pending) { span = 0f; return true }
        val x = (x0 + x1) / 2
        val y = (y0 + y1) / 2
        val distance = hypot(x1 - x0, y1 - y0)
        if (action == ACTION_MOVE && span >= 8f && distance >= 8f) {
            page.move(cx, cy, x, y, distance / span)
            changed()
        }
        cx = x
        cy = y
        span = distance
        return true
    }
}
