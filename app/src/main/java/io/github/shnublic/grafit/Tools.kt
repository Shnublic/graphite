package io.github.shnublic.grafit

import android.app.*
import android.content.Context
import android.graphics.*
import android.media.*
import android.view.*
import android.widget.*
import kotlin.math.*

internal fun placement(box:RectF,x:Float,y:Float,factor:Float,w:Int,h:Int):RectF {
    val k=minOf(factor,w/box.width(),h/box.height())
    val width=box.width()*k; val height=box.height()*k
    val left=(x-width/2).coerceIn(0f,max(0f,w-width))
    val top=(y-height/2).coerceIn(0f,max(0f,h-height))
    return RectF(left,top,left+width,top+height)
}

internal class Lasso(ctx:Context,val page:Viewport, private val hasMarks:()->Boolean,
                     private val commit:(Erasure)->Unit, private val changed:()->Unit,
                     val extract:(Path,RectF,(Bitmap,Bitmap)->Unit)->Unit):View(ctx) {
    private val path=Path()
    private val box=RectF()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { style=Paint.Style.STROKE; color=0xffab5f17.toInt() }
    private val ghost=Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha=164 }
    private var dashWidth=0f
    private var startX=0f
    private var startY=0f
    val tracing get()=owner>=0
    private var moving=false
    private var clip:Pair<Bitmap,Bitmap>?=null
    private var target=RectF()
    private var scale=1f
    private var owner=-1
    var enabledTool=false
        set(value) { field=value; if(!pending) { path.reset();owner=-1;invalidate() } }
    val pending get()=clip!=null
    val actions=ctx.stack(true).apply {
        background=ctx.round(MOCHA)
        elevation=ctx.px(5).toFloat()
        visibility=GONE
        isClickable=true
        setPadding(ctx.px(4),ctx.px(4),ctx.px(4),ctx.px(4))
        addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_->position() }
    }
    private val copy=ctx.control(ctx.tr("Copy","Копия"))
    private val shift=ctx.control(ctx.tr("Move","Перенос"))
    private val confirm=ctx.button(R.drawable.tick,ctx.tr("Apply","Применить")) { apply(moving,true) }
    private val cancel=ctx.button(R.drawable.dismiss_selection,ctx.tr("Cancel","Отмена")) { reset() }
    private val more=ctx.button(R.drawable.hb_more,ctx.tr("Selection options","Действия с выделением")) { menu() }
    private val dragOrigin=RectF()
    init {
        val modes=ctx.stack(true)
        listOf(copy,shift).forEach { v->
            v.textSize=15f
            v.setSingleLine(false)
            v.minimumHeight=ctx.px(48)
            v.setPadding(ctx.px(5),0,ctx.px(5),0)
            v.setOnClickListener { selectMode(v===shift) }
            modes.addView(v)
        }
        val buttons=ctx.stack(true)
        for(v in listOf(more,cancel,confirm)) buttons.addView(v,ctx.px(48),ctx.px(48))
        if(ctx.narrow()) actions.orientation=LinearLayout.VERTICAL
        actions.gravity=Gravity.CENTER
        actions.addView(modes)
        actions.addView(buttons)
        confirm.background=ctx.round(AMBER)
        confirm.compoundDrawableTintList=android.content.res.ColorStateList.valueOf(GRAPHITE)
        addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_->position() }
    }
    private fun selectMode(move:Boolean) {
        moving=move
        for(v in listOf(copy,shift)) {
            v.isSelected=(v===shift)==move
            v.background=context.round(if(v.isSelected) 0x55d4a36b else Color.TRANSPARENT,v.isSelected)
        }
        confirm.contentDescription=with(context) {
            if(move) tr("Apply move","Применить перенос") else tr("Place copy","Вставить копию")
        }
        confirm.tooltipText=confirm.contentDescription
    }
    // Actions are a sibling above the canvas and its fullscreen chrome.
    fun position() {
        if(!pending || width==0 || actions.width==0) return
        val gap=context.px(8)
        val safe=rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val left=(safe?.left ?: 0)+gap
        val right=width-(safe?.right ?: 0)-actions.width-gap
        val top=max(page.top.toInt(),safe?.top ?: 0)+gap
        val bottom=min((page.top+page.windowHeight).toInt(),height-(safe?.bottom ?: 0))-actions.height-gap
        val below=page.y+target.bottom*page.scale+gap
        val above=page.y+target.top*page.scale-actions.height-gap
        actions.x=(page.x+target.centerX()*page.scale-actions.width/2).coerceIn(left.toFloat(),max(left,right).toFloat())
        actions.y=(if(below<=bottom) below else above).coerceIn(top.toFloat(),max(top,bottom).toFloat())
    }
    private fun reveal() {
        actions.visibility=VISIBLE
        position()
        invalidate()
        changed()
    }
    fun reset() {
        clip=null;path.reset();owner=-1;actions.visibility=GONE
        invalidate();changed()
    }
    fun resolve(next:()->Unit) {
        if(!pending) { next();return }
        AlertDialog.Builder(context).setTitle(context.tr("Pending selection","Есть выделение"))
            .setPositiveButton(confirm.contentDescription) { _,_->apply(moving,true);next() }
            .setNegativeButton(context.tr("Discard preview","Отменить выделение")) { _,_->reset();next() }
            .setNeutralButton(context.tr("Keep editing","Продолжить работу"),null).show()
    }
    override fun onDraw(canvas:Canvas) {
        if(!enabledTool) return
        canvas.translate(page.x,page.y);canvas.scale(page.scale,page.scale)
        paint.strokeWidth=context.px(2)/page.scale
        if(dashWidth!=paint.strokeWidth) updateDash()
        if(clip==null) canvas.drawPath(path,paint)
        else {
            canvas.drawBitmap(clip!!.second,null,target,ghost)
            canvas.save()
            canvas.translate(target.left,target.top);canvas.scale(target.width()/box.width(),target.height()/box.height())
            canvas.translate(-box.left,-box.top);canvas.drawPath(path,paint);canvas.restore()
            for(x in listOf(target.left,target.right)) for(y in listOf(target.top,target.bottom))
                canvas.drawCircle(x,y,paint.strokeWidth*2,paint)
        }
    }
    private fun updateDash() {
        dashWidth=paint.strokeWidth
        paint.pathEffect=DashPathEffect(floatArrayOf(dashWidth*4,dashWidth*2),0f)
    }
    fun handle(e:MotionEvent):Boolean {
        if(!enabledTool) return false
        if(e.actionMasked==MotionEvent.ACTION_CANCEL) {
            if(pending) {
                if(tracing) target.set(dragOrigin)
                owner=-1;reveal()
            } else reset()
            return true
        }
        val index=if(owner<0) e.actionIndex else e.findPointerIndex(owner)
        if(index<0 || e.getToolType(index)!=MotionEvent.TOOL_TYPE_STYLUS) return false
        val x=((e.getX(index)-page.x)/page.scale).coerceIn(0f,page.width)
        val y=((e.getY(index)-page.y)/page.scale).coerceIn(0f,page.height)
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN->if(owner<0) {
                owner=e.getPointerId(index)
                if(clip==null) { path.reset(); path.moveTo(x,y) }
                else {
                    dragOrigin.set(target);actions.visibility=INVISIBLE
                    startX=x-target.centerX();startY=y-target.centerY()
                }
            }
            MotionEvent.ACTION_MOVE->if(owner>=0) {
                if(clip==null) path.lineTo(x,y) else move(x-startX,y-startY)
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_POINTER_UP->if(owner==e.getPointerId(e.actionIndex)) {
                owner=-1
                if(clip==null) {
                    path.close();path.computeBounds(box,true)
                    if(box.width()>3 && box.height()>3 && hasMarks()) {
                        target=RectF(box);scale=1f;selectMode(false)
                        extract(Path(path),RectF(box)) { mask, ink->clip=mask to ink;reveal() }
                    } else reset()
                } else { move(x-startX,y-startY);reveal() }
            }
        }
        invalidate();return true
    }
    private fun move(x:Float,y:Float) {
        target=placement(box,x,y,scale,page.width.toInt(),page.height.toInt());invalidate()
    }
    private fun apply(remove:Boolean,paste:Boolean) {
        val (mask,ink)=clip ?: return
        val parts=mutableListOf<Erasure.Patch>()
        if(remove) parts+=Erasure.Patch(RectF(box),mask)
        if(paste) parts+=Erasure.Patch(RectF(target),Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888)).also { it.ink=ink }
        clip=null
        commit(Erasure(1f,0f,0f,0f).apply { restore(parts) })
        reset()
    }
    private fun menu() {
        val popup=PopupMenu(context,more)
        fun add(text:String,fn:()->Unit) { popup.menu.add(text).setOnMenuItemClickListener { fn();true } }
        with(context) {
            add(tr("Cut","Вырезать")) {
                val saved=clip ?: return@add
                val outline=Path(path)
                apply(true,false)
                path.set(outline);clip=saved;selectMode(false);reveal()
            }
            add(tr("Delete","Удалить")) { apply(true,false) }
            for(k in listOf(1.2f,.8333333f)) add(if(k>1)tr("Enlarge 20%","Увеличить на 20%") else tr("Reduce 17%","Уменьшить на 17%")) {
                scale=(scale*k).coerceIn(.1f,8f);move(target.centerX(),target.centerY());position()
            }
        }
        popup.show()
    }
}
internal fun fragment(bitmap:Bitmap,path:Path,box:RectF,k:Float):Pair<Bitmap,Bitmap> {
    val w=ceil(box.width()*k).toInt(); val h=ceil(box.height()*k).toInt()
    val mask=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
    Canvas(mask).apply {
        scale(k,k);translate(-box.left,-box.top);drawPath(path,Paint(Paint.ANTI_ALIAS_FLAG))
    }
    val ink=mask.copy(Bitmap.Config.ARGB_8888,true)
    Canvas(ink).drawBitmap(bitmap,-box.left*k,-box.top*k,Paint().apply { blendMode=BlendMode.SRC_IN })
    bitmap.recycle()
    return mask to ink
}

