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
    private lateinit var entry: Entry
    private var siblings=listOf<Entry>()
    private var loaded=listOf<Mark>()
    private var ground:Bitmap?=null
    private val nib by lazy { Nib(this) }
    private var preview:()->Unit={}
    private val quick get()=intent.getBooleanExtra("quick",false)
    override fun onActivityResult(code:Int,result:Int,data:android.content.Intent?) {
        super.onActivityResult(code,result,data)
        val uri=data?.data ?: return
        if(code!=8 || result!=RESULT_OK || !::entry.isInitialized) return
        disk.execute {
            val result=runCatching {
                contentResolver.openOutputStream(uri,"wt")!!.use { exportBook(shelf.pages(entry.book),it) }
            }
            runOnUiThread { toast(if(result.isSuccess)tr("PDF saved","PDF сохранён") else tr("PDF export failed","Ошибка экспорта PDF")) }
        }
    }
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
        val quickBook=Entry(title=tr("Quick notes","Быстрые заметки"),id="00000000-0000-0000-0000-000000000001")
        val key=state?.getString("page") ?: intent.getStringExtra("page") ?: uid()
        val draft=newPage(quickBook,tr("Quick note","Быстрая заметка")).copy(id=key)
        activePages.add(key)
        val assets = applicationContext.assets
        disk.execute {
            val result = runCatching {
                val file=shelf.file(key)
                entry=if(quick && !file.exists()) draft else file.head()
                siblings=shelf.pages(entry.book)
                val stocks=Stock.entries.associateWith { SurfacePaper(assets,it,entry.density) }
                if(file.exists()) {
                    loaded=file.marks(stocks.getValue(Stock.entries[entry.stock]))
                    ground=shelf.ground(entry)
                    settings.edit().putString("last",key).apply()
                }
                stocks
            }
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

    override fun onSaveInstanceState(out:Bundle) {
        if(::entry.isInitialized) out.putString("page",entry.id)
        super.onSaveInstanceState(out)
    }
    override fun onStop() { nib.stop();preview();super.onStop() }
    override fun onDestroy() {
        nib.release()
        if(::entry.isInitialized) disk.execute { activePages.remove(entry.id) }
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
        var paper = papers.getValue(Stock.entries[entry.stock])
        var lead = Lead.HB
        var stumpSelected = false
        val finished = SheetView(this, CanvasStrokeRenderer.create(store), paper)
        finished.setPaper(paper,loaded)
        loaded=emptyList()
        finished.ground=ground.takeIf { entry.visible };finished.ruling=entry.rule
        val status=control("").apply { setTextColor(AMBER);textSize=12f;maxWidth=dp(82) }
        var dirtyPreview=false
        val state=java.util.concurrent.atomic.AtomicInteger()
        var writing=false
        var failed=false
        var afterSave:(()->Unit)?=null
        lateinit var lasso:Lasso
        fun leave(action:()->Unit) {
            if(lasso.pending) { lasso.resolve { leave(action) };return }
            when {
                writing->afterSave=action
                failed->AlertDialog.Builder(this).setTitle(tr("Unsaved edits","Есть несохранённые изменения"))
                    .setMessage(tr("Retry, or discard unsaved changes?","Повторить запись или выйти без последних изменений?"))
                    .setPositiveButton(tr("Retry","Повторить")) { _,_-> afterSave=action;finished.onEdit() }
                    .setNegativeButton(tr("Discard","Не сохранять")) { _,_->dirtyPreview=false;action() }.show()
                else->action()
            }
        }
        var saved=entry
        val savedText=tr("Saved","Сохранено")
        fun statusText(t:String){
            status.contentDescription=t
            status.tooltipText=t
            val icon=when(t) {
                savedText->R.drawable.tick
                "…","—"->0
                else->R.drawable.outbox
            }
            status.text=if(icon==0) t else ""
            status.setPadding(dp(12),0,dp(12),0)
            status.setCompoundDrawablesWithIntrinsicBounds(icon,0,0,0)
            status.compoundDrawableTintList=ColorStateList.valueOf(if(t==savedText)0xffb4d3a2.toInt() else 0xffff936d.toInt())
        }
        statusText(if(quick && !finished.hasMarks) "—" else savedText)
        finished.onEdit={
            val snapshot=finished.snapshot()
            val stockIndex=paper.stock.ordinal
            val showSource=finished.ground!=null
            val rule=finished.ruling
            val ticket=state.incrementAndGet()
            writing=true;dirtyPreview=true
            statusText("…")
            disk.execute {
                if(ticket!=state.get()) return@execute
                val result=runCatching {
                    val file=shelf.file(saved.id)
                    if(quick && snapshot.isEmpty() && !file.exists()) return@runCatching
                    if(quick && !shelf.file(saved.book).exists())
                        shelf.put(Entry(id=saved.book,title=tr("Quick notes","Быстрые заметки")))
                    if(file.exists()) check(file.head().rev==saved.rev)
                    val next=saved.copy(stock=stockIndex,rule=rule,trash=quick && snapshot.isEmpty(),
                        visible=showSource || saved.source.isEmpty()).let {
                        if(shelf.published(it)) it.next() else it.copy(rev=uid(),modified=System.currentTimeMillis())
                    }
                    shelf.put(next) { it.ink(snapshot) }
                    saved=next
                    shelf.thumb(saved.id).delete()
                    settings.edit().putString("last",saved.id).apply()
                }
                runOnUiThread {
                    if(ticket==state.get() && !isDestroyed) {
                        writing=false;failed=result.isFailure
                        val next=afterSave;afterSave=null
                        statusText(if(result.isSuccess) savedText else tr("Retry","Повторить"))
                        if(!failed) next?.invoke()
                        if(result.isFailure) toast(tr("Save failed. Tap the red arrow to retry.","Ошибка записи. Нажмите красную стрелку для повтора."))
                    }
                }
            }
        }
        status.setOnClickListener { if(failed) finished.onEdit() }
        preview={
            if(dirtyPreview && !failed) {
                val marks=finished.snapshot()
                val bitmap=paper.sheet
                val rule=finished.ruling
                val base=finished.ground
                disk.execute {
                    runCatching { shelf.preview(saved,renderSheet(saved.width,saved.height,bitmap,marks,store,rule,base)) }
                }
                dirtyPreview=false
            }
        }
        nib.prepare()
        var erase=false
        val live = InProgressStrokesView(this).apply { textureBitmapStore = store }
        val sheet = FrameLayout(this).apply {
            isMotionEventSplittingEnabled = false
            addView(finished)
            addView(live)
        }
        val page = Viewport().apply { resize(entry.width,entry.height) }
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
        val controls=WritingControls(this,quick,entry.title,status) { leave { finish() } }
        val stock=controls.stock
        val menuButton=controls.menuButton
        val undo=controls.undo
        val redo=controls.redo
        val bar=controls.bar
        fun iconButton(image:Int)=controls.iconButton(image)
        // Ink always occupies the window. Hiding the overlay changes only the clip,
        // never the MotionEvent origin, the live surface or the page matrix.
        root.addView(sheet)
        val restore=iconButton(R.drawable.up).apply {
            visibility=View.GONE;contentDescription=getString(R.string.fullscreen_restore)
            background=round(0x88473528.toInt())
        }
        val tools=controls.tools
        val strip=controls.strip
        var pdfBar:View?=null
        val chrome = FrameLayout(this).apply {
            addView(strip,FrameLayout.LayoutParams(-2,dp(52),Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                setMargins(dp(10),0,dp(10),dp(10))
            })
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
                val bottom = height - paddingBottom - dp(if(entry.index>=0)144 else 68)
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
        chrome.addView(restore,FrameLayout.LayoutParams(dp(48),dp(48),Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        root.addView(chrome)
        root.requestApplyInsets()

        fun updateIcons() {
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
            restore.visibility=View.GONE
            exitRequested = false
            pdfBar?.visibility=if(enable) View.INVISIBLE else View.VISIBLE
            strip.visibility=if(enable) View.INVISIBLE else View.VISIBLE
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
            val ready = !switching && pending.isEmpty() && pen.id < 0 && !lasso.tracing
            restore.visibility=if(ready && immersive) View.VISIBLE else View.GONE
            undo.isEnabled=ready && !lasso.pending && finished.canUndo
            redo.isEnabled=ready && !lasso.pending && finished.canRedo
            undo.alpha=if(undo.isEnabled)1f else .35f
            redo.alpha=if(redo.isEnabled)1f else .35f
            for(i in 0 until tools.childCount) tools.getChildAt(i).isEnabled=ready
            stock.isEnabled = ready
            menuButton.isEnabled = ready
            if (exitRequested && ready && !navigation.navigating) fullscreen(false)
        }
        back = OnBackInvokedCallback {
            exitRequested = true
            updateControls()
        }
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            if(menuButton.isEnabled) leave { finish() }
        }
        restore.setOnClickListener { back.onBackInvoked() }
        fun export() {
            if (exporting) return
            val marks = finished.snapshot()
            val surface = paper.sheet
            val ruling=finished.ruling
            val base=finished.ground
            val w = page.width.toInt()
            val h = page.height.toInt()
            exporting = true
            worker.execute {
                val result = runCatching { saveSheet(contentResolver,w,h,surface,marks,store,ruling,base) }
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
        lasso=Lasso(this,page,{ finished.hasMarks },finished::composite,::updateControls) { path,box,done->
            switching=true;updateControls()
            val snapshot=finished.snapshot()
            val surface=paper.sheet
            worker.execute {
                val result=runCatching {
                    fragment(renderSheet(entry.width,entry.height,surface,snapshot,store,transparent=true),path,box,exportScale(entry.width,entry.height))
                }
                runOnUiThread {
                    if(!isDestroyed) {
                        switching=false;updateControls()
                        result.onSuccess { done(it.first,it.second) }.onFailure { lasso.reset();toast(tr("Selection failed","Ошибка выделения")) }
                    }
                }
            }
        }
        sheet.addView(lasso)
        root.addView(lasso.actions,FrameLayout.LayoutParams(-2,-2))
        chrome.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_->lasso.position() }
        undo.setOnClickListener { finished.undo(paper);updateControls() }
        redo.setOnClickListener { finished.redo(paper);updateControls() }
        fun tool(v:View,fn:()->Unit) {
            v.setOnClickListener {
                if(v===controls.lasso && lasso.pending) return@setOnClickListener
                lasso.resolve {
                    erase=false;stumpSelected=false;lasso.enabledTool=false
                    fn();controls.highlight(v);updateIcons()
                }
            }
        }
        controls.pencils.forEachIndexed { i,pencil->
            pencil.setOnLongClickListener { nib.panel();true }
            tool(pencil) {
                if(controls.compact) choose(pencil,Lead.entries.map { it.label },lead.ordinal) {
                    lead=Lead.entries[it]
                    pencil.text=lead.label
                    pencil.contentDescription=getString(R.string.pencil_select,lead.label)
                    pencil.tooltipText=getString(R.string.pencil_tool,lead.label)
                } else lead=Lead.entries[i]
            }
        }
        tool(controls.eraser){erase=true}
        tool(controls.blend){stumpSelected=true}
        controls.light.setOnClickListener { panel.show(bar) }
        tool(controls.lasso){lasso.enabledTool=true}
        val pos=siblings.indexOfFirst { it.id==entry.id }
        fun turn(i:Int) {
            if(!menuButton.isEnabled || i !in siblings.indices) return
            leave {
                val animation=if(android.animation.ValueAnimator.areAnimatorsEnabled())
                    android.app.ActivityOptions.makeCustomAnimation(this,android.R.anim.fade_in,android.R.anim.fade_out).toBundle()
                    else android.app.ActivityOptions.makeCustomAnimation(this,0,0).toBundle()
                startActivity(android.content.Intent(this,MainActivity::class.java).putExtra("page",siblings[i].id),animation)
                finish()
            }
        }
        if(entry.index>=0) {
            val row=stack(true)
            val exportPdf=action(tr("Export PDF","Экспорт PDF")) {
                if(menuButton.isEnabled) leave {
                    startActivityForResult(android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
                        .setType("application/pdf").putExtra(android.content.Intent.EXTRA_TITLE,"Graphite.pdf"),8)
                }
            }.apply { textSize=13f }
            val indexBar=HorizontalScrollView(this).apply {
                background=round(0xeb3a3028.toInt());addView(row)
            }
            val pages=stack(true)
            pages.fill(indexBar,dp(72))
            pages.addView(exportPdf,dp(134),-2)
            chrome.addView(pages,FrameLayout.LayoutParams(-1,dp(72),Gravity.BOTTOM).apply {
                setMargins(dp(10),0,dp(10),dp(70))
            })
            siblings.forEachIndexed { i,item ->
                val thumb=ImageView(this).apply {
                    contentDescription=item.title
                    setPadding(dp(4),dp(4),dp(4),dp(4))
                    background=round(Color.TRANSPARENT,pos==i)
                    setOnClickListener { if(pos!=i) turn(i) }
                }
                row.addView(thumb,dp(54),dp(70))
                worker.execute {
                    val b=BitmapFactory.decodeFile(shelf.thumb(item.id).path)
                    if(b!=null)runOnUiThread { thumb.setImageBitmap(b) }
                }
            }
            indexBar.post { indexBar.scrollTo(maxOf(0,dp(54)*pos-indexBar.width/2),0) }
            pdfBar=pages
        }
        menuButton.setOnClickListener {
            if(lasso.pending) {
                lasso.resolve { menuButton.performClick() }
                return@setOnClickListener
            }
            popup(menuButton,Gravity.END).apply {
                if(ground!=null) menu.add(if(finished.ground!=null) tr("Hide background","Скрыть подложку") else tr("Show background","Показать подложку"))
                    .setOnMenuItemClickListener {
                        finished.ground=if(finished.ground==null) ground else null
                        finished.invalidate();finished.onEdit();true
                    }
                if(pos>0) menu.add(tr("Previous page","Предыдущий лист")).setOnMenuItemClickListener { turn(pos-1);true }
                if(pos>=0 && pos<siblings.lastIndex) menu.add(tr("Next page","Следующий лист")).setOnMenuItemClickListener { turn(pos+1);true }
                menu.add(tr("Pen settings","Настройки пера")).setOnMenuItemClickListener { nib.panel();true }
                menu.add(tr("Paper template","Шаблон листа")).setOnMenuItemClickListener {
                    choose(menuButton,tr("Blank Ruled Grid Dots","Чистая Линейка Клетка Точки").split(" "),finished.ruling) {
                        finished.ruling=it;finished.invalidate();finished.onEdit()
                    };true
                }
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
                    if (menuButton.isEnabled) { fullscreen(true);updateControls() }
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
        stock.setOnClickListener {
            if(lasso.pending) {
                lasso.resolve { stock.performClick() }
                return@setOnClickListener
            }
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
                                finished.onEdit()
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
        fun MotionEvent.contactTool(i: Int) = ContactTool.select(erase || eraser(i),stumpSelected)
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
            nib.stop()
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
        live.setOnTouchListener { v, raw ->
            val e=nib.adjusted(raw)
            try {
            if (switching || afterSave!=null) return@setOnTouchListener true
            val index = e.actionIndex
            val pointer = e.getPointerId(index)
            predictor?.record(e)
            if (nib.palm && pen.id<0 && e.actionMasked!=ACTION_UP && e.actionMasked!=ACTION_CANCEL && (0 until e.pointerCount).all { e.getToolType(it)==TOOL_TYPE_FINGER } && (0 until e.pointerCount).any { e.getTouchMajor(it)>dp(32) }) return@setOnTouchListener true
            if (navigation.consume(e,pen.id >= 0 || lasso.tracing,pending.isNotEmpty())) {
                if (e.actionMasked == ACTION_UP || e.actionMasked == ACTION_CANCEL) {
                    place()
                    finished.settle(page)
                    updateControls()
                    lasso.position()
                }
                return@setOnTouchListener true
            }
            if(!navigation.navigating && lasso.handle(e)) {updateControls();return@setOnTouchListener true}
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
                            val prediction = if (nib.gain==100 && !resumed && e.pointerCount == 1) predictor?.predict() else null
                            try {
                                if(nib.sound) nib.play(e.getPressure(i))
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
            } finally { if(e!==raw)e.recycle() }
        }
    }
}
