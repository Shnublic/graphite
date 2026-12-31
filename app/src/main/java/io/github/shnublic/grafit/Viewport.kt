package io.github.shnublic.grafit

import kotlin.math.*

/** Freeze the document on first layout. Window changes preserve the point at its centre. */
internal class Viewport {
    var width = 0f; private set
    var height = 0f; private set
    var windowWidth = 0f; private set
    var windowHeight = 0f; private set
    var left = 0f; private set
    var top = 0f; private set
    private val cx get() = left + windowWidth/2
    private val cy get() = top + windowHeight/2
    var zoom = 1f; private set
    private var fitScale = 1f
    val scale get() = zoom * fitScale
    var x = 0f; private set
    var y = 0f; private set
    val percent get() = (zoom * 100).roundToInt()

    // The normal writing area is fixed in window coordinates even with the controls hidden.
    fun resize(w: Int, h: Int, offsetX: Int = 0, offsetY: Int = 0) {
        if (w <= 0 || h <= 0) return
        val anchorX = (cx-x) / scale
        val anchorY = (cy-y) / scale
        left = offsetX.toFloat()
        top = offsetY.toFloat()
        windowWidth = w.toFloat()
        windowHeight = h.toFloat()
        if (width == 0f) {
            width = windowWidth
            height = windowHeight
            fit()
            return
        }
        fitScale = min(windowWidth / width, windowHeight / height)
        x = cx - anchorX * scale
        y = cy - anchorY * scale
    }

    fun fit() {
        zoom = 1f
        x = cx-width*scale/2
        y = cy-height*scale/2
    }
    fun contains(px: Float, py: Float) = px in x..x + scale * width && py in y..y + scale * height

    fun step(up: Boolean) {
        val stops = listOf(.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f, 4f)
        val next = if (up) stops.firstOrNull { it > zoom + .001f } ?: 4f
                   else stops.lastOrNull { it < zoom - .001f } ?: .75f
        move(cx,cy,cx,cy,next/zoom)
    }

    fun move(oldX: Float, oldY: Float, newX: Float, newY: Float, factor: Float) {
        if (!factor.isFinite() || factor <= 0f) return
        val next = (zoom * factor).coerceIn(.75f, 4f)
        val actual = next / zoom
        fun axis(value: Float, window: Float, size: Float): Float {
            // Extra space around the fitted page is not part of the pan range.
            val margin = (window-size*fitScale)/2
            val spare = size*fitScale*(1f-next)
            return value.coerceIn(margin+min(0f,spare),margin+max(0f,spare))
        }
        x = left + axis(newX-left-(oldX-x)*actual,windowWidth,width)
        y = top + axis(newY-top-(oldY-y)*actual,windowHeight,height)
        zoom = next
    }
}

internal class Lamp(level: Int, previous: Int) {
    var value = level.coerceIn(0, 100); private set
    var last = if (value > 0) value else previous.coerceIn(1, 100); private set

    fun set(percent: Int) {
        value = percent.coerceIn(0,100)
        if (value > 0) last = value
    }
    fun toggle() = set(if (value == 0) last else 0)
}
