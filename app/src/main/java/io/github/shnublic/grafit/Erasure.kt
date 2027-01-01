package io.github.shnublic.grafit

import android.graphics.*
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import kotlin.math.*

internal class Erasure(private val dp: Float, x: Float, y: Float, pressure: Float,
                       val smudging: Boolean = false) {
    internal data class Sample(val x: Float, val y: Float, val force: Float)
    val samples = ArrayList<Sample>().apply { add(Sample(x,y,eraserForce(pressure))) }
    val last get() = samples.last()
    val radius get() = radius(last.force)
    fun radius(force: Float) = dp*(4.6f+1.8f*force)*(if (smudging) 1.35f else 1f)
    var toProbe = 0f
    var toChip = 0f
    var chips = 0
    val swept = HashSet<Int>()
    private val scale = GRID/dp
    private var field: RubField? = null
    private var generation = -1
    private var processed = 0
    private val footprint = RectF()
    private val cutPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.DST_OUT }
    private val inkPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    // ARGB avoids the expensive A8 tint path on the software contact surface.
    class Patch(val box: RectF, val cut: Bitmap = Bitmap.createBitmap(TILE,TILE,Bitmap.Config.ARGB_8888)) {
        var ink: Bitmap? = null
    }
    val patches = ArrayList<Patch>()
    private var cutPixels: IntArray? = IntArray(TILE*TILE)
    private var inkPixels: IntArray? = IntArray(TILE*TILE)

    fun update(grid: ContactGrid, version: Int) {
        // Only a late handoff from Ink or another queued edit invalidates the source.
        if (generation != version) {
            field = RubField(grid,smudging)
            generation = version
            processed = 0
            patches.clear()
            footprint.setEmpty()
        }
        val destination = checkNotNull(field)
        while (processed < samples.size) {
            val b = samples[processed]
            if (smudging) {
                destination.stamp(b.x*scale,b.y*scale,radius(b.force)*scale,b.force,0f,0f)
                processed++
                continue
            }
            val a = samples[max(0,processed-1)]
            val dx = b.x-a.x
            val dy = b.y-a.y
            val len = hypot(dx,dy)
            val steps = max(1,ceil(len/dp).toInt())
            val ux = if (len>0f) dx/len else 0f
            val uy = if (len>0f) dy/len else 0f
            for (i in 1..steps) {
                val t = i.toFloat()/steps
                val p = a.force+(b.force-a.force)*t
                destination.stamp((a.x+dx*t)*scale,(a.y+dy*t)*scale,radius(p)*scale,p,ux,uy)
            }
            processed++
        }
    }

    private fun flush(commit: PigmentMap? = null) {
        val active = field ?: return
        if (!active.touched) return
        val tiles = active.tiles
        val cut = checkNotNull(cutPixels)
        val ink = checkNotNull(inkPixels)
        for (i in tiles.indices) {
            val tile = tiles[i]
            if (!tile.dirty && commit == null) continue
            tile.encode(cut,ink)
            commit?.write(tile,cut,ink)
            if (!tile.dirty) continue
            if (i == patches.size) {
                val box = RectF(tile.left/scale,tile.top/scale,
                    (tile.left+TILE)/scale,(tile.top+TILE)/scale)
                footprint.union(box)
                patches.add(Patch(box))
            }
            val patch = patches[i]
            patch.cut.setPixels(cut,0,TILE,0,0,TILE,TILE)
            if (tile.incoming) {
                if (patch.ink == null) patch.ink = Bitmap.createBitmap(TILE,TILE,Bitmap.Config.ARGB_8888)
                patch.ink!!.setPixels(ink,0,TILE,0,0,TILE,TILE)
            }
            tile.dirty = false
        }
    }

    fun freeze(commit: PigmentMap): Boolean {
        flush(commit)
        field = null
        cutPixels = null
        inkPixels = null
        samples.clear()
        swept.clear()
        return patches.isNotEmpty()
    }

    fun restore(parts: List<Patch>) {
        patches.addAll(parts)
        parts.forEach { footprint.union(it.box) }
        cutPixels = null; inkPixels = null; samples.clear()
    }

    fun bounds(out: RectF) { out.set(footprint) }

    fun draw(canvas: Canvas) {
        flush()
        for (patch in patches) {
            canvas.drawBitmap(patch.cut,null,patch.box,cutPaint)
            patch.ink?.let { canvas.drawBitmap(it,null,patch.box,inkPaint) }
        }
    }
}

// Sample the same CPU texture as the pencil. Cache a small block per map,
// independently of zoom, light and GPU rendering.
private class PaperGrain(val peak: Bitmap, val pitch: Float) : Grain {
    private val block = IntArray(64*64)
    private var left = -64
    private var top = -64
    override fun at(x: Int, y: Int): Float {
        val u = ((x+.5f)*pitch).toInt()%peak.width
        val v = ((y+.5f)*pitch).toInt()%peak.height
        if (u-left !in 0..63 || v-top !in 0..63) {
            left = (u-32).coerceIn(0,peak.width-64)
            top = (v-32).coerceIn(0,peak.height-64)
            peak.getPixels(block,0,64,left,top,64,64)
        }
        return .60f+(block[(v-top)*64+u-left] ushr 24)*.00225f
    }
}

