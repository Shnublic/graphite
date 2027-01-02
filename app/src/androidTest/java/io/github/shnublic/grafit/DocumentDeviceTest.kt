package io.github.shnublic.grafit

import android.graphics.*
import android.content.Intent
import androidx.ink.brush.*
import androidx.ink.strokes.*
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.*
import java.io.*

class DocumentDeviceTest {
    private val test=InstrumentationRegistry.getInstrumentation()
    private val ctx=test.targetContext
    @Test fun launcherOpensLibrary() {
        val intent=ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!
        val activity=test.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        try { assertTrue(activity is LibraryActivity) } finally { test.runOnMainSync { activity.finish() } }
    }
    @Test fun lassoUndoOpenPhotoAndPdf() {
        val book=Entry(title="Device")
        val src=uid()
        val page=Entry(book=book.id,title="Ink",width=480,height=640,source=src)
        val paper=SurfacePaper(ctx.assets,Stock.RECYCLED,page.density)
        val inputs=MutableStrokeInputBatch()
        for(i in 0..50) inputs.add(InputToolType.STYLUS,50f+i,50f+i,i.toLong(),pressure=.6f)
        val history=SheetHistory()
        history.append(listOf(Mark(Lead.HB,Stroke(paper.pencils.getValue(Lead.HB),inputs))))
        val ink=renderSheet(480,640,paper.sheet,history.marks,TextureBitmapStore { paper.textures[it] },transparent=true)
        val bounds=RectF(25f,25f,125f,125f)
        val (mask,fragment)=fragment(ink,Path().apply { addOval(bounds,Path.Direction.CW) },bounds,1f)
        assertEquals(0,mask.getPixel(0,0))
        assertTrue(Color.alpha(mask.getPixel(50,50))>0)
        val box=placement(bounds,470f,620f,2f,480,640)
        assertEquals(480f,box.right,0f)
        assertEquals(640f,box.bottom,0f)
        val rub=Erasure(3f,0f,0f,0f)
        rub.restore(listOf(Erasure.Patch(bounds,mask),Erasure.Patch(box).apply { this.ink=fragment }))
        history.commit(rub);history.undo { it };assertEquals(0,history.cuts)
        history.redo { it };assertEquals(1,history.cuts)
        val shelf=ctx.shelf
        val pdf=File(ctx.cacheDir,uid())
        try {
            shelf.asset(src).atomic { out->assertTrue(mask.compress(Bitmap.CompressFormat.PNG,100,out)) }
            shelf.put(book);shelf.put(page){it.ink(history.marks)}
            val restored=shelf.file(page.id).marks(paper).single()
            assertEquals(51,restored.stroke.inputs.size)
            assertEquals(box,restored.erasures.single().patches.last().box)
            assertEquals(100,shelf.ground(page)!!.width)
            val png=ByteArrayOutputStream()
            assertTrue(ctx.imageOf(page).compress(Bitmap.CompressFormat.PNG,100,png))
            assertEquals(480,BitmapFactory.decodeStream(png.toByteArray().inputStream()).width)
            pdf.outputStream().use { ctx.exportBook(listOf(page,page),it) }
            pdf.pdf().use { assertEquals(2,it.pageCount) }
        } finally {
            pdf.delete();shelf.asset(src).delete();shelf.file(page.id).delete();shelf.file(book.id).delete()
        }
    }
    @Test fun lassoCopyPersistsAfterReopening() {
        val shelf=ctx.shelf
        val book=Entry(title="Copy regression")
        val page=Entry(book=book.id,title="Copy",width=480,height=640)
        val paper=SurfacePaper(ctx.assets,Stock.RECYCLED,page.density)
        val inputs=MutableStrokeInputBatch()
        for(i in 0..50) inputs.add(InputToolType.STYLUS,50f+i,50f+i,i.toLong(),pressure=.6f)
        val history=SheetHistory()
        history.append(listOf(Mark(Lead.HB,Stroke(paper.pencils.getValue(Lead.HB),inputs))))
        val bounds=RectF(25f,25f,125f,125f)
        val (_,pigment)=fragment(renderSheet(480,640,paper.sheet,history.marks,TextureBitmapStore { paper.textures[it] },transparent=true),Path().apply { addRect(bounds,Path.Direction.CW) },bounds,1f)
        val target=placement(bounds,300f,400f,1f,480,640)
        val rub=Erasure(1f,0f,0f,0f).apply {
            restore(listOf(Erasure.Patch(target,Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888)).also { it.ink=pigment }))
        }
        history.commit(rub)
        history.undo { it };assertEquals(0,history.cuts)
        history.redo { it };assertEquals(1,history.cuts)
        try {
            shelf.put(book);shelf.put(page) { it.ink(history.marks) }
            val loaded=shelf.file(page.id).marks(paper)
            assertEquals(51,loaded.single().stroke.inputs.size)
            val patch=loaded.single().erasures.single().patches.single()
            assertEquals(target,patch.box);assertEquals(0,patch.cut.getPixel(0,0));assertTrue(pigment.sameAs(patch.ink!!))
            val rendered=renderSheet(480,640,paper.sheet,loaded,TextureBitmapStore { paper.textures[it] },transparent=true)
            fun hasPigment(rect:RectF):Boolean {
                for(y in rect.top.toInt() until rect.bottom.toInt()) for(x in rect.left.toInt() until rect.right.toInt()) if(Color.alpha(rendered.getPixel(x,y))>0) return true
                return false
            }
            assertTrue(hasPigment(bounds));assertTrue(hasPigment(target))
        } finally { shelf.file(page.id).delete();shelf.file(book.id).delete() }
    }

}