internal class Nib(private val ctx:Context) {
    var gain=ctx.settings.getInt("gain",100)
    var palm=ctx.settings.getBoolean("palm",true)
    var sound=ctx.settings.getBoolean("sound",false)
    private var track:AudioTrack?=null
    fun prepare() {
        if(!sound || track!=null) return
        runCatching {
            val rng=java.util.Random(721)
            val samples=ShortArray(16000) { (rng.nextGaussian()*240).toInt().toShort() }
            track=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(samples.size*2).build().apply {
                    write(samples,0,samples.size);setLoopPoints(0,samples.size,-1)
                }
        }
    }
    fun play(force:Float) { if(sound) track?.apply { if(playState!=AudioTrack.PLAYSTATE_PLAYING) { setVolume(force.coerceIn(.05f,.85f));play() } } }
    fun stop() { track?.pause() }
    fun release() { track?.release();track=null }
    fun adjusted(e:MotionEvent):MotionEvent {
        if(gain==100) return e
        val props=Array(e.pointerCount){i->MotionEvent.PointerProperties().also { e.getPointerProperties(i,it) }}
        val coords=Array(e.pointerCount){MotionEvent.PointerCoords()}
        var result:MotionEvent?=null
        for(h in 0..e.historySize) {
            val last=h==e.historySize
            coords.forEachIndexed { i,p->
                if(last) e.getPointerCoords(i,p) else e.getHistoricalPointerCoords(i,h,p)
                p.pressure=(p.pressure*gain/100f).coerceIn(0f,1f)
            }
            val time=if(last)e.eventTime else e.getHistoricalEventTime(h)
            if(result==null) result=MotionEvent.obtain(e.downTime,time,e.action,e.pointerCount,props,coords,
                e.metaState,e.buttonState,e.xPrecision,e.yPrecision,e.deviceId,e.edgeFlags,e.source,e.flags)
            else result.addBatch(time,coords,e.metaState)
        }
        return result!!
    }
    fun panel(editor:Boolean=true)=with(ctx) {
        val body=stack();body.setPadding(0,0,0,px(16))
        body.addView(label(tr("Pressure","Нажим"),20))
        val slider=SeekBar(this).apply { min=50;max=180;progress=gain;contentDescription=tr("Sensitivity","Чувствительность") }
        val row=stack(!narrow())
        val gains=listOf(140,100,72)
        val caption=label("")
        fun reflect() {
            caption.text=slider.contentDescription.toString()+"   "+gain+"%"
            gains.forEachIndexed { i,value->
                val v=row.getChildAt(i)
                v.isSelected=gain==value
                v.background=round(if(v.isSelected) 0xff745034.toInt() else MOCHA,v.isSelected)
            }
        }
        tr("Soft Normal Firm","Мягкий Обычный Жёсткий").split(" ").forEachIndexed { i,s->
            val choice=control(s).apply { setOnClickListener { slider.progress=gains[i] } }
            if(narrow()) row.addView(choice,-1,-2) else row.fill(choice)
        }
        body.addView(row);body.addView(caption);body.addView(slider,-1,px(48))
        reflect()
        slider.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s:SeekBar,p:Int,user:Boolean){ gain=p;reflect() }
            override fun onStartTrackingTouch(s:SeekBar){}
            override fun onStopTrackingTouch(s:SeekBar){}
        })
        fun toggle(title:String,on:Boolean,fn:(Boolean)->Unit) {
            body.addView(Switch(this).apply { text=title;minimumHeight=px(48);isChecked=on;setOnCheckedChangeListener { _,b->fn(b) } })
        }
        toggle(tr("Palm protection","Защита от ладони"),palm){palm=it}
        toggle(tr("Pencil sound","Звук карандаша"),sound){sound=it}
        body.addView(label(tr("Test your pen","Проверка пера")))
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=GRAPHITE;strokeCap=Paint.Cap.ROUND }
        val pad=object:ImageView(this) {
            override fun performClick():Boolean {
                super.performClick()
                return true
            }
        }
        pad.contentDescription=tr("Stylus test area","Область проверки пера")
        pad.background=round(PAPER)
        var a=0f;var b=0f;var canvas:Canvas?=null
        pad.setOnTouchListener { v,e->
            if(e.getToolType(0)!=MotionEvent.TOOL_TYPE_STYLUS) return@setOnTouchListener false
            v.parent.requestDisallowInterceptTouchEvent(e.actionMasked!=MotionEvent.ACTION_UP && e.actionMasked!=MotionEvent.ACTION_CANCEL)
            if(e.actionMasked==MotionEvent.ACTION_UP) v.performClick()
            if(canvas==null) {
                val bitmap=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
                pad.setImageBitmap(bitmap);canvas=Canvas(bitmap)
            }
            if(e.getToolType(0)==MotionEvent.TOOL_TYPE_STYLUS) {
                if(e.actionMasked==0){a=e.x;b=e.y}
                val p=(e.pressure*gain/100f).coerceIn(0f,1f)
                paint.alpha=(p*210+40).toInt();paint.strokeWidth=px(1)*(.6f+p)
                canvas!!.drawLine(a,b,e.x,e.y,paint);a=e.x;b=e.y;v.invalidate()
            }
            true
        }
        body.addView(pad,-1,px(120))
        form(tr("Pen","Перо"),body,tr("Done","Готово")) { it.dismiss() }.setOnDismissListener {
            settings.edit().putInt("gain",gain).putBoolean("palm",palm).putBoolean("sound",sound).apply()
            if(editor && sound) prepare() else release()
        }
    }
}
