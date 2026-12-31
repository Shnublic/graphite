package io.github.shnublic.grafit

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.*
import android.os.Bundle
import android.view.*
import android.view.MotionEvent.*
import android.widget.*
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.ink.authoring.*
import androidx.ink.brush.TextureBitmapStore
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke
import androidx.input.motionprediction.MotionEventPredictor
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private var immersive = false
    private val worker = Executors.newSingleThreadExecutor()
    private val scale get() = resources.displayMetrics.density
    private fun dp(value: Int) = (value * scale).roundToInt()
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = FrameLayout(this).apply {
            setBackgroundColor(GRAPHITE)
            addView(ProgressBar(context), FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
            isMotionEventSplittingEnabled = false
            setOnApplyWindowInsetsListener { view, insets ->
                val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                view.windowInsetsController?.setSystemBarsAppearance(0, light)
                insets
            }
        }
        setContentView(root)
        val density = scale
        val assets = applicationContext.assets
        worker.execute {
            val result = runCatching { Stock.values().associateWith { SurfacePaper(assets, it, density) } }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                root.removeAllViews()
                result.onSuccess { showSheet(root, it) }.onFailure { error ->
                    android.util.Log.e("Grafit", "Paper or Ink initialization failed", error)
                    root.addView(TextView(this).apply {
                        setText(R.string.paper_error)
                        gravity = Gravity.CENTER
                        setTextColor(IVORY)
                    })
                }
            }
        }
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    private fun popup(anchor: View, gravity: Int = Gravity.START) =
        PopupMenu(ContextThemeWrapper(this,R.style.GrafitMenu),anchor,gravity)

    private fun choose(anchor: View, labels: List<String>, current: Int, select: (Int) -> Unit) {
        popup(anchor).apply {
            labels.forEachIndexed { index, text -> menu.add(1, index + 1, index, text) }
            menu.setGroupCheckable(1, true, true)
            menu.getItem(current).isChecked = true
            setOnMenuItemClickListener { select(it.itemId - 1); true }
            show()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showSheet(root: FrameLayout, papers: Map<Stock, SurfacePaper>) {
        val textures = papers.values.flatMap { it.textures.entries }.associate { it.key to it.value }
        val store = TextureBitmapStore { textures[it] }
        var paper = papers.getValue(Stock.RECYCLED)
        var lead = Lead.HB
        var stumpSelected = false
        val finished = SheetView(this, CanvasStrokeRenderer.create(store), paper)
        val live = InProgressStrokesView(this).apply { textureBitmapStore = store }
        val sheet = FrameLayout(this).apply {
            isMotionEventSplittingEnabled = false
            addView(finished)
            addView(live)
        }
        val page = Viewport()
        val frame = Rect()
        var hasMask = true
        fun place() {
            finished.place(page)
            val right = page.x + page.width * page.scale
            val bottom = page.y + page.height * page.scale
            val mask = page.x > 0 || page.y > 0 || right < sheet.width ||
                bottom < sheet.height
            if (mask) live.maskPath = Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addRect(0f,0f,sheet.width.toFloat(),sheet.height.toFloat(),Path.Direction.CW)
                addRect(page.x,page.y,right,bottom,Path.Direction.CW)
            } else if (hasMask) live.maskPath = null
            hasMask = mask
        }
        val panel = LightPanel(this,page,finished) { place(); finished.settle(page) }
        // No live strokes during an owned gesture. Rebuild its mask only at release.
        val navigation = Navigation(page) { finished.moveDuringZoom(page) }
        sheet.setBackgroundColor(0xff24221e.toInt())
        fun iconButton(image: Int) = control("").apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(image,0,0,0)
            compoundDrawableTintList = ColorStateList.valueOf(IVORY)
            setPadding(dp(12),0,dp(12),0)
        }
        val grade = iconButton(R.drawable.hb_pencil)
        val stock = iconButton(R.drawable.grafit_paper)
        val menuButton = iconButton(R.drawable.hb_more).apply {
            contentDescription = getString(R.string.sheet_actions)
            tooltipText = getString(R.string.menu_label)
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4),0,dp(4),0)
            addView(grade,dp(48),-1)
            addView(stock,dp(48),-1)
            addView(Space(this@MainActivity),LinearLayout.LayoutParams(0,0,1f))
            addView(menuButton,dp(48),-1)
        }
        // Ink always occupies the window. Hiding the overlay changes only the clip,
        // never the MotionEvent origin, the live surface or the page matrix.
        root.addView(sheet)
        val chrome = FrameLayout(this).apply {
            bar.isClickable = true
            bar.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(bar,FrameLayout.LayoutParams(-1,dp(56)))
            fun applySafeArea(insets: WindowInsets) {
                val safe = insets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                setPadding(safe.left,safe.top,safe.right,safe.bottom)
            }
            root.rootWindowInsets?.let { applySafeArea(it) }
            setOnApplyWindowInsetsListener { _, insets ->
                if (!immersive) applySafeArea(insets)
                insets
            }
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (immersive) return@addOnLayoutChangeListener
                val bottom = height - paddingBottom
                if (bar.width <= 0 || bottom <= bar.bottom) return@addOnLayoutChangeListener
                if (frame.left == bar.left && frame.top == bar.bottom &&
                    frame.right == bar.right && frame.bottom == bottom) return@addOnLayoutChangeListener
                frame.set(bar.left,bar.bottom,bar.right,bottom)
                sheet.clipBounds = frame
                page.resize(frame.width(),frame.height(),frame.left,frame.top)
                place()
                finished.settle(page)
            }
        }
        root.addView(chrome)
        root.requestApplyInsets()

        fun updateIcons() {
            grade.setCompoundDrawablesRelativeWithIntrinsicBounds(
                if (stumpSelected) R.drawable.grafit_blend_finger else R.drawable.hb_pencil,0,0,0)
            grade.contentDescription = if (stumpSelected) getString(R.string.blend_select)
                else getString(R.string.pencil_select, lead.label)
            grade.tooltipText = if (stumpSelected) getString(R.string.blend) else getString(R.string.pencil_tool, lead.label)
            grade.compoundDrawableTintList = ColorStateList.valueOf(
                if (stumpSelected) 0xffe6c594.toInt() else when (lead) {
                    Lead.B -> IVORY
                    Lead.HB -> 0xffd9c3a6.toInt()
                    Lead.H -> 0xffb29674.toInt()
                })
            stock.contentDescription = getString(R.string.paper_select, getString(paper.stock.label))
            stock.tooltipText = getString(paper.stock.label)
            stock.compoundDrawableTintList = ColorStateList.valueOf(when (paper.stock) {
                Stock.CREAM -> 0xffefe0b3.toInt()
                Stock.RECYCLED -> 0xffcbb89c.toInt()
                Stock.KRAFT -> 0xffa87d54.toInt()
            })
        }

        val pen = PenGate()
        val pending = linkedMapOf<InProgressStrokeId, MutableList<Erasure>>()
        var switching = false
        var exporting = false
        var exitRequested = false
        lateinit var back: OnBackInvokedCallback
        var hintShown = false
        fun fullscreen(enable: Boolean) {
            if (enable == immersive) return
            val bars = root.windowInsetsController ?: return
            immersive = enable
            exitRequested = false
            bar.visibility = if (enable) View.INVISIBLE else View.VISIBLE
            sheet.clipBounds = if (enable) null else frame
            if (enable) {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,back)
                bars.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                bars.hide(WindowInsets.Type.systemBars())
                finished.contentDescription = getString(R.string.fullscreen_restore)
                finished.setOnClickListener { back.onBackInvoked() }
                if (!hintShown) {
                    hintShown = true
                    Toast.makeText(this,getString(R.string.fullscreen_hint),Toast.LENGTH_SHORT).show()
                }
            } else {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
                bars.systemBarsBehavior = WindowInsetsController.BEHAVIOR_DEFAULT
                bars.show(WindowInsets.Type.systemBars())
                finished.setOnClickListener(null)
                finished.isClickable = false
                finished.contentDescription = null
            }
            root.requestApplyInsets()
        }
        fun updateControls() {
            val ready = !switching && pending.isEmpty() && pen.id < 0
            grade.isEnabled = ready
            stock.isEnabled = ready
            menuButton.isEnabled = ready
            if (exitRequested && ready && !navigation.navigating) fullscreen(false)
        }
        back = OnBackInvokedCallback {
            exitRequested = true
            updateControls()
        }
        fun export() {
            if (exporting) return
            val marks = finished.snapshot()
            val surface = paper.sheet
            val w = page.width.toInt()
            val h = page.height.toInt()
            exporting = true
            worker.execute {
                val result = runCatching { saveSheet(contentResolver,w,h,surface,marks,store) }
                    .onFailure { android.util.Log.e("Grafit","PNG export failed",it) }
                runOnUiThread {
                    exporting = false
                    if (isDestroyed || isFinishing) return@runOnUiThread
                    val message = if (result.isSuccess) getString(R.string.export_saved)
                        else getString(R.string.export_failed)
                    Toast.makeText(this,message,Toast.LENGTH_LONG).show()
                }
            }
        }
        menuButton.setOnClickListener {
            popup(menuButton,Gravity.END).apply {
                menu.add(getString(R.string.light_zoom)).setOnMenuItemClickListener {
                    // Show the controls after the action menu has dismissed.
                    menuButton.post { if (menuButton.isEnabled) panel.show(bar) }
                    true
                }
                menu.add(if (!finished.hasMarks && finished.canUndo)
                    getString(R.string.undo_clear) else getString(R.string.undo_stroke)).apply {
                    isEnabled = finished.canUndo
                    setOnMenuItemClickListener {
                        if (menuButton.isEnabled) {
                            finished.undo(paper)
                            updateControls()
                        }
                        true
                    }
                }
                if (finished.canRedo) menu.add(getString(R.string.redo)).setOnMenuItemClickListener {
                    if (menuButton.isEnabled && finished.canRedo) finished.redo(paper)
                    true
                }
                menu.add(getString(R.string.fullscreen)).setOnMenuItemClickListener {
                    if (menuButton.isEnabled) fullscreen(true)
                    true
                }
                menu.add(if (exporting) getString(R.string.saving) else getString(R.string.save_png)).apply {
                    isEnabled = !exporting
                    setOnMenuItemClickListener {
                        if (menuButton.isEnabled) export()
                        true
                    }
                }
                menu.add(getString(R.string.clear_sheet)).apply {
                    isEnabled = finished.hasMarks
                    setOnMenuItemClickListener {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle(getString(R.string.clear_title))
                            .setMessage(getString(R.string.clear_message))
                            .setNegativeButton(getString(R.string.cancel), null)
                            .setPositiveButton(getString(R.string.clear)) { _, _ ->
                                if (menuButton.isEnabled && finished.hasMarks) {
                                    finished.clearSheet()
                                    updateControls()
                                }
                            }.show()
                        true
                    }
                }
                show()
            }
        }
        updateIcons()
        updateControls()
        grade.setOnClickListener {
            val leads = Lead.values()
            val choices = leads.map { "${it.label}    ${getString(it.note)}" } + getString(R.string.blend)
            choose(grade, choices, if (stumpSelected) leads.size else lead.ordinal) {
                if (grade.isEnabled) {
                    stumpSelected = it == leads.size
                    if (!stumpSelected) lead = leads[it]
                    updateIcons()
                }
            }
        }
        stock.setOnClickListener {
            choose(stock, Stock.values().map { getString(it.label) }, paper.stock.ordinal) { index ->
                val next = papers.getValue(Stock.values()[index])
                if (stock.isEnabled && next !== paper) {
                    switching = true
                    updateControls()
                    val original = finished.snapshot()
                    worker.execute {
                        val result = runCatching { original.map { it.on(next) } }
                        runOnUiThread {
                            if (isDestroyed || isFinishing) return@runOnUiThread
                            result.onSuccess {
                                finished.setPaper(next, it)
                                paper = next
                                updateIcons()
                            }.onFailure {
                                Toast.makeText(this, getString(R.string.paper_change_failed), Toast.LENGTH_SHORT).show()
                            }
                            switching = false
                            updateControls()
                        }
                    }
                }
            }
        }
        live.addFinishedStrokesListener(object : InProgressStrokesFinishedListener {
            override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
                // Ink may hand several strokes over together. Respect input order,
                // including erasures between two strokes of this same batch.
                for (id in pending.keys.filter { it in strokes }) {
                    val stroke = strokes.getValue(id)
                    val used = Lead.values().firstOrNull { finished.pencil(it) == stroke.brush } ?: lead
                    finished.append(listOf(Mark(used, stroke).on(paper)))
                    pending.remove(id)?.forEach(finished::commit)
                }
                live.removeFinishedStrokes(strokes.keys)
                updateControls()
            }
        })
        val predictor = runCatching { MotionEventPredictor.newInstance(live) }
            .onFailure { android.util.Log.w("GrafitHB", "Motion prediction unavailable", it) }
            .getOrNull()
        val lamp = finished.penLight
        live.setOnHoverListener { _, e ->
            if (e.getToolType(0) != TOOL_TYPE_STYLUS || pen.id >= 0) return@setOnHoverListener false
            if (e.actionMasked == ACTION_HOVER_EXIT || navigation.navigating ||
                (!immersive && !frame.contains(e.x.toInt(),e.y.toInt())) ||
                !page.contains(e.x,e.y)) lamp.leave()
            else lamp.follow(e.x,e.y,hover = true)
            true
        }
        var ink: InProgressStrokeId? = null
        var activeTool = ContactTool.PENCIL
        var lastPencil: MotionEvent? = null
        var resumed = false
        fun MotionEvent.isPen(i: Int) = getToolType(i) == TOOL_TYPE_STYLUS ||
            getToolType(i) == TOOL_TYPE_ERASER
        fun MotionEvent.eraser(i: Int) = getToolType(i) == TOOL_TYPE_ERASER ||
            buttonState and (BUTTON_STYLUS_PRIMARY or BUTTON_SECONDARY) != 0

        fun remember(e: MotionEvent?) {
            lastPencil?.recycle()
            lastPencil = e?.let { MotionEvent.obtainNoHistory(it) }
        }
        fun MotionEvent.contactTool(i: Int) = ContactTool.select(eraser(i),stumpSelected)
        fun startTool(e: MotionEvent, i: Int) {
            activeTool = e.contactTool(i)
            if (activeTool != ContactTool.PENCIL) {
                finished.rub(e.getX(i), e.getY(i), e.getPressure(i),smudging = activeTool == ContactTool.STUMP)
            } else {
                // Starting after a button release must not replay samples from the eraser.
                remember(e)
                finished.debris.startGraphite()
                val pencil = finished.pencil(lead)
                finished.graphitePoint(e.getX(i),e.getY(i),e.getPressure(i),lead,pencil.size*.5f)
                ink = live.startStroke(checkNotNull(lastPencil), pen.id, pencil, finished.inverse)
            }
        }
        fun stopTool(e: MotionEvent, pointer: Int, cancel: Boolean) {
            val id = ink
            if (id == null) {
                finished.endRub(cancel, pending.values.lastOrNull())
            } else {
                finished.debris.stopGraphite(cancel)
                if (cancel) live.cancelStroke(id)
                else {
                    pending[id] = mutableListOf()
                    live.finishStroke(e, pointer, id)
                }
                remember(null)
                ink = null
            }
        }
        live.setOnTouchListener { v, e ->
            if (switching) return@setOnTouchListener true
            val index = e.actionIndex
            val pointer = e.getPointerId(index)
            predictor?.record(e)
            if (navigation.consume(e,pen.id >= 0,pending.isNotEmpty())) {
                if (e.actionMasked == ACTION_UP || e.actionMasked == ACTION_CANCEL) {
                    place()
                    finished.settle(page)
                    updateControls()
                }
                return@setOnTouchListener true
            }
            when (e.actionMasked) {
                ACTION_DOWN, ACTION_POINTER_DOWN -> {
                    if ((immersive || frame.contains(e.getX(index).toInt(),e.getY(index).toInt())) &&
                        page.contains(e.getX(index), e.getY(index)) &&
                        pen.start(pointer, e.isPen(index))) {
                        v.requestUnbufferedDispatch(e)
                        resumed = false
                        finished.debris.setWriting(true)
                        startTool(e, index)
                        fullscreen(true)
                        lamp.follow(e.getX(index),e.getY(index))
                        updateControls()
                    }
                }
                ACTION_MOVE -> {
                    val id = pen.id
                    val i = if (id >= 0) e.findPointerIndex(id) else -1
                    if (i >= 0 && e.isPen(i)) {
                        if (e.contactTool(i) != activeTool) {
                            // Stop at the previous sample, not the far end of this new segment.
                            stopTool(lastPencil ?: e, id, false)
                            resumed = true
                            startTool(e, i)
                        } else if (activeTool != ContactTool.PENCIL) {
                            val smudging = activeTool == ContactTool.STUMP
                            for (h in 0 until e.historySize) {
                                finished.rub(e.getHistoricalX(i,h), e.getHistoricalY(i,h),
                                    e.getHistoricalPressure(i,h),smudging = smudging,historical = true)
                            }
                            finished.rub(e.getX(i),e.getY(i),e.getPressure(i),smudging = smudging)
                        } else {
                            val prediction = if (!resumed && e.pointerCount == 1) predictor?.predict() else null
                            try {
                                live.addToStroke(e, id, prediction)
                                val radius = finished.pencil(lead).size * .5f
                                for (h in 0 until e.historySize) {
                                    finished.graphitePoint(e.getHistoricalX(i,h), e.getHistoricalY(i,h),
                                        e.getHistoricalPressure(i,h),lead,radius)
                                }
                                finished.graphitePoint(e.getX(i),e.getY(i),e.getPressure(i),lead,radius)
                                remember(e)
                            } finally {
                                prediction?.recycle()
                            }
                        }
                        if (page.contains(e.getX(i),e.getY(i))) lamp.follow(e.getX(i),e.getY(i))
                        else lamp.leave()
                    }
                }
                ACTION_UP, ACTION_POINTER_UP -> if (pen.finish(pointer)) {
                    lamp.leave()
                    val cancel = e.flags and FLAG_CANCELED != 0
                    if (!cancel && activeTool != ContactTool.PENCIL) {
                        finished.rub(e.getX(index), e.getY(index), e.getPressure(index),emit = false,
                            smudging = activeTool == ContactTool.STUMP)
                    }
                    stopTool(e, pointer, cancel)
                    finished.debris.setWriting(false)
                    updateControls()
                }
                ACTION_CANCEL -> {
                    lamp.leave()
                    if (pen.id >= 0) stopTool(e, pen.id, true)
                    pen.reset()
                    finished.debris.setWriting(false)
                    live.cancelUnfinishedStrokes()
                    updateControls()
                }
            }
            true
        }
    }
}
