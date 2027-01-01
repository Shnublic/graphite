package io.github.shnublic.grafit

import android.content.Context
import android.graphics.*
import android.graphics.pdf.*
import android.os.ParcelFileDescriptor
import androidx.ink.brush.*
import androidx.ink.strokes.*
import java.io.*
import java.util.zip.*

internal val Context.shelf get() = Shelf(File(filesDir,"library"))
internal val Context.settings get() = getSharedPreferences("Graphite",Context.MODE_PRIVATE)
internal fun Context.tr(en:String, ru:String) = if(resources.configuration.locales[0].language=="ru") ru else en

internal fun DataOutputStream.ink(marks:List<Mark>) {
    var budget=16000000L
    require(marks.size<=100000)
    writeInt(marks.size)
    if(marks.isEmpty()) return
    val zip=Deflater(Deflater.BEST_SPEED)
    try {
        val dst=DeflaterOutputStream(this,zip,32768)
        val out=DataOutputStream(dst.buffered())
        val p=StrokeInput()
        with(out) {
            fun pixels(b:Bitmap) {
                budget-=b.width.toLong()*b.height
                require(budget>=0 && b.width<=8192 && b.height<=8192)
                val a=IntArray(b.width*b.height)
                b.getPixels(a,0,b.width,0,0,b.width,b.height)
                writeInt(b.width); writeInt(b.height)
                for(c in a) writeInt(c)
            }
            for(m in marks) {
                writeInt(m.lead.ordinal)
                val inputs=m.stroke.inputs
                budget-=inputs.size*8L
                require(inputs.size in 1..1000000 && budget>=0 && m.erasures.size<=100000)
                writeInt(inputs.size)
                repeat(inputs.size) {
                    inputs.populate(it,p)
                    writeFloat(p.x); writeFloat(p.y); writeLong(p.elapsedTimeMillis)
                    writeFloat(p.strokeUnitLengthCm); writeFloat(p.pressure)
                    writeFloat(p.tiltRadians); writeFloat(p.orientationRadians)
                }
                writeInt(m.erasures.size)
                for(r in m.erasures) {
                    require(r.patches.size<=100000)
                    writeBoolean(r.smudging); writeInt(r.patches.size)
                    for(part in r.patches) {
                        with(part.box) { writeFloat(left); writeFloat(top); writeFloat(right); writeFloat(bottom) }
                        pixels(part.cut); writeBoolean(part.ink!=null); part.ink?.let(::pixels)
                    }
                }
            }
        }
        out.flush(); dst.finish()
    } finally { zip.end() }
}
internal fun File.marks(paper:SurfacePaper):List<Mark> = input().use { stream ->
    val e=stream.header()
    val size=stream.count(100000)
    if(size==0) { require(stream.read()==-1); return emptyList() }
    var budget=16000000
    DataInputStream(InflaterInputStream(stream).buffered()).use { data ->
        with(data) {
            fun number()=readFloat().also { require(it in -65536f..65536f) }
            fun pixels():Bitmap {
                val w=count(8192); val h=count(8192)
                budget-=w*h; require(budget>=0 && w*h>0)
                return Bitmap.createBitmap(IntArray(w*h){readInt()},w,h,Bitmap.Config.ARGB_8888)
            }
            List(size) {
                val lead=Lead.entries[count(2)]
                val batch=MutableStrokeInputBatch()
                val n=count(1000000); budget-=8*n; require(n>0 && budget>=0)
                repeat(n) {
                    batch.add(InputToolType.STYLUS,number(),number(),readLong(),number(),number(),number(),number())
                }
                Mark(lead,Stroke(paper.pencils.getValue(lead),batch),List(count(100000)) {
                    val rub=Erasure(e.density,0f,0f,0f,readBoolean())
                    rub.restore(List(count(100000)) {
                        val box=RectF(number(),number(),number(),number()); require(!box.isEmpty)
                        Erasure.Patch(box,pixels()).also { if(readBoolean()) it.ink=pixels() }
                    })
                    rub
                })
            }.also { require(read()==-1) }
        }
    }
}

internal fun backgroundLayer(c:Canvas,w:Int,h:Int,rule:Int,image:Bitmap?,brightness:Int) {
    if(image!=null) {
        val level=brightness*255/100
        val paint=Paint(Paint.FILTER_BITMAP_FLAG)
        if(level!=255) paint.colorFilter=LightingColorFilter(Color.rgb(level,level,level),0)
        c.drawBitmap(image,null,Rect(0,0,w,h),paint)
    }
    if(rule==0) return
    val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0x505c4936; strokeWidth=w/960f }
    val step=w/(if(rule==1) 18f else 28f)
    var y=step
    while(y<h) {
        if(rule!=3) c.drawLine(0f,y,w.toFloat(),y,p)
        else for(i in 1..27) c.drawCircle(step*i,y,w/560f,p)
        y+=step
    }
    if(rule==2) for(i in 1..27) c.drawLine(step*i,0f,step*i,h.toFloat(),p)
}

internal fun File.pdf() = PdfRenderer(ParcelFileDescriptor.open(this,ParcelFileDescriptor.MODE_READ_ONLY))
internal fun File.photo() = ImageDecoder.decodeBitmap(ImageDecoder.createSource(this)) { decoder, info, _ ->
    val size=info.size
    val s=exportScale(size.width,size.height)
    decoder.setTargetSize(maxOf(1,(size.width*s).toInt()),maxOf(1,(size.height*s).toInt()))
    decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
}
internal fun Shelf.ground(e:Entry):Bitmap? {
    if(e.source=="") return null
    val src=asset(e.source)
    if(e.index<0) return src.photo()
    return src.pdf().use { pdf -> pdf.openPage(e.index).use { page ->
        Bitmap.createBitmap(e.width,e.height,Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            page.render(this,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    } }
}
internal fun Context.imageOf(e:Entry,src:Shelf=shelf,file:File=src.file(e.id)):Bitmap {
    val paper=SurfacePaper(assets,Stock.entries[e.stock],e.density)
    return renderSheet(e.width,e.height,paper.sheet,file.marks(paper),TextureBitmapStore { paper.textures[it] },e.rule,src.ground(e).takeIf { e.visible })
}
internal fun Shelf.preview(e:Entry,bitmap:Bitmap) {
    val s=minOf(360f/bitmap.width,480f/bitmap.height,1f)
    val small=Bitmap.createScaledBitmap(bitmap,maxOf(1,(s*bitmap.width).toInt()),maxOf(1,(s*bitmap.height).toInt()),true)
    thumb(e.id).atomic { check(small.compress(Bitmap.CompressFormat.JPEG,88,it)) }
    if(small!==bitmap) small.recycle()
    bitmap.recycle()
}
internal fun Context.exportBook(rows:List<Entry>,out:OutputStream) {
    require(rows.isNotEmpty())
    val doc=PdfDocument()
    try {
        rows.forEachIndexed { i,e ->
            val image=imageOf(e)
            val w=when(e.format){1->420;2->595;else->e.width}
            val h=maxOf(1,(w.toFloat()*e.height/e.width).toInt())
            val page=doc.startPage(PdfDocument.PageInfo.Builder(w,h,i+1).create())
            page.canvas.drawBitmap(image,null,Rect(0,0,w,h),Paint(Paint.FILTER_BITMAP_FLAG))
            doc.finishPage(page)
            image.recycle()
        }
        doc.writeTo(out)
    } finally { doc.close() }
}

