package bench
import kotlin.math.*
import kotlin.system.measureNanoTime
const val W=400
const val H=800
val target=Canvas(Bitmap(W,H))
val pageImage=org.jetbrains.skia.Image.makeRaster(org.jetbrains.skia.ImageInfo.makeN32Premul(W,H),
    ByteArray(W*H*4){i-> if(i%4==3)(target.b.data[i/4] ushr 24).toByte() else 0},W*4)
val debris=PageDebris()
val renderer=CanvasStrokeRenderer()
fun run(label:String,n:Int,step:(Float,Float,Float)->Unit,preview:()->Unit,end:()->Unit,print:Boolean){
    var motion=0L
    val times=mutableListOf<Long>()
    var isolation=0L
    Count.reset()
    for(i in 1..n){
        val x=40f+2*abs(150-abs(i%300-150))
        val y=260f+i*.65f
        val pressure=.54f+.39f*sin(i*.08f)
        motion+=measureNanoTime { step(x,y,pressure) }
        if(i%16==0){
            target.c.clear(0)
            isolation+=measureNanoTime {
                target.c.saveLayer(0f,0f,W.toFloat(),H.toFloat(),null)
                target.c.drawImage(pageImage,0f,0f)
            }
            times.add(measureNanoTime{preview()})
            isolation+=measureNanoTime { target.c.restore() }
        }
    }
    val calls=Count.probes;val lines=Count.drag;val circles=Count.circles
    val up=measureNanoTime{end()}
    if(print) println(listOf(label,n,motion/1e6,times.last()/1e6,up/1e6,calls,Count.probes-calls,lines,circles,(motion+times.sum())/1e6,isolation/1e6/times.size).joinToString(","))
}
fun main(args:Array<String>){
    val peak=grain(args[0])
    val stroke=Path()
    val ink=Paint().apply{style=Paint.Style.STROKE;strokeWidth=1f}
    repeat(7){ j ->
        for(n in listOf(32,320)){
            val report=j>1
            stroke.rewind(); stroke.moveTo(40f,260f)
            run("line-proxy",n,{x,y,_ ->stroke.lineTo(x,y)},{target.drawPath(stroke,ink)},{},report)
            for(s in listOf(false,true)){
                val r66=v66.Erasure(1f,40f,260f,.54f,s)
                val page66=v66.PigmentMap(W,H,1f,renderer)
                run(if(s)"66-smudge" else "66-erase",n,{x,y,p ->
                    val next=v66.Erasure.Sample(x,y,p)
                    if(!s) page66.trail(r66,next,debris)
                    r66.samples.add(next)
                },{page66.preview(r66);r66.draw(target)},{page66.apply(r66)},report)
                val r67=v67.Erasure(1f,40f,260f,.54f,s)
                val page67=v67.PigmentMap(W,H,1f,renderer,peak)
                run(if(s)"67-smudge" else "67-erase",n,{x,y,p ->
                    val next=v67.Erasure.Sample(x,y,p)
                    if(!s) page67.trail(r67,next,debris)
                    r67.samples.add(next)
                },{page67.preview(r67);r67.draw(target)},{page67.apply(r67)},report)
            }
        }
    }
}
