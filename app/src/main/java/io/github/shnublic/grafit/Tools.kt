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

internal class Lasso(ctx:Context,val sheet:SheetView,val page:Viewport,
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
        set(value) { field=value; reset() }
    fun reset() { clip=null;path.reset();owner=-1;invalidate() }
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
        if(e.actionMasked==MotionEvent.ACTION_CANCEL) { reset();return true }
        val index=if(owner<0) e.actionIndex else e.findPointerIndex(owner)
        if(index<0 || e.getToolType(index)!=MotionEvent.TOOL_TYPE_STYLUS) return false
        val x=((e.getX(index)-page.x)/page.scale).coerceIn(0f,page.width)
        val y=((e.getY(index)-page.y)/page.scale).coerceIn(0f,page.height)
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN->if(owner<0) {
                owner=e.getPointerId(index)
                if(clip==null) { path.reset(); path.moveTo(x,y) }
                else { startX=x-target.centerX();startY=y-target.centerY() }
            }
            MotionEvent.ACTION_MOVE->if(owner>=0) {
                if(clip==null) path.lineTo(x,y) else move(x-startX,y-startY)
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_POINTER_UP->if(owner==e.getPointerId(e.actionIndex)) {
                owner=-1
                if(clip==null) {
                    path.close();path.computeBounds(box,true)
                    if(box.width()>3 && box.height()>3 && sheet.hasMarks) {
                        target=RectF(box);scale=1f;moving=true
                        extract(Path(path),RectF(box)) { mask, ink->clip=mask to ink;menu() }
                    } else reset()
                } else menu()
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
        sheet.composite(Erasure(1f,0f,0f,0f).apply { restore(parts) })
        reset()
    }
    private fun menu() {
        val popup=PopupMenu(context,this,Gravity.CENTER)
        fun add(text:String,fn:()->Unit) { popup.menu.add(text).setOnMenuItemClickListener { fn();true } }
        with(context) {
            add(tr("Move · drag with pen","Переместить пером")) { moving=true }
            add(tr("Copy · drag with pen","Копировать пером")) { moving=false }
            add(tr("Cut","Вырезать")) { val saved=clip; apply(true,false);clip=saved;moving=false;invalidate() }
            add(tr("Delete","Удалить")) { apply(true,false) }
            for(k in listOf(1.2f,.8333333f)) add(if(k>1)tr("Enlarge 20%","Увеличить на 20%") else tr("Reduce 17%","Уменьшить на 17%")) {
                scale=(scale*k).coerceIn(.1f,8f);move(target.centerX(),target.centerY());post { menu() }
            }
            add(tr("Apply","Применить")) { apply(moving,true) }
            add(tr("Cancel","Отмена")) { reset() }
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
