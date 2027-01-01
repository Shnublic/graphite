package io.github.shnublic.grafit

import android.content.Context
import android.graphics.*
import android.view.View
import androidx.ink.brush.Brush
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke

// Retain the lead chosen at pen-down. Changing stock changes only the texture IDs.
internal data class Mark(val lead: Lead, val stroke: Stroke,
                         val erasures: List<Erasure> = emptyList()) {
    val extent by lazy(LazyThreadSafetyMode.NONE) { stroke.shape.computeBoundingBox() }

    fun on(stock: SurfacePaper) = copy(stroke = using(stock.pencils.getValue(lead)))

    // Only the pigment colour or texture changes, never the recorded geometry.
    fun using(brush: Brush) = if (brush == stroke.brush) stroke
        else Stroke(brush, stroke.inputs, stroke.shape)
}

internal class SheetView(context: Context, private val renderer: CanvasStrokeRenderer,
                         first: SurfacePaper) : View(context) {
    // Ink and the BitmapShader share one page transform. Light samples viewport pixels.
    private val transform = Matrix()
    val inverse = Matrix()
    private val bounds = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private lateinit var texture: BitmapShader
    private val light = RuntimeShader("""
        uniform shader paper;
        uniform float2 viewport;
        uniform float2 origin;
        uniform float power;
        uniform float canvasLevel;
        uniform float exposure;
        uniform float temperature;
        uniform float3 spot;
        float3 lift(float3 raw, float3 room) {
            float3 shoulder = raw / room;
            return raw * inversesqrt(1.0 + shoulder * shoulder);
        }
        half4 main(float2 p) {
            float3 base = paper.eval(p).rgb;
            if (power == 0.0) return half4(base * canvasLevel, 1.0);
            float2 d = ((p-origin) / viewport - float2(0.38,0.26)) / float2(0.80,0.69);
            float falloff = exp(-1.72 * dot(d,d));
            float shade = 0.073 * (1.0 - falloff);
            float2 r = (p - spot.xy) / (min(viewport.x,viewport.y) * float2(0.33,0.225));
            float pool = spot.z * exp(-dot(r,r));
            float3 tint = mix(float3(1.34,0.98,0.55),float3(0.66,1.02,1.45),temperature);
            float3 room = max(float3(0.001), (1.0 - base) * 0.82);
            float3 pigment = base * tint * exposure;
            float3 fixedLight = lift(pigment * (0.055 * falloff), room);
            float3 background = base + power * (fixedLight - base * shade);
            float3 combined = lift(pigment * (0.055 * falloff + 0.185 * pool), room);
            // Twice the measured 0.4 delta. Reserve highlight detail before dimming.
            float3 delta = 2.0 * power * max(combined - fixedLight, float3(0.0));
            float3 headroom = max(1.0 - background, float3(0.001));
            float3 excess = max(delta - 0.55 * headroom, float3(0.0));
            delta -= excess * excess / (excess + 0.35 * headroom);
            return half4(background * canvasLevel + delta, 1.0);
        }
    """.trimIndent())
    val penLight = PenLight(this)
    val debris = PageDebris(context) { invalidate() }
    private lateinit var peak: Bitmap
    private var pigment: PigmentMap? = null
    private val history = SheetHistory()
    private val cuts get() = history.cuts
    val canRedo get() = history.canRedo
    val canUndo get() = history.canUndo
    private var erasing: Erasure? = null
    private val waiting = ArrayList<Erasure>()
    private val point = FloatArray(2)
    private val dp = context.resources.displayMetrics.density
    private val cursor = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = .52f * dp
        color = 0x684d4439
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        debris.setActive(isVisible)
    }

    fun rub(x: Float, y: Float, pressure: Float, emit: Boolean = true, smudging: Boolean = false,
            historical: Boolean = false) {
        point[0] = x
        point[1] = y
        inverse.mapPoints(point)
        val current = erasing
        if (current == null) {
            erasing = Erasure(dp,point[0],point[1],pressure,smudging)
        } else {
            // ACTION_UP commonly reports zero force; keep the last contact profile.
            val force = if (emit) eraserForce(pressure) else current.last.force
            val next = Erasure.Sample(point[0],point[1],force)
            if (emit) {
                if (!current.smudging)
                    debris.nudge(current.last.x,current.last.y,next.x,next.y,current.radius(force)*.72f,force)
                if (!current.smudging && marks.isNotEmpty()) coverage().trail(current,next,debris)
            }
            if (next != current.last) current.samples.add(next)
        }
        if (!historical) invalidate()
    }

    private fun coverage() = pigment ?: PigmentMap(docWidth,docHeight,dp,renderer,peak).also {
        marks.forEach(it::add)
        pigment = it
    }

    fun graphitePoint(x: Float, y: Float, pressure: Float, lead: Lead, radius: Float) {
        point[0] = x; point[1] = y
        inverse.mapPoints(point)
        debris.graphitePoint(point[0],point[1],pressure,lead,radius)
    }

    // The dry Ink callback can arrive after the next erase pass has finished.
    // Preview immediately, but apply only after its preceding pencil stroke.
    fun endRub(cancel: Boolean, pending: MutableList<Erasure>?) {
        val rub = erasing ?: return
        erasing = null
        if (cancel) debris.discard(rub)
        else {
            if (pending == null) commit(rub)
            else {
                waiting.add(rub)
                pending.add(rub)
            }
        }
        invalidate()
    }

    fun commit(rub: Erasure) {
        waiting.remove(rub)
        if (marks.isEmpty() || !coverage().apply(rub)) return
        history.commit(rub)
        onEdit()
        dirty(marks.lastIndex)
    }

    var temperature = 0
        set(value) {
            field = value
            light.setFloatUniform("temperature",value/100f)
            if (level > 0) invalidate()
        }

    fun spot(x: Float, y: Float, strength: Float) {
        light.setFloatUniform("spot",x,y,strength)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        penLight.reset()
        debris.close()
        erasedPreview.discardDisplayList()
        super.onDetachedFromWindow()
    }

    private var paperColor = first.sheet.getPixel(12,12)
    private var pencils = first.pencils
    private var display = pencils
    fun pencil(lead: Lead) = display.getValue(lead)

    private fun updatePigment() {
        display = if (brightness == 100) pencils else pencils.mapValues { (lead, brush) ->
            fun dim(channel: Int) = (channel * brightness + 50) / 100
            val c = lead.graphite
            brush.copyWithColorIntArgb(Color.rgb(dim(Color.red(c)),dim(Color.green(c)),dim(Color.blue(c))))
        }
    }

    var brightness = 100
        set(value) {
            val next = value.coerceIn(50,100)
            if (next == field) return
            field = next
            debris.appearance(paperColor,field)
            light.setFloatUniform("canvasLevel",field/100f)
            updatePigment()
            dirty(0)
        }

    var level = 0
        set(value) {
            field = value
            if (value == 0) penLight.reset()
            light.setFloatUniform("power", value / 100f)
            invalidate()
        }
    private var docWidth = 0
    private var docHeight = 0
    private val marks get() = history.marks
    private class Batch(index: Int) {
        val node = RenderNode("ink-$index")
        var dirtyBounds = true
        val bounds = RectF()
    }
    private val groups = ArrayList<Batch>()
    private val rubBounds = RectF()
    private val groupSize = 24
    private var recordedZoom = 1f
    private var zooming = false
    private val erasedPreview = RenderNode("erased-ink-pinch").apply {
        setUseCompositingLayer(true,null)
    }
    val hasMarks get() = marks.isNotEmpty()

    init {
        light.setFloatUniform("canvasLevel",1f)
        setPaper(first, emptyList())
    }

    fun snapshot() = marks.toList()

    fun setPaper(paper: SurfacePaper, replacement: List<Mark>) {
        peak = paper.textures.getValue("${paper.stock.file}/peak")
        pencils = paper.pencils
        paperColor = paper.sheet.getPixel(12,12)
        debris.appearance(paperColor,brightness)
        updatePigment()
        light.setFloatUniform("exposure", if (paper.stock == Stock.CREAM) .32f else 1f)
        texture = BitmapShader(paper.sheet, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        texture.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        updateShader()
        history.replace(replacement)
        pigment = null
        dirty(0)
    }

    fun append(newMarks: List<Mark>) {
        if (newMarks.isEmpty()) return
        val from = marks.size
        history.append(newMarks)
        onEdit()
        pigment?.let { map -> newMarks.forEach(map::add) }
        dirty(from)
    }

    fun composite(edit: Erasure) {
        if (hasMarks) { history.commit(edit); changed(marks.lastIndex) }
    }
    var onEdit = {}
    var ruling = 0
    var ground: Bitmap? = null
    fun clearSheet() {
        history.clear()
        changed(0)
    }

    fun undo(paper: SurfacePaper) = changed(history.undo { it.on(paper) })
    fun redo(paper: SurfacePaper) = changed(history.redo { it.on(paper) })

    private fun changed(index: Int) {
        onEdit()
        pigment = null
        debris.clear()
        dirty(index)
    }

    private fun dirty(index: Int) {
        erasedPreview.discardDisplayList()
        val required = (marks.size + groupSize - 1) / groupSize
        while (groups.size > required) groups.removeAt(groups.lastIndex)
        for (i in index / groupSize until groups.size) {
            groups[i].node.discardDisplayList()
            groups[i].dirtyBounds = true
        }
        while (groups.size < required) groups.add(Batch(groups.size))
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        penLight.reset()
    }

    private fun updateShader() {
        texture.setLocalMatrix(transform)
        light.setInputShader("paper", texture)
    }

    private val lightViewport = RectF()
    fun place(page: Viewport) {
        val layoutChanged = lightViewport.left != page.left || lightViewport.top != page.top ||
            lightViewport.right != page.windowWidth || lightViewport.bottom != page.windowHeight
        if (layoutChanged) {
            lightViewport.set(page.left,page.top,page.windowWidth,page.windowHeight)
            light.setFloatUniform("viewport",maxOf(page.windowWidth,1f),maxOf(page.windowHeight,1f))
            light.setFloatUniform("origin",page.left,page.top)
            docWidth = page.width.toInt()
            docHeight = page.height.toInt()
            debris.configure(docWidth,docHeight)
        }
        if (!layoutChanged && bounds.left == page.x && bounds.top == page.y &&
            bounds.width() > 0f && bounds.right == page.x + page.width*page.scale &&
            bounds.bottom == page.y + page.height*page.scale) return
        transform.setScale(page.scale, page.scale)
        transform.postTranslate(page.x, page.y)
        check(transform.invert(inverse))
        bounds.set(0f,0f,page.width,page.height)
        transform.mapRect(bounds)
        updateShader()
        invalidate()
    }

    // Scale existing display lists during pinch. Refresh Ink edge antialiasing just
    // once after release. Pan and lamp adjustments never re-record the dry strokes.
    fun moveDuringZoom(page: Viewport) {
        zooming = true
        place(page)
    }

    fun settle(page: Viewport) {
        if (zooming) {
            zooming = false
            erasedPreview.discardDisplayList()
            invalidate()
        }
        if (kotlin.math.abs(recordedZoom-page.scale) > .0001f) {
            recordedZoom = page.scale
            groups.forEach { it.node.discardDisplayList() }
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        paint.shader = if (level == 0 && brightness == 100) texture else light
        canvas.drawRect(bounds, paint)
        canvas.save()
        canvas.clipRect(bounds)
        canvas.concat(transform)
        backgroundLayer(canvas,docWidth,docHeight,ruling,ground,brightness)
        val liveCuts = erasing != null || waiting.isNotEmpty()
        if (zooming && cuts > 0 && !liveCuts && canvas.isHardwareAccelerated &&
            docWidth in 1..4096 && docHeight in 1..4096 && docWidth*docHeight <= 6_000_000) {
            // Keep DST_OUT away from the paper. HWUI can reuse this dry,
            // page-resolution composite while its outer transform changes.
            if (!erasedPreview.hasDisplayList()) {
                erasedPreview.setPosition(0,0,docWidth,docHeight)
                val target = erasedPreview.beginRecording()
                try { drawCached(target) } finally { erasedPreview.endRecording() }
            }
            canvas.drawRenderNode(erasedPreview)
        } else {
            val isolate = cuts > 0 || liveCuts
            if (isolate) canvas.saveLayer(null, null)
            if (!canvas.isHardwareAccelerated) {
                for (mark in marks) drawMark(canvas, mark)
            } else drawCached(canvas)
            for (rub in waiting) rub.draw(canvas)
            erasing?.let {
                if (marks.isNotEmpty()) coverage().preview(it)
                it.draw(canvas)
            }
            if (isolate) canvas.restore()
        }
        if (zooming) debris.drawZoomed(canvas) else debris.draw(canvas)
        erasing?.let { canvas.drawCircle(point[0], point[1], it.radius, cursor) }
        canvas.restore()
    }

    private fun drawMark(canvas: Canvas, mark: Mark) {
        renderer.draw(canvas, mark.using(pencil(mark.lead)), transform)
        for (rub in mark.erasures) rub.draw(canvas)
    }

    private fun drawCached(canvas: Canvas) {
        // Cache draw commands in small batches. Live ink has its own authoring view.
        for (start in marks.indices step groupSize) {
            val index = start / groupSize
            val batch = groups[index]
            val end = minOf(start + groupSize, marks.size)
            if (batch.dirtyBounds) {
                batch.bounds.setEmpty()
                for (i in start until end) {
                    val mark = marks[i]
                    mark.extent?.let {
                        // Allow the Ink renderer's screen-pixel antialias fringe at 75%.
                        batch.bounds.union(it.xMin-4f,it.yMin-4f,it.xMax+4f,it.yMax+4f)
                    }
                    // Cuts can affect older overlapping strokes, even outside this mark.
                    for (rub in mark.erasures) {
                        rub.bounds(rubBounds)
                        batch.bounds.union(rubBounds)
                    }
                }
                batch.dirtyBounds = false
            }
            if (canvas.quickReject(batch.bounds)) continue
            val node = batch.node
            if (!node.hasDisplayList()) {
                node.setPosition(0, 0, docWidth, docHeight)
                val target = node.beginRecording()
                try {
                    for (i in start until end)
                        drawMark(target, marks[i])
                } finally { node.endRecording() }
            }
            canvas.drawRenderNode(node)
        }
    }
}
