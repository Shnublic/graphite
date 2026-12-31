package io.github.shnublic.grafit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RenderNode
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Choreographer
import kotlin.math.*
import kotlin.random.Random

/** Loose grains in document coordinates, separate from ink, undo and export. */
internal class PageDebris(context: Context, private val invalidate: () -> Unit) : SensorEventListener {
    private class Grain(var x: Float, var y: Float, val r: Float, val shape: Path,
                        val dust: Boolean, val pickup: Float, val grip: Float,
                        var angle: Float, val roll: Float, val owner: Any? = null) {
        var vx = 0f
        var vy = 0f
    }

    private val dp = context.resources.displayMetrics.density
    private val grains = ArrayList<Grain>()
    private val random = Random(6061)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val zoomInk = RenderNode("loose-grains-pinch")
    private val manager = context.getSystemService(SensorManager::class.java)
    private val gravitySensor = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val accelerometer = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val orientation = gravitySensor ?: accelerometer
    private val linear = manager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val frames = Choreographer.getInstance()
    private var active = false
    private var listening = false
    private var writing = false
    private var framePending = false
    private var time = 0L
    private var sensorReady = false
    private var gx = 0f
    private var gy = 0f
    private var gz = 9.81f
    private var lastKick = 0L
    private var width = 0f
    private var height = 0f
    private var paper = 0xffaa9173.toInt()
    private var brightness = 1f
    private val frame = Choreographer.FrameCallback(::advance)

    fun configure(w: Int, h: Int) {
        if (width == w.toFloat() && height == h.toFloat()) return
        width = w.toFloat()
        height = h.toFloat()
        zoomInk.discardDisplayList()
    }
    fun appearance(color: Int, level: Int) {
        paper = color
        brightness = level / 100f
        zoomInk.discardDisplayList()
    }

    fun setActive(on: Boolean) {
        active = on
        if (!on) halt()
        updateSubscription()
        if (on) requestFrame()
    }

    fun setWriting(on: Boolean) {
        writing = on
        if (on) halt() else requestFrame()
    }

    private var dustX = Float.NaN
    private var dustY = Float.NaN
    private var dustPressure = 0f
    private var toDust = 0f
    private var dustCount = 0
    private var dustOwner: Any? = null

    fun startGraphite() {
        dustOwner = Any()
        dustX = Float.NaN
        dustY = Float.NaN
        dustPressure = 0f
        toDust = 0f
        dustCount = 0
    }

    fun stopGraphite(cancel: Boolean) {
        if (cancel) dustOwner?.let(::discard)
        dustOwner = null
    }

    fun graphitePoint(x: Float, y: Float, pressure: Float, lead: Lead, radius: Float) {
        val owner = dustOwner ?: return
        val p = if (pressure.isFinite()) pressure.coerceIn(0f,1f) else 0f
        if (dustX.isNaN()) { dustX = x; dustY = y; dustPressure = p; return }
        val dx = x-dustX
        val dy = y-dustY
        val distance = hypot(dx,dy)
        nudge(dustX,dustY,x,y,radius.coerceAtLeast(.38f*dp),p)
        if (distance > .01f && dustCount < 62) {
            val strength = when (lead) { Lead.H -> .72f; Lead.HB -> 1f; Lead.B -> 1.24f }
            val ux = dx/distance
            val uy = dy/distance
            var at = toDust
            var emitted = false
            while (at <= distance && dustCount < 62) {
                val pNow = dustPressure+(p-dustPressure)*(at/distance)
                if (pNow < .62f) { at += dp*1.5f; continue }
                val force = ((pNow-.62f)/.38f).coerceIn(0f,1f)
                val side = if (random.nextBoolean()) 1f else -1f
                val offset = side*(maxOf(radius,dp*.35f) + dp*(.46f + random.nextFloat()*1.25f))
                val r = dp*(.15f+.18f*force+.10f*random.nextFloat())
                val xx = dustX + ux*at
                val yy = dustY + uy*at
                add(grain(xx-uy*offset,yy+ux*offset,r,true,(.48f+.46f*force)*strength,0f,owner))
                if (force > .55f && random.nextInt(4) == 0) {
                    add(grain(xx+uy*offset*.88f,yy-ux*offset*.88f,r*.59f,true,.54f,0f,owner))
                }
                emitted = true
                dustCount++
                at += dp*((13f-6.3f*force)/strength + random.nextFloat()*7f)/1.30f
            }
            toDust = (at-distance).coerceAtLeast(0f)
            if (emitted) changed()
        }
        dustX = x; dustY = y; dustPressure = p
    }