internal class PigmentMap(width: Int, height: Int, private val dp: Float,
                          private val renderer: CanvasStrokeRenderer, peak: Bitmap? = null) {
    private val bitmap = Bitmap.createBitmap(ceil(width*GRID/dp).toInt(),ceil(height*GRID/dp).toInt(),
        Bitmap.Config.ARGB_8888)
    private val transform = Matrix().apply { setScale(GRID/dp,GRID/dp) }
    private val canvas = Canvas(bitmap).apply { concat(transform) }
    private val grid = ContactGrid(bitmap.width,bitmap.height,peak?.let { PaperGrain(it,dp/GRID) }) { pixels,x,y,w,h ->
        bitmap.getPixels(pixels,0,TILE,x,y,w,h)
    }
    private var version = 0
    fun add(mark: Mark) {
        renderer.draw(canvas,mark.stroke,transform)
        for (rub in mark.erasures) rub.draw(canvas)
        grid.invalidate()
        version++
    }

    fun preview(rub: Erasure) = rub.update(grid,version)

    fun apply(rub: Erasure): Boolean {
        preview(rub)
        if (!rub.freeze(this)) return false
        version++
        return true
    }

    // The map needs only opacity. Apply the same two Porter-Duff steps directly
    // to the cached contact cells, also updating the bitmap for future pencil input.
    fun write(tile: RubTile, cut: IntArray, ink: IntArray) {
        val pixels = grid.pixels(tile.left,tile.top)
        for (i in pixels.indices) {
            val a = pixels[i] ushr 24
            val left = (a*(255-(cut[i] ushr 24))+127)/255
            val deposit = ink[i] ushr 24
            pixels[i] = (deposit + (left*(255-deposit)+127)/255) shl 24
        }
        bitmap.setPixels(pixels,0,TILE,tile.left,tile.top,
            min(TILE,grid.width-tile.left),min(TILE,grid.height-tile.top))
    }

    // Keep the 0.6.5 crumb spacing, ownership, pressure scaling and cap. Average
    // the finer contact grid into the original 1 dp probes used by the physics.
    private inline fun contact(x: Float,y: Float,radius: Float,hit: (Int,Int) -> Unit) {
        val u = x/dp
        val v = y/dp
        val r = radius/dp
        val stride = (grid.width+1)/2
        for (j in max(0,(v-r).toInt())..min((grid.height-1)/2,(v+r).toInt()))
            for (i in max(0,(u-r).toInt())..min((grid.width-1)/2,(u+r).toInt())) {
                val dx = i+.5f-u
                val dy = j+.5f-v
                if (dx*dx+dy*dy > r*r) continue
                val a = 2*i
                val b = 2*j
                val c = min(a+1,grid.width-1)
                val d = min(b+1,grid.height-1)
                val alpha = (grid.alpha(a,b)+grid.alpha(c,b)+grid.alpha(a,d)+grid.alpha(c,d))/4
                if (alpha > 22) hit(j*stride+i,alpha)
            }
    }

    fun trail(rub: Erasure, next: Erasure.Sample, debris: PageDebris) {
        val previous = rub.last
        val dx = next.x-previous.x
        val dy = next.y-previous.y
        val length = hypot(dx,dy)
        if (length < .01f || rub.chips >= 21) return
        val ux = dx/length
        val uy = dy/length
        var distance = rub.toProbe
        while (distance <= length && rub.chips < 21) {
            val sx = previous.x+ux*distance
            val sy = previous.y+uy*distance
            val force = previous.force+(next.force-previous.force)*(distance/length)
            val radius = rub.radius(force)
            if (distance >= rub.toChip) {
                var mass = 0
                var peak = 0
                contact(sx,sy,radius) { key,alpha ->
                    if (key !in rub.swept) {
                        mass += alpha-22
                        peak = maxOf(peak,alpha)
                    }
                }
                if (mass > 45) {
                    contact(sx,sy,radius) { key,_ -> rub.swept.add(key) }
                    val load = (.55f*peak/255f+minOf(mass/3400f,.45f))*(.36f+.64f*force)
                    debris.rubber(sx-ux*radius*1.04f,sy-uy*radius*1.04f,ux,uy,load,rub)
                    rub.chips++
                    rub.toChip = distance + dp*(18+((rub.chips*11)%17))/1.32f
                }
            }
            distance += dp*1.65f
        }
        rub.toProbe = (distance-length).coerceAtLeast(0f)
        rub.toChip -= length
    }
}
