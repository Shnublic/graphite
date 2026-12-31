package io.github.shnublic.grafit

import kotlin.math.*

// Two contact cells per dp. The document and Ink meshes stay at native resolution.
internal const val GRID = 2
internal const val TILE = 32
internal fun eraserForce(p: Float) = if (p.isFinite()) p.coerceIn(0f,1f) else .5f

internal fun interface Grain { fun at(x: Int, y: Int): Float }

internal class ContactGrid(val width: Int, val height: Int,
                           val grain: Grain? = null,
                           private val read: (IntArray,Int,Int,Int,Int) -> Unit) {
    val columns = (width + TILE - 1) / TILE
    val count = columns * ((height + TILE - 1) / TILE)
    private val cache = arrayOfNulls<IntArray>(count)
    fun invalidate() = cache.fill(null)
    fun pixels(x: Int, y: Int): IntArray {
        val slot = y/TILE*columns + x/TILE
        return cache[slot] ?: IntArray(TILE*TILE).also {
            val l = x/TILE*TILE
            val t = y/TILE*TILE
            read(it,l,t,min(TILE,width-l),min(TILE,height-t))
            cache[slot] = it
        }
    }
    fun alpha(x: Int, y: Int) = pixels(x,y)[y%TILE*TILE+x%TILE] ushr 24
}

// The high byte holds the strongest removal so far. The low 24 bits accumulate
// incoming graphite in fixed point. Each source cell releases only its new share.
internal class RubTile(val left: Int, val top: Int) {
    val cells = IntArray(TILE*TILE)
    var dirty = true
    var incoming = false

    fun encode(cut: IntArray, ink: IntArray) {
        for (i in cells.indices) {
            val removed = cells[i] ushr 24
            val deposit = (((cells[i] and 0xffffff) + 2048) shr 12).coerceAtMost(240)
            // DST_OUT then SRC_OVER. Compensate for coverage of the deposit itself.
            val remaining = 255-deposit
            cut[i] = ((max(0,removed-deposit)*255 + remaining/2)/remaining) shl 24
            ink[i] = (deposit shl 24) or 0x00332d28
        }
    }
}

internal class RubField(private val source: ContactGrid, val smudging: Boolean) {
    private val grid = arrayOfNulls<RubTile>(source.count)
    val tiles = ArrayList<RubTile>()
    var touched = false; private set
    private fun tile(x: Int, y: Int): RubTile {
        val slot = y/TILE*source.columns + x/TILE
        return grid[slot] ?: RubTile(x/TILE*TILE,y/TILE*TILE).also {
            grid[slot] = it
            tiles.add(it)
        }
    }

    private fun put(x: Int, y: Int, mass: Int) {
        if (mass <= 0 || x !in 0 until source.width || y !in 0 until source.height) return
        val t = tile(x,y)
        val i = y%TILE*TILE + x%TILE
        t.cells[i] += min(mass,0xfffff - (t.cells[i] and 0xffffff))
        t.dirty = true
        t.incoming = true
    }

    // Each lane stores alpha lifted along one track through the tip. Step at
    // cell centres, so batching or dwelling never pumps more graphite out.
    private val load = if (smudging) FloatArray(2*half+1) else FloatArray(0)
    private var lastX = Float.NaN
    private var lastY = 0f
    private var lastPressure = 0f
    private var lastRadius = 0f
    private var horizontal = true
    private companion object {
        // Max radius 8.64 dp projected onto a row at 45 degrees.
        const val half = 25
    }

    private fun carry(cx: Float, cy: Float, radius: Float, p: Float) {
        val dx = cx-lastX
        val dy = cy-lastY
        val acrossX = abs(dx) >= abs(dy)
        val start = if (acrossX) lastX else lastY
        val end = if (acrossX) cx else cy
        if (lastX.isFinite() && start != end) {
            val side = if (acrossX) lastY else lastX
            val shift = if (acrossX) dy else dx
            val step = if (end > start) 1 else -1
            val distance = hypot(dx,dy)/abs(end-start)
            if (horizontal != acrossX && dx*dy > 0) load.reverse()
            horizontal = acrossX
            // Half-open intervals assign every crossed cell to exactly one segment.
            var u = if (step > 0) ceil(start-.5f).toInt() else floor(start-.5f).toInt()
            while ((u+.5f-end)*step < 0f) {
                val t = (u+.5f-start)/(end-start)
                val center = side+shift*t
                val force = lastPressure+(p-lastPressure)*t
                val span = (lastRadius+(radius-lastRadius)*t)*distance
                val pickup = 48f+75f*force*(2f-force)
                // Firm contact picks up more and carries it a little farther.
                val release = (.145f-.030f*force)*distance
                val first = floor(center).toInt()-half
                for (i in load.indices) {
                    val v = first+i
                    val x = if (acrossX) u else v
                    val y = if (acrossX) v else u
                    if (x !in 0 until source.width || y !in 0 until source.height) {
                        load[i] = 0f
                        continue
                    }
                    // Release only material accumulated BEFORE this slice. Paper
                    // peaks catch more, leaving less to travel to the next cell.
                    if (load[i] > 0f) {
                        val tooth = source.grain?.at(x,y) ?: 1f
                        val drop = load[i]*release*tooth
                        put(x,y,(drop*4096).roundToInt())
                        load[i] -= drop
                        if (load[i] < 1f) load[i] = 0f
                    }
                    val offset = (v+.5f-center)/span
                    if (abs(offset) >= 1f) continue
                    val alpha = source.alpha(x,y)
                    if (alpha == 0) continue
                    val edge = 1f-offset*offset
                    val removal = (pickup*edge*edge*(3-2*edge)).roundToInt()
                    val lifted = lift(x,y,removal,alpha)
                    load[i] += lifted / 255f
                }
                u += step
            }
        }
        lastX = cx
        lastY = cy
        lastRadius = radius
        lastPressure = p
    }

    private fun lift(x: Int, y: Int, removal: Int, alpha: Int): Int {
        val t = tile(x,y)
        val index = y%TILE*TILE+x%TILE
        val previous = t.cells[index] ushr 24
        if (removal <= previous) return 0
        t.cells[index] = (removal shl 24) or (t.cells[index] and 0xffffff)
        t.dirty = true
        if (alpha > 0) touched = true
        return (removal-previous)*alpha
    }

    fun stamp(cx: Float, cy: Float, radius: Float, pressure: Float, ux: Float, uy: Float) {
        val p = eraserForce(pressure)
        if (smudging) return carry(cx,cy,radius,p)
        val dx = (ux*2f).roundToInt()
        val dy = (uy*2f).roundToInt()
        val weight = if (ux==0f && uy==0f) 0 else (64*(1-p)*(1-p)).roundToInt()
        val strength = 182f + 69f*min(1f,p/.78f)
        val inv = 1f/(radius*radius)
        val x0 = max(0,floor(cx-radius).toInt())
        val x1 = min(source.width,ceil(cx+radius).toInt())
        val y0 = max(0,floor(cy-radius).toInt())
        val y1 = min(source.height,ceil(cy+radius).toInt())
        for (y in y0 until y1) for (x in x0 until x1) {
            val a = x+.5f-cx
            val b = y+.5f-cy
            val d2 = (a*a+b*b)*inv
            if (d2 >= 1f) continue
            val alpha = source.alpha(x,y)
            val edge = min(1f,(1f-d2)*4f)
            val removal = (strength*edge*edge*(3-2*edge)).roundToInt()
            val lifted = lift(x,y,removal,alpha)
            if (lifted > 0) put(x+dx,y+dy,(lifted*weight+32) shr 6)
        }
    }
}
