package io.github.shnublic.grafit

import android.content.Intent
import android.graphics.BitmapFactory
import android.provider.MediaStore.Images.Media
import android.os.SystemClock
import android.view.*
import android.view.MotionEvent.*
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Bundle
import androidx.ink.strokes.StrokeInput
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.FutureTask
import kotlin.math.abs

/** Only on an isolated test installation. Synthetic contacts. The export test creates a PNG. */
class SheetDeviceTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: MainActivity
    private lateinit var sheet: SheetView
    private var start = 0L
    private val origin = IntArray(2)
    private var width = 0f
    private var height = 0f

    private fun <T> ui(block: () -> T): T {
        val work = FutureTask<T> { block() }
        test.runOnMainSync(work)
        return work.get()
    }

    private fun await(label: String, condition: () -> Boolean) {
        repeat(150) {
            if (condition()) return
            SystemClock.sleep(80)
        }
        error("Timeout: $label")
    }

    private fun find(view: View): SheetView? {
        if (view is SheetView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount)
            find(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun launch() {
        val ctx = test.targetContext
        val book=Entry(title="Device test")
        val page=ctx.newPage(book,"Sheet")
        ctx.shelf.put(book);ctx.shelf.put(page)
        val intent = Intent(ctx,MainActivity::class.java).putExtra("page",page.id)
        activity = test.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
        await("first sheet layout") {
            ui {
                val v = find(activity.window.decorView) ?: return@ui false
                sheet = v
                v.getLocationInWindow(origin)
                val frame = (v.parent as View).clipBounds ?: return@ui false
                origin[0] += frame.left
                origin[1] += frame.top
                width = frame.width().toFloat()
                height = frame.height().toFloat()
                width > 0 && height > 0
            }
        }
        test.waitForIdleSync()
    }

    private fun immersive() = ui { (sheet.parent as View).clipBounds == null }

    private fun leaveWriting() {
        await("automatic fullscreen") { immersive() }
        closePanel()
        await("toolbar restored") { !immersive() }
        node(activity.getString(R.string.sheet_actions))
    }

    private fun setSlider(name: String, value: Int) {
        val args = Bundle().apply {
            putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,value.toFloat())
        }
        check(node(name,true).performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,args))
        test.waitForIdleSync()
    }

    private fun node(prefix: String, slider: Boolean = false): AccessibilityNodeInfo {
        var result: AccessibilityNodeInfo? = null
        fun scan(n: AccessibilityNodeInfo?) {
            if (n == null || result != null) return
            if ((!slider || n.rangeInfo != null) &&
                (n.contentDescription?.startsWith(prefix) == true || n.text?.startsWith(prefix) == true))
                result = n
            else for (i in 0 until n.childCount) scan(n.getChild(i))
        }
        await(prefix) { scan(test.uiAutomation.rootInActiveWindow); result != null }
        return result!!
    }

    private fun click(label: String) {
        var target = node(label)
        while (!target.isClickable) target = checkNotNull(target.parent)
        check(target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        test.waitForIdleSync()
    }

    private fun closePanel() {
        test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        test.waitForIdleSync()
    }

    private data class Point(val id: Int, val x: Float, val y: Float, val stylus: Boolean = false,
                             val force: Float = .55f, val button: Boolean = false)
    private fun send(action: Int, vararg points: Point) {
        SystemClock.sleep(18)
        ui {
            val now = SystemClock.uptimeMillis()
            if (action == ACTION_DOWN) start = now
            val types = Array(points.size) { i -> PointerProperties().apply {
                id = points[i].id
                toolType = if (points[i].stylus) TOOL_TYPE_STYLUS else TOOL_TYPE_FINGER
            } }
            val positions = Array(points.size) { i -> PointerCoords().apply {
                x = origin[0] + width*points[i].x
                y = origin[1] + height*points[i].y
                pressure = points[i].force
                setAxisValue(AXIS_TILT,.5f)
            } }
            val source = if (points.any { it.stylus }) InputDevice.SOURCE_STYLUS else InputDevice.SOURCE_TOUCHSCREEN
            val e = MotionEvent.obtain(start,now,action,points.size,types,positions,0,
                if (points.any { it.button }) BUTTON_STYLUS_PRIMARY else 0,1f,1f,0,0,source,0)
            try {
                if (action == ACTION_HOVER_ENTER || action == ACTION_HOVER_MOVE || action == ACTION_HOVER_EXIT)
                    activity.dispatchGenericMotionEvent(e)
                else activity.dispatchTouchEvent(e)
            } finally { e.recycle() }
        }
    }

    private fun startPair(a: Point, b: Point) {
        send(ACTION_DOWN,a)
        send(ACTION_POINTER_DOWN or (1 shl ACTION_POINTER_INDEX_SHIFT),a,b)
    }
    private fun endPair(a: Point, b: Point) {
        send(ACTION_POINTER_UP or (1 shl ACTION_POINTER_INDEX_SHIFT),a,b)
        send(ACTION_UP,a)
    }

    @Test fun pinchPanStylusPalmFitAndUndo() {
        launch()
        try {
            val p = Point(0,.35f,.5f)
            send(ACTION_DOWN,p)
            send(ACTION_MOVE,p.copy(y=.6f))
            send(ACTION_UP,p)
            startPair(p,p.copy(id=1,x=.65f))
            val a = Point(0,.175f,.45f)
            val b = Point(1,.925f,.45f)
            send(ACTION_MOVE,a,b)
            val pen = Point(2,.55f,.45f,true)
            send(ACTION_POINTER_DOWN or (2 shl ACTION_POINTER_INDEX_SHIFT),a,b,pen)
            send(ACTION_POINTER_UP or (2 shl ACTION_POINTER_INDEX_SHIFT),a,b,pen)
            endPair(a,b)
            node(activity.getString(R.string.sheet_actions))
            assertTrue(ui { !sheet.hasMarks && abs(sheet.inverse.mapRadius(1f)-.4f)<.001f })
            val palm = p.copy(id=3,x=.7f,y=.62f)
            startPair(pen,palm)
            send(ACTION_MOVE,pen.copy(x=.57f),palm.copy(y=.7f))
            endPair(pen.copy(x=.59f),palm)
            await("dry stroke") { ui { sheet.hasMarks } }
            val input = ui { sheet.snapshot().single().stroke.inputs.populate(0,StrokeInput()) }
            assertEquals(width/2,input.x,1.5f)
            assertEquals(height/2,input.y,1.5f)
            leaveWriting()
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.light_zoom))
            click(activity.getString(R.string.fit))
            closePanel()
            val corner = floatArrayOf(origin[0].toFloat(),origin[1].toFloat())
            ui { sheet.inverse.mapPoints(corner) }
            assertArrayEquals(floatArrayOf(0f,0f),corner,.1f)
            assertTrue(ui { sheet.snapshot().size == 1 })
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.undo_stroke))
            await("undo") { ui { !sheet.hasMarks } }
        } finally { ui { activity.finish() } }
    }

    @Test fun zoomButtonsAndPaperRoundTripRetainLead() {
        launch()
        try {
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.light_zoom))
            repeat(5) { click(activity.getString(R.string.zoom_in)) }
            closePanel()
            assertEquals(1f/3,ui { sheet.inverse.mapRadius(1f) },.001f)
            val tip = Point(0,.35f,.65f,true)
            send(ACTION_DOWN,tip)
            send(ACTION_MOVE,tip.copy(x=.42f))
            send(ACTION_UP,tip.copy(x=.48f))
            await("first HB") { ui { sheet.hasMarks } }
            fun checkHB() {
                val mark = ui { sheet.snapshot().single() }
                assertEquals(Lead.HB,mark.lead)
                val first = mark.stroke.inputs.populate(0,StrokeInput())
                assertEquals(width*.45f,first.x,1.5f)
                assertEquals(height*.55f,first.y,1.5f)
            }
            checkHB()
            leaveWriting()
            click(activity.getString(R.string.pencil_select, "HB"))
            click("2B")
            node(activity.getString(R.string.pencil_select, "2B"))
            checkHB()
            click(activity.getString(R.string.paper_select, activity.getString(R.string.paper_recycled)))
            click(activity.getString(R.string.paper_watercolor))
            node(activity.getString(R.string.paper_select, activity.getString(R.string.paper_watercolor)))
            checkHB()
            click(activity.getString(R.string.paper_select, activity.getString(R.string.paper_watercolor)))
            click(activity.getString(R.string.paper_recycled))
            node(activity.getString(R.string.paper_select, activity.getString(R.string.paper_recycled)))
            checkHB()
        } finally { ui { activity.finish() } }
    }

    @Test fun immersiveKeepsZoomAndInkOnBack() {
        launch()
        try {
            val pen = Point(0,.42f,.5f,true)
            send(ACTION_HOVER_ENTER,pen)
            send(ACTION_HOVER_MOVE,pen)
            send(ACTION_HOVER_EXIT,pen)
            assertFalse(immersive())
            val initial = ui { android.graphics.Matrix(sheet.inverse) }
            send(ACTION_DOWN,pen)
            await("entered during first stroke") { immersive() }
            test.waitForIdleSync()
            assertEquals(initial,ui { sheet.inverse })
            send(ACTION_MOVE,pen.copy(x=.5f))
            send(ACTION_UP,pen.copy(x=.6f))
            await("dry stroke") { ui { sheet.hasMarks } }
            val inputs = ui { sheet.snapshot().single().stroke.inputs }
            assertEquals(width*.42f,inputs.populate(0,StrokeInput()).x,1.5f)
            assertEquals(width*.6f,inputs.populate(inputs.size-1,StrokeInput()).x,1.5f)
            assertEquals(initial,ui { sheet.inverse })
            leaveWriting()
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.light_zoom))
            repeat(3) { click(activity.getString(R.string.zoom_in)) }
            closePanel()
            val before = ui { android.graphics.Matrix(sheet.inverse) }
            val stroke = ui { sheet.snapshot().single().stroke }
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.fullscreen))
            await("immersive") { immersive() }
            assertEquals(.5f,ui { sheet.inverse.mapRadius(1f) },.001f)
            closePanel()
            await("restored") { !immersive() }
            node(activity.getString(R.string.sheet_actions))
            assertEquals(before,ui { sheet.inverse })
            assertSame(stroke,ui { sheet.snapshot().single().stroke })
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.undo_stroke))
            await("undo") { ui { !sheet.hasMarks } }
        } finally { ui { activity.finish() } }
    }

    @Test fun backDuringFirstStrokeWaitsForInkAndLeavesControlsUsable() {
        launch()
        try {
            val rect = android.graphics.Rect()
            node(activity.getString(R.string.pencil_select, "HB")).getBoundsInScreen(rect)
            val button = Point(0,(rect.centerX()-origin[0])/width,(rect.centerY()-origin[1])/height,true)
            send(ACTION_DOWN,button)
            send(ACTION_UP,button)
            node("2B")
            assertFalse(immersive())
            closePanel()
            val pen = Point(0,.3f,.21f,true)
            send(ACTION_DOWN,pen)
            send(ACTION_MOVE,pen.copy(x=.35f))
            await("auto") { immersive() }
            closePanel()
            assertTrue(immersive())
            send(ACTION_MOVE,pen.copy(x=.48f))
            send(ACTION_UP,pen.copy(x=.5f))
            await("back after dry") { !immersive() && ui { sheet.hasMarks } }
            val stroke = ui { sheet.snapshot().single().stroke }
            assertEquals(width*.50f,stroke.inputs.populate(stroke.inputs.size-1,StrokeInput()).x,1.5f)
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.light_zoom))
            setSlider(activity.getString(R.string.canvas_brightness),75)
            closePanel()
            assertFalse(immersive())
            assertSame(stroke,ui { sheet.snapshot().single().stroke })
        } finally { ui { activity.finish() } }
    }

    @Test fun galleryReceivesWholeSheetWithOffscreenStroke() {
        launch()
        try {
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.light_zoom))
            setSlider(activity.getString(R.string.canvas_brightness),50)
            setSlider(activity.getString(R.string.pen_light),100)
            closePanel()
            val pen = Point(0,.08f,.1f,true)
            send(ACTION_DOWN,pen)
            repeat(12) { send(ACTION_MOVE,pen.copy(x=.08f+it*.01f)) }
            send(ACTION_UP,pen.copy(x=.20f))
            await("dry stroke") { ui { sheet.hasMarks } }
            assertEquals(Lead.HB.graphite, ui { sheet.snapshot().single().stroke.brush.colorIntArgb })
            leaveWriting()
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.light_zoom))
            repeat(5) { click(activity.getString(R.string.zoom_in)) }
            closePanel()
            val resolver = activity.contentResolver
            val startTime = System.currentTimeMillis()
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.save_png))
            var path: android.net.Uri? = null
            await("published PNG") {
                resolver.query(Media.EXTERNAL_CONTENT_URI,arrayOf(Media._ID),
                    "${Media.DISPLAY_NAME} >= ? AND ${Media.DISPLAY_NAME} LIKE ? AND " +
                    "${Media.IS_PENDING}=0 AND ${Media.OWNER_PACKAGE_NAME}=?",
                    arrayOf("Grafit-$startTime","Grafit-%.png",activity.packageName),
                    "${Media._ID} DESC")?.use { cursor ->
                    if (cursor.moveToFirst()) path = android.content.ContentUris.withAppendedId(
                        Media.EXTERNAL_CONTENT_URI,cursor.getLong(0))
                }
                path != null
            }
            val image = resolver.openInputStream(checkNotNull(path)).use {
                checkNotNull(BitmapFactory.decodeStream(it))
            }
            val scale = exportScale(width.toInt(),height.toInt())
            assertEquals(kotlin.math.ceil(width*scale).toInt(),image.width)
            assertEquals(kotlin.math.ceil(height*scale).toInt(),image.height)
            val texture = activity.assets.open("grafit/recycled/sheet.webp").use {
                checkNotNull(BitmapFactory.decodeStream(it))
            }
            if (scale == 1f) {
                val y = (height*.10f).toInt()
                val x = (width*.14f).toInt()
                fun delta(i: Int,j: Int) = android.graphics.Color.red(texture.getPixel(
                    i%texture.width,j%texture.height)) - android.graphics.Color.red(image.getPixel(i,j))
                assertTrue((-12..12).any { dy -> (-12..12).any { dx -> delta(x+dx,y+dy)>5 } })
                assertTrue(abs(delta(image.width/2,image.height/2)) <= 2)
            }
            image.recycle()
            texture.recycle()
        } finally { ui { activity.finish() } }
    }

    @Test fun lampSurvivesRelaunch() {
        launch()
        try {
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.light_zoom))
            setSlider(activity.getString(R.string.light_temperature),80)
            setSlider(activity.getString(R.string.canvas_brightness),63)
            for (p in listOf(0,50,100,35,0)) {
                setSlider(activity.getString(R.string.pen_light),p)
                await("level $p") { ui { sheet.level == p && sheet.brightness == 63 } }
            }
            closePanel()
            ui { activity.finish() }
            test.waitForIdleSync()
            launch()
            assertEquals(0,ui { sheet.level })
            assertEquals(80,ui { sheet.temperature })
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.light_zoom))
            assertEquals(63,ui { sheet.brightness })
            click(activity.getString(R.string.toggle_light))
            await("restore lamp") { ui { sheet.level == 35 } }
            closePanel()
        } finally { ui { activity.finish() } }
    }

    @Test fun clearFromMenuAndUndo() {
        launch()
        try {
            val pos = listOf(activity.getString(R.string.pencil_select, "HB"), activity.getString(R.string.paper_select, activity.getString(R.string.paper_recycled)), activity.getString(R.string.sheet_actions)).map {
                val r = android.graphics.Rect()
                node(it).getBoundsInScreen(r)
                r.centerX()
            }
            assertTrue(pos.zipWithNext().all { (left,right) -> left < right })
            val tip = Point(0,.35f,.48f,true)
            send(ACTION_DOWN,tip)
            send(ACTION_MOVE,tip.copy(x=.42f))
            send(ACTION_UP,tip.copy(x=.48f))
            await("dry stroke") { ui { sheet.hasMarks } }
            leaveWriting()
            val old = ui { sheet.snapshot().single().stroke }
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.clear_sheet))
            click(activity.getString(R.string.cancel))
            assertTrue(ui { sheet.hasMarks })
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.clear_sheet))
            val confirm = node(activity.getString(R.string.clear)).let {
                test.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText(activity.getString(R.string.clear))
                    .first { n -> n.text?.toString()?.equals(activity.getString(R.string.clear),ignoreCase=true) == true && n.isClickable }
            }
            assertTrue(confirm.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await("cleared") { ui { !sheet.hasMarks } }
            click(activity.getString(R.string.sheet_actions))
            click(activity.getString(R.string.undo_clear))
            assertSame(old,ui { sheet.snapshot().single().stroke })
        } finally { ui { activity.finish() } }
    }

    @Test fun crossedLineLeavesOnlyADownstreamTailInExport() {
        launch()
        try {
            ui { sheet.level=0; sheet.brightness=100 }
            val p=Point(0,.5f,.3f,true,.9f)
            send(ACTION_DOWN,p)
            for(i in 1..40) send(ACTION_MOVE,p.copy(y=.3f+i*.01f))
            send(ACTION_UP,p.copy(y=.7f))
            await("vertical") { ui { sheet.hasMarks } }
            leaveWriting()
            val dp=activity.resources.displayMetrics.density
            val paper=SurfacePaper(activity.assets,Stock.RECYCLED,dp)
            val store=androidx.ink.brush.TextureBitmapStore { paper.textures[it] }
            fun export()=renderSheet(width.toInt(),height.toInt(),paper.sheet,ui { sheet.snapshot() },store)
            val before=export()
            click(activity.getString(R.string.blend_select))
            for (dir in listOf(1,-1)) {
                fun point(i:Int)=p.copy(x=.5f+dir*(i-20)*.01f,y=.5f)
                send(ACTION_DOWN,point(0))
                for(i in 1..40) send(ACTION_MOVE,point(i))
                send(ACTION_UP,point(40).copy(force=0f))
                leaveWriting()
                val after=export()
                val unit=dp*after.width/width
                fun darkening(side:Int):Int {
                    var sum=0
                    for(i in (3*unit).toInt()..(7*unit).toInt())
                        for(j in -(2*unit).toInt()..(2*unit).toInt()) {
                            val x=after.width/2+side*i
                            val y=after.height/2+j
                            sum+=(before.getPixel(x,y) and 255)-(after.getPixel(x,y) and 255)
                        }
                    return sum
                }
                assertTrue(darkening(dir)>abs(darkening(-dir))+10)
                click(activity.getString(R.string.sheet_actions))
                click(activity.getString(R.string.undo_stroke))
                val restored=export()
                assertTrue(before.sameAs(restored))
                restored.recycle()
                after.recycle()
            }
            before.recycle()
        } finally { ui { activity.finish() } }
    }

    @Test fun stumpButtonReleasePaperExportAndUndo() {
        launch()
        try {
            val p = Point(0,.15f,.5f,true,.88f)
            send(ACTION_DOWN,p)
            for (i in 1..36) send(ACTION_MOVE,p.copy(x=.15f+i*.019f))
            send(ACTION_UP,p.copy(x=.85f))
            await("pencil ready") { ui { sheet.hasMarks } }
            leaveWriting()
            click(activity.getString(R.string.blend_select))
            node(activity.getString(R.string.blend_select))
            fun marks() = ui { sheet.snapshot() }
            val paper = SurfacePaper(activity.assets,Stock.RECYCLED,activity.resources.displayMetrics.density)
            val store = androidx.ink.brush.TextureBitmapStore { paper.textures[it] }
            fun export() = renderSheet(width.toInt(),height.toInt(),paper.sheet,marks(),store)
            val before = export()
            send(ACTION_DOWN,p.copy(y=.25f))
            send(ACTION_MOVE,p.copy(y=.25f,x=.7f))
            send(ACTION_UP,p.copy(y=.25f,x=.7f))
            assertTrue(marks().single().erasures.isEmpty())
            send(ACTION_DOWN,p)
            for (i in 1..60) {
                val button = i in 20..40
                val force = (1f-abs(i-30)/10f).coerceIn(.08f,.95f)
                send(ACTION_MOVE,p.copy(x=.15f+i*.011f,force=force,button=button))
            }
            send(ACTION_UP,p.copy(x=.81f,force=0f))
            leaveWriting()
            node(activity.getString(R.string.blend_select))
            val edits = marks().single().erasures
            assertEquals(listOf(true,false,true),edits.map { it.smudging })
            val after = export()
            assertFalse(before.sameAs(after))
            val png = java.io.ByteArrayOutputStream()
            assertTrue(after.compress(android.graphics.Bitmap.CompressFormat.PNG,100,png))
            val decoded = BitmapFactory.decodeByteArray(png.toByteArray(),0,png.size())
            assertTrue(after.sameAs(decoded))
            decoded.recycle()
            click(activity.getString(R.string.paper_select, activity.getString(R.string.paper_recycled)))
            click(activity.getString(R.string.paper_watercolor))
            node(activity.getString(R.string.paper_select, activity.getString(R.string.paper_watercolor)))
            assertEquals(edits,marks().single().erasures)
            click(activity.getString(R.string.paper_select, activity.getString(R.string.paper_watercolor)))
            click(activity.getString(R.string.paper_recycled))
            node(activity.getString(R.string.paper_select, activity.getString(R.string.paper_recycled)))
            repeat(3) {
                click(activity.getString(R.string.sheet_actions))
                click(activity.getString(R.string.undo_stroke))
                assertEquals(2-it,marks().single().erasures.size)
            }
            val restored = export()
            assertTrue(before.sameAs(restored))
            restored.recycle()
            repeat(3) {
                click(activity.getString(R.string.sheet_actions))
                click(activity.getString(R.string.redo))
                assertEquals(it+1,marks().single().erasures.size)
            }
            assertEquals(edits,marks().single().erasures)
            val repeated = export()
            assertTrue(after.sameAs(repeated))
            repeated.recycle()
            after.recycle()
            before.recycle()
        } finally { ui { activity.finish() } }
    }

    @Test fun benchmarkPinch() {
        launch()
        val handler = android.os.HandlerThread("zoom-frame-metrics").apply { start() }
        val samples = java.util.concurrent.ConcurrentLinkedQueue<Long>()
        val collect = java.util.concurrent.atomic.AtomicBoolean(false)
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (collect.get() && total > 0) samples.add(total)
        }
        try {
            ui {
                activity.window.addOnFrameMetricsAvailableListener(listener,android.os.Handler(handler.looper))
                val pencil = sheet.pencil(Lead.HB)
                sheet.append((0 until 180).map { i ->
                    val batch = androidx.ink.strokes.MutableStrokeInputBatch()
                    val col = i%6
                    val row = i/6
                    repeat(18) { j ->
                        batch.add(androidx.ink.brush.InputToolType.STYLUS,
                            width*(.035f+col*.156f+j*.006f),
                            height*(.035f+row*.031f)+kotlin.math.sin(j*.7f)*8,
                            j*8L,.72f,.45f,.2f)
                    }
                    Mark(Lead.HB,androidx.ink.strokes.Stroke(pencil,batch))
                })
                val spot = floatArrayOf(width*.057f,height*.035f)
                val pageToScreen = android.graphics.Matrix()
                check(sheet.inverse.invert(pageToScreen))
                pageToScreen.mapPoints(spot)
                sheet.rub(spot[0],spot[1],.6f)
                sheet.rub(spot[0]+width*.07f,spot[1]+4,.6f)
                sheet.endRub(false,null)
                check(sheet.snapshot().any { it.erasures.isNotEmpty() })
                sheet.brightness = 75
                sheet.level = 70
            }
            SystemClock.sleep(1200)
            fun gesture() {
                val a = Point(0,.39f,.50f)
                val b = Point(1,.61f,.50f)
                startPair(a,b)
                for (i in 1..36) {
                    val u = i/36f
                    val span = if (u < .5f) u*2f else (1f-u)*2f
                    val pan = kotlin.math.sin(u*6.283185f)*.10f
                    send(ACTION_MOVE,a.copy(x=.39f-.28f*span+pan,y=.50f-.12f*span),
                        b.copy(x=.61f+.28f*span+pan,y=.50f+.12f*span))
                }
                endPair(a,b)
            }
            gesture()
            SystemClock.sleep(700)
            collect.set(true)
            repeat(3) { gesture(); SystemClock.sleep(180) }
            SystemClock.sleep(300)
            collect.set(false)
            val sorted = samples.sorted()
            assertTrue("rendered frames: ${sorted.size}",sorted.size >= 24)
            fun ms(q: Double) = sorted[((sorted.size-1)*q).toInt()]/1e6
            val over = sorted.count { it > 16_666_667 }
            android.util.Log.i("GrafitBench","n=${sorted.size} p50=${ms(.5)} p90=${ms(.9)} p95=${ms(.95)} over16.7=$over")
        } finally {
            ui { activity.window.removeOnFrameMetricsAvailableListener(listener); activity.finish() }
            handler.quitSafely()
        }
    }
}
