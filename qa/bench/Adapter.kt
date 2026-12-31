package bench


object Count {
    var probes=0; var drag=0; var circles=0
    fun reset(){ probes=0; drag=0; circles=0 }
}
class Matrix {fun setScale(a:Float,b:Float){}}
class RectF(val x:Float=0f,val y:Float=0f,val x1:Float=0f,val y1:Float=0f) {fun setEmpty(){};fun union(o:RectF){};fun set(r:RectF){};fun union(a:Float,b:Float,c:Float,d:Float){};fun inset(a:Float,b:Float){}}
typealias BlendMode=org.jetbrains.skia.BlendMode
class Path {
    val p=org.jetbrains.skia.Path()
    val isEmpty get()=p.isEmpty
    enum class Direction { CW }
    fun moveTo(x:Float,y:Float){p.moveTo(x,y)}
    fun lineTo(x:Float,y:Float){p.lineTo(x,y)}
    fun rLineTo(x:Float,y:Float){Count.drag++;p.rLineTo(x,y)}
    fun close(){p.closePath()}
    fun addCircle(x:Float,y:Float,r:Float,d:Direction){Count.circles++;p.addCircle(x,y,r)}
    fun rewind(){p.rewind()}
    fun computeBounds(out:RectF,b:Boolean){}
}
class PathMeasure(path:Path,closed:Boolean) {
    val measure=org.jetbrains.skia.PathMeasure(path.p,closed,1f)
    val length get()=measure.length
    fun getPosTan(d:Float,p:FloatArray,t:FloatArray){
        measure.getPosition(d)?.let{p[0]=it.x;p[1]=it.y}
        measure.getTangent(d)?.let{t[0]=it.x;t[1]=it.y}
    }
}
class Paint(flags:Int=0) {
    companion object { const val ANTI_ALIAS_FLAG=1;const val FILTER_BITMAP_FLAG=2 }
    object Style {val STROKE=org.jetbrains.skia.PaintMode.STROKE}
    object Cap {val ROUND=org.jetbrains.skia.PaintStrokeCap.ROUND}
    object Join {val ROUND=org.jetbrains.skia.PaintStrokeJoin.ROUND}
    val p=org.jetbrains.skia.Paint().apply{isAntiAlias=true}
    var style by p::mode
    var strokeCap by p::strokeCap
    var strokeJoin by p::strokeJoin
    var strokeWidth by p::strokeWidth
    var alpha by p::alpha
    var color by p::color
    var blendMode by p::blendMode
}
class Bitmap(val width:Int,val height:Int,val mask:Boolean=false) {
    object Config { const val ARGB_8888=1;const val ALPHA_8=2 }
    companion object {fun createBitmap(w:Int,h:Int,c:Int)=Bitmap(w,h)}
    val image=org.jetbrains.skia.Bitmap().apply{check(allocN32Pixels(this@Bitmap.width,this@Bitmap.height)); check(width>0 && height>0)}
    init { if(demo && !mask && width==800) hatch(org.jetbrains.skia.Canvas(image),width/400f) }
    val data=IntArray(width*height){i->
        val unit=if(width==800) 2 else 1;val x=i%width/unit;val y=i/width/unit
        (if ((x+2*y)%5==0) 0 else (70+((y*400+x)*31 and 127))) shl 24
    }
    var alpha:org.jetbrains.skia.Image?=null
    fun setPixels(values:IntArray,o:Int,s:Int,x:Int,y:Int,w:Int,h:Int){
        if(width!=TILESIZE.toInt()){
            repeat(h){System.arraycopy(values,o+it*s,data,(y+it)*width+x,w)}
            return
        }
        alpha?.close()
        val bytes=ByteArray(w*h*4)
        for(i in 0 until w*h){
            val a=values[i] ushr 24
            bytes[4*i]=((values[i] and 255)*a/255).toByte()
            bytes[4*i+1]=((values[i] ushr 8 and 255)*a/255).toByte()
            bytes[4*i+2]=((values[i] ushr 16 and 255)*a/255).toByte()
            bytes[4*i+3]=a.toByte()
        }
        alpha=org.jetbrains.skia.Image.makeRaster(org.jetbrains.skia.ImageInfo.makeN32Premul(w,h),bytes,w*4)
    }
    fun getPixels(a:IntArray,o:Int,s:Int,x:Int,y:Int,w:Int,h:Int){
        Count.probes++
        if(demo && !mask) {
            for(j in 0 until h)for(i in 0 until w)a[o+j*s+i]=image.getColor(x+i,y+j)
            return
        }
        repeat(h){System.arraycopy(data,(y+it)*width+x,a,o+it*s,w)}
    }
}
fun grain(file:String):Bitmap {
    val img=org.jetbrains.skia.Image.makeFromEncoded(java.io.File(file).readBytes())
    val m=Bitmap(img.width,img.height,true)
    org.jetbrains.skia.Canvas(m.image).drawImage(img,0f,0f)
    for(i in m.data.indices) m.data[i]=m.image.getColor(i%m.width,i/m.width)
    return m
}
class Canvas(val b:Bitmap){
    val c=org.jetbrains.skia.Canvas(b.image)
    fun concat(m:Matrix){if(b.width==800)c.scale(2f,2f)}
    fun drawBitmap(image:Bitmap,src:RectF?,dst:RectF,paint:Paint){
        c.drawImageRect(image.alpha!!,org.jetbrains.skia.Rect.makeWH(TILESIZE,TILESIZE),org.jetbrains.skia.Rect.makeLTRB(dst.x,dst.y,dst.x1,dst.y1),org.jetbrains.skia.SamplingMode.LINEAR,paint.p,true)
    }
    fun drawPath(path:Path,paint:Paint){c.drawPath(path.p,paint.p)}
}
class CanvasStrokeRenderer { fun draw(a:Canvas,b:Int,m:Matrix){} }
class PageDebris {fun rubber(x:Float,y:Float,u:Float,v:Float,l:Float,owner:Any){}}