    /** A swept contact patch moves only grains crossed by the physical tip. */
    fun nudge(x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, pressure: Float) {
        if (grains.isEmpty()) return
        val dx = x1-x0
        val dy = y1-y0
        val length2 = dx*dx+dy*dy
        if (length2 < .04f*dp*dp) return
        val length = sqrt(length2)
        val ux = dx/length
        val uy = dy/length
        val p = if (pressure.isFinite()) pressure.coerceIn(0f,1f) else .3f
        var moved = false
        val iter = grains.iterator()
        while (iter.hasNext()) {
            val g = iter.next()
            // Reject most grains before doing segment projection.
            val contact = radius + g.r * if (g.dust) .7f else 1.15f
            if (g.x < minOf(x0,x1)-contact || g.x > maxOf(x0,x1)+contact ||
                g.y < minOf(y0,y1)-contact || g.y > maxOf(y0,y1)+contact) continue
            if (g.dust && p < .25f+g.grip*.34f) continue
            val progress = (((g.x-x0)*dx+(g.y-y0)*dy)/length2).coerceIn(0f,1f)
            val ox = g.x-(x0+dx*progress)
            val oy = g.y-(y0+dy*progress)
            val d2 = ox*ox+oy*oy
            if (d2 >= contact*contact) continue
            val cross = -uy*ox+ux*oy
            val side = if (abs(cross) > .035f*dp) if (cross > 0) 1f else -1f
                else if (g.roll >= 0f) 1f else -1f
            val gap = contact-sqrt(d2)
            val slip = if (g.dust) .22f+.30f*p else .80f+.28f*p
            val lateral = side*(gap+g.r*.40f)*slip
            val drag = minOf(length,g.r*1.35f)*slip*.45f
            g.x += -uy*lateral+ux*drag
            g.y += ux*lateral+uy*drag
            if (!g.dust) g.angle += side*(4f+abs(lateral)/dp*12f)
            val edge = 2f*g.r
            if (g.x < -edge || g.y < -edge || g.x > width+edge || g.y > height+edge) iter.remove()
            moved = true
        }
        if (moved) changed()
    }

    fun discard(owner: Any) {
        if (grains.removeAll { it.owner === owner }) changed()
    }

    fun rubber(x: Float, y: Float, directionX: Float, directionY: Float, pigment: Float, owner: Any) {
        val length = hypot(directionX, directionY)
        val dx = if (length > .01f) directionX / length else 1f
        val dy = if (length > .01f) directionY / length else 0f
        val side = if (random.nextBoolean()) 1f else -1f
        val across = side * (1.1f + random.nextFloat() * 2.9f) * dp
        val rear = random.nextFloat() * 2.1f * dp
        val u = random.nextFloat()
        val r = dp * (.20f + u*u * .55f)
        val angle = atan2(dy,dx) * 57.29578f + signed() * 44f
        val g = grain(x-dx*rear-dy*across, y-dy*rear+dx*across, r, false,
            .31f + pigment * .59f, angle, owner)
        add(g)
        if (pigment > .45f && random.nextInt(5) == 0)
            add(grain(g.x + signed()*r*2f, g.y + signed()*r*1.6f, r*.52f, true, .56f, angle, owner))
        changed()
    }

    private fun grain(x: Float, y: Float, r: Float, dust: Boolean, pickup: Float, angle: Float, owner: Any?): Grain {
        // Uneven angular aggregates. Only a few chips have a folded shape.
        val folded = !dust && random.nextInt(5) == 0
        val stretch = if (dust) .76f + random.nextFloat() * .52f else .85f + random.nextFloat() * .82f
        val n = 5 + random.nextInt(3)
        val outline = Path()
        for (i in 0 until n) {
            val a = i * (2.0 * Math.PI / n) + signed() * .14
            val rad = if (folded && i == 2) .36f else .64f + random.nextFloat() * .48f
            val xx = cos(a).toFloat() * r * stretch * rad
            val yy = sin(a).toFloat() * r * rad * if (folded) .53f else .78f
            if (i == 0) outline.moveTo(xx,yy) else outline.lineTo(xx,yy)
        }
        outline.close()
        val grip = if (dust) .41f + random.nextFloat() * .40f else .22f + random.nextFloat() * .36f
        return Grain(x,y,r,outline,dust,pickup.coerceIn(0f,1f),grip,angle,signed(),owner)
    }

    private fun signed() = random.nextFloat() * 2f - 1f
    private fun add(grain: Grain) {
        if (grain.x !in 0f..width || grain.y !in 0f..height) return
        if (grains.size >= 420) grains.removeAt(0)
        grains.add(grain)
    }
    private fun changed() {
        updateSubscription()
        requestFrame()
        redraw()
    }

    private fun redraw() {
        zoomInk.discardDisplayList()
        invalidate()
    }

    private val clip = android.graphics.Rect()

    fun drawZoomed(canvas: Canvas) {
        if (grains.isEmpty()) return
        if (!canvas.isHardwareAccelerated || width < 1f || height < 1f) {
            draw(canvas)
            return
        }
        if (!zoomInk.hasDisplayList()) {
            zoomInk.setPosition(0,0,width.toInt(),height.toInt())
            val target = zoomInk.beginRecording()
            try { draw(target) } finally { zoomInk.endRecording() }
        }
        canvas.drawRenderNode(zoomInk)
    }

