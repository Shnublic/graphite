package io.github.shnublic.grafit

import android.animation.ValueAnimator
import android.view.Choreographer
import kotlin.math.abs
import kotlin.math.exp

/** Only the lamp is filtered. Ink receives every original sample independently. */
internal class Spot {
    private var targetX = 0f
    private var targetY = 0f
    private var target = 0f
    var x = 0f; private set
    var y = 0f; private set
    var strength = 0f; private set

    fun aim(px: Float, py: Float, hover: Boolean) {
        targetX = px
        targetY = py
        target = if (hover) .6f else 1f
    }

    fun leave() {
        target = 0f
        targetX = x
        targetY = y
    }

    fun advance(dt: Float, width: Int, animate: Boolean): Boolean {
        val distance = abs(targetX-x) + abs(targetY-y)
        val snap = !animate || strength == 0f || distance > width*.42f
        if (snap) {
            x = targetX
            y = targetY
        } else if (distance > 1f) {
            val travel = 1f-exp(-dt/18f)
            x += (targetX-x)*travel
            y += (targetY-y)*travel
        }
        val duration = if (target == 0f) 78f else 26f
        strength = if (animate) target + (strength-target)*exp(-dt/duration) else target
        if (abs(target-strength) < .01f) strength = target
        return strength != target || (!snap && distance > 1f)
    }
}

internal class PenLight(private val sheet: SheetView) : Choreographer.FrameCallback {
    private val clock = Choreographer.getInstance()
    private val dx = sheet.context.px(10)
    private val dy = sheet.context.px(14)
    private val spot = Spot()
    private var last = 0L
    private var queued = false

    fun follow(px: Float, py: Float, hover: Boolean = false) {
        if (sheet.level == 0) return
        spot.aim(px-dx,py-dy,hover)
        schedule()
    }

    fun leave() {
        if (sheet.level == 0) return
        spot.leave()
        schedule()
    }

    fun reset() {
        if (queued) clock.removeFrameCallback(this)
        queued = false
        last = 0L
        spot.leave()
        spot.advance(0f,0,false)
        sheet.spot(0f,0f,0f)
    }

    private fun schedule() {
        if (!queued) {
            queued = true
            clock.postFrameCallback(this)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        queued = false
        val dt = if (last == 0L) 16f else ((frameTimeNanos-last)/1e6f).coerceIn(1f,64f)
        val x = spot.x
        val y = spot.y
        val strength = spot.strength
        val more = spot.advance(dt,sheet.width,ValueAnimator.areAnimatorsEnabled())
        if (spot.x != x || spot.y != y || spot.strength != strength)
            sheet.spot(spot.x,spot.y,spot.strength)
        last = if (more) frameTimeNanos else 0L
        if (more) schedule()
    }
}
