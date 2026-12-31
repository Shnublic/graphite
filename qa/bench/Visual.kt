package bench

import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import java.io.File

const val TILESIZE=32f
var demo=false
private const val w=520
private const val h=240

fun hatch(c:org.jetbrains.skia.Canvas,scale:Float){
    c.clear(0)
    val pencil=org.jetbrains.skia.Paint().apply { color=0xcc332d28.toInt();isAntiAlias=true;strokeWidth=1f }
    c.save()
    c.scale(scale,scale)
    c.drawLine(200f,10f,200f,130f,pencil)
    c.restore()
}

fun main(args:Array<String>){
    val peak=grain(args[1])
    demo=true
    val paper=Image.makeFromEncoded(File(args[0]).readBytes())
    val profiles=File("profile.csv")
    profiles.writeText("case,x_dp,mean_alpha_255\n")
    fun render(label:String?=null,draw:(Canvas)->Unit={}):ByteArray {
        val layer=Canvas(Bitmap(w,h))
        layer.c.scale(10f,10f)
        layer.c.translate(-174f,-58f)
        hatch(layer.c,1f)
        layer.c.scale(1f/3,1f/3)
        draw(layer)
        if(label!=null){
            val a=(-25..25).associateWith { x ->
                (100 until 140).flatMap { y -> (-5..4).map { dx ->
                    layer.b.image.getColor(w/2+x*10+dx,y) ushr 24
                }}.average()
            }
            profiles.appendText(a.map { (x,v) -> "$label,$x,$v\n" }.joinToString(""))
            println("$label alpha -10,-6,-3,-2,0,2,3,6,10,14 dp: "+listOf(-10,-6,-3,-2,0,2,3,6,10,14).map{a[it]})
        }
        val out=Surface.makeRasterN32Premul(w,h)
        out.canvas.drawImageRect(paper,org.jetbrains.skia.Rect.makeLTRB(522f,174f,678f,246f),
            org.jetbrains.skia.Rect.makeWH(w.toFloat(),h.toFloat()),org.jetbrains.skia.SamplingMode.LINEAR,null,true)
        out.canvas.drawImage(Image.makeFromBitmap(layer.b.image),0f,0f)
        val png=out.makeImageSnapshot().encodeToData()!!.bytes
        if(label!=null) {
            val file=File("$label.png")
            file.writeBytes(png)
            val decoded=Surface.makeRasterN32Premul(w,h)
            decoded.canvas.drawImage(Image.makeFromEncoded(file.readBytes()),0f,0f)
            check(decoded.makeImageSnapshot().encodeToData()!!.bytes.contentEquals(png))
        }
        return png
    }
    val before=render("before")
    fun verify(label:String,commit:()->Boolean,draw:(Canvas)->Unit):ByteArray {
        val live=render(null,draw)
        check(commit())
        val dry=render(label,draw)
        check(live.contentEquals(dry) && !before.contentEquals(dry))
        return dry
    }
    for(dir in listOf(1,-1)) for(p in listOf(.1f,.9f)){
        val start=200f-dir*60f
        val name=(if(dir==1)"right" else "left")+"-"+(p*100).toInt()
        run {
            val page=v66.PigmentMap(1200,420,3f,renderer)
            val rub=v66.Erasure(3f,start*3,210f,p,true)
            for(i in 1..120) {
                rub.samples.add(v66.Erasure.Sample((start+dir*i)*3,210f,p))
                if(i%16==0) page.preview(rub)
            }
            page.preview(rub)
            verify("v66-$name",{page.apply(rub)},rub::draw)
        }
        run {
            val page=v67.PigmentMap(1200,420,3f,renderer,peak)
            val rub=v67.Erasure(3f,start*3,210f,p,true)
            for(i in 1..120) {
                rub.samples.add(v67.Erasure.Sample((start+dir*i)*3,210f,p))
                if(i%16==0) {
                    page.preview(rub)
                    if(i==48) check(render(null,rub::draw).contentEquals(before))
                    if(i==64) check(!render(null,rub::draw).contentEquals(before))
                }
            }
            page.preview(rub)
            val dry=verify("v67-$name",{page.apply(rub)},rub::draw)
            // The committed contact grid must expose the tail to the next pass.
            // At 9 dp a light tip (<7 dp) cannot touch the original vertical.
            val follow=v67.Erasure(3f,(200f+9*dir)*3,150f,.1f,true)
            follow.samples.add(v67.Erasure.Sample((200f+9*dir)*3,270f,.1f))
            check(page.apply(follow))
            val history=v67.SheetHistory()
            val marks=listOf(v67.Mark(0,emptyList()))
            history.append(marks)
            history.commit(rub)
            fun replay()=render { layer -> history.marks.single().erasures.forEach { it.draw(layer) } }
            history.undo { it }
            check(replay().contentEquals(before) && history.cuts==0)
            history.redo { it }
            check(replay().contentEquals(dry) && history.cuts==1)
            history.clear()
            history.undo { it }
            check(replay().contentEquals(dry))
            history.redo { it }
            check(history.marks.isEmpty() && history.cuts==0)
            history.undo { it }
            history.undo { it }
            history.undo { it }
            history.redo { it }
            check(replay().contentEquals(before) && history.canRedo)
            history.append(marks)
            check(!history.canRedo)
        }
    }
    comparison()
}

private fun comparison() {
    val board=Surface.makeRasterN32Premul(1152,1176)
    val canvas=board.canvas
    canvas.clear(0xfffaf8f3.toInt())
    val face=org.jetbrains.skia.FontMgr.default.matchFamilyStyle("Segoe UI",org.jetbrains.skia.FontStyle.NORMAL)
    val ink=org.jetbrains.skia.Paint().apply { color=0xff312e29.toInt();isAntiAlias=true }
    fun text(s:String,x:Int,y:Int,size:Int) {
        canvas.drawString(s,x.toFloat(),y.toFloat(),org.jetbrains.skia.Font(face,size.toFloat()),ink)
    }
    text("Графит   /   Направление растушёвки",44,61,36)
    text("Одна линия толщиной 1 dp  ·  Свет выключен  ·  Бумага «Акварельная»",45,103,22)
    fun sample(id:String,label:String,x:Int,y:Int) {
        text(label,x,y-18,22)
        canvas.drawImage(Image.makeFromEncoded(File("$id.png").readBytes()),x.toFloat(),y.toFloat())
    }
    sample("before","До прохода",44,175)
    sample("v66-right-90","0.6.6    /    Вправо, нажим 90%",588,175)
    for ((i,p) in listOf(10,90).withIndex()){
        sample("v67-left-$p","0.6.7    /    Влево, нажим $p%",44,501+320*i)
        sample("v67-right-$p","0.6.7    /    Вправо, нажим $p%",588,501+320*i)
    }
    text("Срезы Skia на ПК   /   52 × 24 dp   /   10 пикселей на dp",44,1128,21)
    File("Grafit-0.6.7-comparison.png").writeBytes(board.makeImageSnapshot().encodeToData()!!.bytes)
}
