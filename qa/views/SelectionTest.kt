package io.github.shnublic.grafit

import android.app.AlertDialog
import android.content.DialogInterface
import android.graphics.*
import android.os.Looper
import android.view.*
import android.widget.*
import java.io.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[35],qualifiers="ru-rRU-w360dp-h800dp-xhdpi")
class SelectionTest {
    private lateinit var host:FrameLayout
    private lateinit var tool:Lasso
    private lateinit var source:Bitmap
    private val edits=mutableListOf<Erasure>()
    private val page=Viewport()
    private fun open() {
        val a=Robolectric.buildActivity(LibraryActivity::class.java).setup().get()
        disk.submit {}.get()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val metrics=a.resources.displayMetrics
        val w=metrics.widthPixels;val h=metrics.heightPixels
        page.resize(w,h)
        source=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        Canvas(source).drawCircle(170f,220f,54f,Paint(Paint.ANTI_ALIAS_FLAG).apply { color=GRAPHITE })
        host=FrameLayout(a).apply { setBackgroundColor(PAPER) }
        host.addView(ImageView(a).apply { setImageBitmap(source) })
        tool=Lasso(a,page,{true},{ edits+=it },{}) { path,box,done->
            val pair=fragment(source.copy(Bitmap.Config.ARGB_8888,true),path,box,1f)
            done(pair.first,pair.second)
        }
        tool.enabledTool=true
        host.addView(tool)
        host.addView(tool.actions,FrameLayout.LayoutParams(-2,-2))
        a.setContentView(host)
        layout()
        pen(0,80,135);pen(2,245,123);pen(2,262,304);pen(2,83,313);pen(1,80,135)
        assertTrue(tool.pending)
        layout()
    }
    private fun layout() {
        val w=page.width.toInt();val h=page.height.toInt()
        host.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
        host.layout(0,0,w,h)
        tool.position()
    }
    private fun pen(action:Int,x:Int,y:Int) {
        val props=MotionEvent.PointerProperties().apply { id=0;toolType=MotionEvent.TOOL_TYPE_STYLUS }
        val coords=MotionEvent.PointerCoords().apply { this.x=x.toFloat();this.y=y.toFloat();pressure=.65f }
        val e=MotionEvent.obtain(0,10,action,1,arrayOf(props),arrayOf(coords),0,0,1f,1f,0,0,InputDevice.SOURCE_STYLUS,0)
        try { assertTrue(tool.handle(e)) } finally { e.recycle() }
    }
    private fun drag() { pen(0,170,220);pen(2,390,475);pen(1,420,510);layout() }
    private fun children(v:View):List<View> = listOf(v)+if(v is ViewGroup) (0 until v.childCount).flatMap { children(v.getChildAt(it)) } else emptyList()
    private fun button(label:String)=children(tool.actions).first { it.contentDescription==label || (it as? TextView)?.text?.toString()==label }
    private fun capture(name:String) {
        layout()
        val panel=tool.actions
        assertEquals(View.VISIBLE,panel.visibility)
        assertTrue(panel.x>=0 && panel.y>=0 && panel.x+panel.width<=host.width && panel.y+panel.height<=host.height)
        for(v in children(panel).filter { it.isClickable }) {
            assertTrue(v.width>=v.context.px(48) && v.height>=v.context.px(48))
            if(v is TextView) for(i in 0 until v.lineCount) {
                assertEquals(0,v.layout.getEllipsisCount(i))
                assertTrue(v.layout.getLineWidth(i)<=v.layout.width+2)
            }
        }
        val b=Bitmap.createBitmap(host.width,host.height,Bitmap.Config.ARGB_8888)
        host.draw(Canvas(b))
        File("build/screens").mkdirs()
        File("build/screens/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG,100,it) }
    }
    private fun result():Bitmap {
        val b=source.copy(Bitmap.Config.ARGB_8888,true)
        val c=Canvas(b)
        edits.forEach { it.draw(c) }
        return b
    }
    @Test fun placeOnceAndExportPixels() {
        open();drag();capture("phone-copy")
        val ok=button("Вставить копию")
        ok.performClick();ok.performClick()
        assertFalse(tool.pending);assertEquals(1,edits.size)
        assertEquals(1,edits.single().patches.size)
        val bytes=ByteArrayOutputStream()
        assertTrue(result().compress(Bitmap.CompressFormat.PNG,100,bytes))
        val b=BitmapFactory.decodeStream(bytes.toByteArray().inputStream())
        assertEquals(GRAPHITE,b.getPixel(170,220))
        assertEquals(GRAPHITE,b.getPixel(420,510))
    }
    @Test fun moveIsOneEdit() {
        open();button("Перенос").performClick();drag();capture("phone-move")
        button("Применить перенос").performClick()
        assertEquals(2,edits.single().patches.size)
        assertEquals(0,result().getPixel(170,220))
        assertEquals(GRAPHITE,result().getPixel(420,510))
    }
    @Test fun cancelLeavesSource() {
        open();drag();button("Отмена").performClick()
        assertTrue(edits.isEmpty());assertFalse(tool.pending);assertTrue(source.sameAs(result()))
    }
    @Test fun interruptedDragRetainsPreviousPosition() {
        open();drag();pen(0,420,510);pen(2,200,600);pen(3,200,600)
        button("Вставить копию").performClick()
        assertEquals(GRAPHITE,result().getPixel(420,510))
    }
    @Test fun switchRequiresChoice() {
        open();drag()
        var switched=false
        fun request()=tool.resolve { switched=true;tool.enabledTool=false }
        request()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_NEUTRAL).performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(tool.pending);assertFalse(switched)
        request()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(switched);assertFalse(tool.pending);assertEquals(1,edits.size)
    }
    @Test @Config(qualifiers="en-rUS-w320dp-h640dp-xhdpi") fun compactEdge() {
        RuntimeEnvironment.setFontScale(1.35f)
        open();pen(0,170,220);pen(2,620,1260);pen(1,635,1278)
        capture("compact-copy")
        button("Place copy").performClick()
        val bounds=edits.single().patches.single().box
        assertEquals(page.width,bounds.right,.01f);assertEquals(page.height,bounds.bottom,.01f)
    }
}