    fun draw(canvas: Canvas) {
        if (grains.isEmpty() || !canvas.getClipBounds(clip)) return
        val tint = paper
        fun mix(base: Int, pigment: Int, fraction: Float) =
            ((base + (pigment - base) * fraction) * brightness).roundToInt().coerceIn(0,255)
        for (g in grains) {
            val edge = 2.5f * g.r
            if (g.x + edge < clip.left || g.x - edge > clip.right ||
                g.y + edge < clip.top || g.y - edge > clip.bottom) continue
            canvas.save()
            canvas.translate(g.x,g.y)
            canvas.rotate(g.angle)
            if (!g.dust && g.r > .39f * dp) {
                paint.color = 0x40312118
                canvas.save()
                canvas.translate(g.r*.23f,g.r*.35f)
                canvas.drawPath(g.shape,paint)
                canvas.restore()
            }
            val f = if (g.dust) .42f + .38f*g.pickup else .39f + .34f*g.pickup
            val p = if (g.dust) 0xff38312c.toInt()
                else Color.rgb((187-85*g.pickup).toInt(),(175-81*g.pickup).toInt(),(160-76*g.pickup).toInt())
            paint.color = Color.argb(if (g.dust) 188 else 232,
                mix(Color.red(tint),Color.red(p),f),
                mix(Color.green(tint),Color.green(p),f),mix(Color.blue(tint),Color.blue(p),f))
            canvas.drawPath(g.shape,paint)
            canvas.restore()
        }
    }

    fun clear() { grains.clear(); halt(); changed() }
    fun close() { active = false; clear() }

    private fun updateSubscription() {
        val should = active && grains.isNotEmpty() && orientation != null
        if (should == listening) return
        sensorReady = false
        gx = 0f; gy = 0f; gz = 9.81f
        listening = should && manager?.registerListener(this,orientation,SensorManager.SENSOR_DELAY_GAME) == true
        if (listening && linear != null) manager?.registerListener(this,linear,SensorManager.SENSOR_DELAY_GAME)
        if (!should) manager?.unregisterListener(this)
    }

    private fun halt() {
        if (framePending) frames.removeFrameCallback(frame)
        framePending = false
        time = 0L
        for (g in grains) { g.vx = 0f; g.vy = 0f }
    }

    private fun requestFrame() {
        if (!active || writing || framePending || grains.isEmpty()) return
        if (grains.any { it.vx != 0f || it.vy != 0f ||
                hypot(gx,gy) > it.grip * abs(gz).coerceAtLeast(.7f) }) {
            framePending = true
            frames.postFrameCallback(frame)
        }
    }

    private fun advance(now: Long) {
        framePending = false
        if (!active || writing || grains.isEmpty()) { time = 0; return }
        val dt = if (time == 0L) 1f/60f else ((now-time) / 1e9f).coerceIn(.001f,.032f)
        time = now
        val tangential = hypot(gx,gy)
        val normal = abs(gz).coerceAtLeast(.7f)
        val acceleration = 51f * dp
        val iter = grains.iterator()
        var changed = false
        while (iter.hasNext()) {
            val g = iter.next()
            val speed = hypot(g.vx,g.vy)
            val staticThreshold = normal*g.grip
            if (speed < 1.4f*dp && tangential <= staticThreshold) {
                g.vx = 0f; g.vy = 0f
                continue
            }
            val ux = if (speed > .01f) g.vx/speed else gx/tangential.coerceAtLeast(.01f)
            val uy = if (speed > .01f) g.vy/speed else gy/tangential.coerceAtLeast(.01f)
            val friction = normal*g.grip*.67f
            val vx = g.vx+(gx-ux*friction)*acceleration*dt
            val vy = g.vy+(gy-uy*friction)*acceleration*dt
            if (vx*ux+vy*uy < 0f && tangential <= staticThreshold) {
                g.vx = 0f; g.vy = 0f
            } else {
                val damp = (1f+dt*(if (g.dust) 2.25f else 1.42f))
                val limit = minOf(1f, 410f*dp/hypot(vx,vy).coerceAtLeast(.01f))
                g.vx = vx/damp*limit; g.vy = vy/damp*limit
            }
            g.x += g.vx*dt
            g.y += g.vy*dt
            g.angle += if (g.dust) 0f else g.roll * hypot(g.vx,g.vy) / dp * dt * 1.2f
            val edge = 2f*g.r
            if (g.x < -edge || g.y < -edge || g.x > width+edge || g.y > height+edge) iter.remove()
            changed = true
        }
        if (grains.isEmpty()) updateSubscription()
        if (changed) redraw()
        requestFrame()
        if (!framePending) time = 0
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (!active || e.values.size < 3) return
        val x = e.values[0]
        val y = e.values[1]
        val z = e.values[2]
        if (e.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION) {
            val kick = hypot(x,y)
            if (!writing && kick > 13f && kick > abs(z) &&
                e.timestamp-lastKick > 170_000_000L) {
                lastKick = e.timestamp
                for (g in grains) {
                    val scale = (if (g.dust) 2.5f else 5.5f) * dp
                    g.vx -= x*scale
                    g.vy += y*scale
                }
                requestFrame()
            }
            return
        }
        val a = if (!sensorReady) 1f else if (gravitySensor != null) .29f else .075f
        sensorReady = true
        // Android axes: x right, y up, normal out. Gravity here is support force.
        gx += (-x-gx)*a
        gy += (y-gy)*a
        gz += (z-gz)*a
        requestFrame()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
