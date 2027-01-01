package io.github.shnublic.grafit

import android.graphics.*
import android.os.Looper
import android.widget.*
import android.view.View
import android.view.ViewGroup
import java.io.File
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[35],qualifiers="ru-rRU-w360dp-h800dp-xhdpi")
class LayoutCaptureTest {
    private fun drain() {
        disk.submit {}.get()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }
    private fun views(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
    private fun find(root:View,vararg labels:String)=views(root).first { it.contentDescription?.toString() in labels || (it as? TextView)?.text?.toString() in labels }
    private fun latest()=ShadowDialog.getLatestDialog().window!!.decorView
    private fun snap(name:String,decor:View) {
        val dir=File("build/screens").apply { mkdirs() }
        val m=decor.resources.displayMetrics
        val w=m.widthPixels;val h=m.heightPixels
        decor.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
        decor.layout(0,0,w,h)
        val b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(b))
        File(dir,"$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG,100,it) }
        val min=(48*m.density).toInt()
        val shown=views(decor).filter { it.isShown }
        val invalid=shown.filter { it.isClickable && (it.width < min || it.height < min) }
        File(dir,"$name-touch.txt").writeText(invalid.joinToString("\n") { "${it.javaClass.simpleName} ${it.width}x${it.height} ${it.contentDescription}" })
        val visible=shown.filterIsInstance<TextView>()
        File(dir,"$name.txt").writeText(visible.joinToString("\n") { t->
            val l=t.layout
            val cuts=l!=null && (0 until l.lineCount).any { l.getEllipsisCount(it)>0 || l.getLineWidth(it)>l.width+2 }
            "${t.width}x${t.height} ${if(cuts)"CLIP" else ""} ${t.text} ${t.contentDescription}"
        })
        Assert.assertTrue(name,visible.isNotEmpty())
        Assert.assertTrue(name+" undersized "+invalid,invalid.isEmpty())
        Assert.assertFalse(name+" clipped",File(dir,"$name.txt").readText().contains(" CLIP "))
    }
    private fun runViews(prefix:String) {
        val ctx=RuntimeEnvironment.getApplication()
        ctx.settings.edit().putBoolean("connected",true).putBoolean("auto",true).remove("local18").commit()
        val launcher=ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        Assert.assertEquals(LibraryActivity::class.java.name,launcher!!.component!!.className)
        val c=Robolectric.buildActivity(LibraryActivity::class.java).setup()
        val a=c.get()
        drain()
        Assert.assertFalse(a.settings.getBoolean("connected",true))
        Assert.assertFalse(a.settings.getBoolean("auto",true))
        val root=a.window.decorView
        snap(prefix+"empty",root)
        val books=List(4){Entry(title=listOf("Наброски","Дневник","Работа","Идеи")[it],cover=it,rule=it)}
        books.forEach { a.shelf.put(it) }
        val page=a.newPage(books[0],"Лист 1")
        a.shelf.put(page)
        a.settings.edit().putString("last",page.id).apply()
        c.pause().resume();drain()
        snap(prefix+"library",root)
        find(root,"Новый блокнот","New notebook").performClick();drain()
        snap(prefix+"create",latest())
        ShadowDialog.getLatestDialog().dismiss();drain()
        find(root,"Настройки","Settings").performClick();drain()
        snap(prefix+"settings",latest())
        find(latest(),"Калибровка пера","Pen calibration").performClick();drain()
        snap(prefix+"pen",latest())
        val done=find(latest(),"Готово","Done")
        val point=IntArray(2)
        done.getLocationInWindow(point)
        Assert.assertTrue(point[1]+done.height<=a.resources.displayMetrics.heightPixels)
        done.performClick();drain()
        find(latest(),"Готово","Done").performClick();drain()
        views(root).first { it.contentDescription?.startsWith("Наброски\n")==true }.performClick()
        snap(prefix+"pages",root)
        for(quick in listOf(false,true)) {
            val controls=WritingControls(a,quick,"1",a.button(R.drawable.tick,"Saved"){}){}
            val host=a.stack().apply {
                setBackgroundColor(GRAPHITE)
                addView(controls.bar,-1,a.px(56))
                addView(controls.strip,-2,a.px(52))
            }
            a.setContentView(host)
            snap(prefix+if(quick)"quick" else "tools",root)
            Assert.assertTrue(controls.tools.width<=controls.strip.width)
        }
        c.pause().stop().destroy()
    }
    @Test fun phone()=runViews("phone-")
    @Test @Config(qualifiers="ru-rRU-w320dp-h640dp-xhdpi") fun largeText() {
        RuntimeEnvironment.setFontScale(1.3f);runViews("large-")
    }
    @Test @Config(qualifiers="en-rUS-w800dp-h360dp-land-xhdpi") fun landscape()=runViews("wide-")
    @Test @Config(qualifiers="en-rUS-w320dp-h640dp-xhdpi") fun compact() {
        RuntimeEnvironment.setFontScale(1.35f);runViews("compact-")
    }
    @Test @Config(qualifiers="ru-rRU-w760dp-h1024dp-xhdpi") fun tablet()=runViews("tablet-")
    @Test fun createAndNavigate() {
        val a=Robolectric.buildActivity(LibraryActivity::class.java).setup().get()
        drain()
        val root=a.window.decorView
        find(root,"Новый блокнот").performClick();drain()
        views(latest()).filterIsInstance<EditText>().first().setText("Поле")
        for(title in listOf("Олива","Клетка","A5","Создать")) find(latest(),title).performClick()
        drain()
        val book=a.shelf.all().single()
        Assert.assertEquals("Поле",book.title)
        Assert.assertEquals(3,book.cover);Assert.assertEquals(2,book.rule);Assert.assertEquals(1,book.format)
        find(root,"Новый лист").performClick();drain()
        val launched=Shadows.shadowOf(a).nextStartedActivity
        Assert.assertEquals(MainActivity::class.java.name,launched.component!!.className)
        Assert.assertEquals(a.shelf.pages(book.id).single().id,launched.getStringExtra("page"))
    }
    @Test fun localBackup() {
        val a=Robolectric.buildActivity(LibraryActivity::class.java).setup().get()
        drain()
        find(a.window.decorView,"Настройки").performClick();drain()
        for((name,code) in listOf("Сохранить ZIP" to 3,"Восстановить из ZIP" to 4)) {
            find(latest(),name).performClick()
            val request=Shadows.shadowOf(a).nextStartedActivityForResult
            Assert.assertEquals(code,request.requestCode)
            Assert.assertEquals("application/zip",request.intent.type)
        }
    }
}
