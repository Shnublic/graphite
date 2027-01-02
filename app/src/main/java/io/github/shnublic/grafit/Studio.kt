package io.github.shnublic.grafit

import android.app.*
import android.content.*
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.*
import android.view.*
import android.widget.*

internal fun Context.button(icon:Int,title:String,click:()->Unit)=control("").apply {
    setCompoundDrawablesWithIntrinsicBounds(icon,0,0,0)
    setPadding(px(12),0,px(12),0)
    compoundDrawableTintList=ColorStateList.valueOf(IVORY)
    contentDescription=title
    tooltipText=title
    setOnClickListener { click() }
}
internal fun Context.line(title:String,icon:Int,click:()->Unit)=control(title).apply {
    setSingleLine(false);minimumHeight=px(48)
    gravity=Gravity.CENTER_VERTICAL
    setPadding(px(10),px(8),px(10),px(8))
    background=RippleDrawable(ColorStateList.valueOf(0x33ffffff),round(MOCHA),null)
    setCompoundDrawablesWithIntrinsicBounds(icon,0,0,0)
    compoundDrawableTintList=ColorStateList.valueOf(AMBER)
    compoundDrawablePadding=px(8)
    setOnClickListener { click() }
}
internal fun Context.heading(title:String)=label(title,20).apply {
    typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    setPadding(px(3),px(20),px(3),px(10))
}
internal fun Context.form(title:String,body:View,done:String,save:(Dialog)->Unit):Dialog {
    val d=Dialog(this,R.style.Studio)
    val root=d.frame()
    val bar=stack(true)
    bar.addView(button(R.drawable.nav_back,tr("Back","Назад")) { d.dismiss() })
    bar.fill(label(title,19).apply { typeface=Typeface.DEFAULT_BOLD })
    root.addView(bar)
    root.addView(ScrollView(this).apply { addView(body) },LinearLayout.LayoutParams(-1,0,1f))
    root.addView(action(done){ save(d) },-1,-2)
    d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    d.show()
    return d
}
private fun Dialog.frame():LinearLayout {
    val root=context.stack()
    root.setBackgroundColor(GRAPHITE)
    root.setOnApplyWindowInsetsListener { _,i->
        val b=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
        root.setPadding(context.px(16)+b.left,b.top,context.px(16)+b.right,context.px(12)+b.bottom)
        i
    }
    setContentView(root)
    return root
}
internal fun Context.narrow()=resources.configuration.screenWidthDp<360 || resources.configuration.fontScale>1.1f
internal fun Activity.preferencesPage(count:Int,pick:(Int)->Unit) {
    val body=stack()
    body.addView(heading(tr("On this device","На этом устройстве")))
    body.addView(label(tr("Notebooks: $count\nEdits save automatically. Wait for the check mark before closing.","Блокноты: $count\nЗаписи сохраняются автоматически. Перед выходом дождитесь галочки."),16))
    body.addView(heading(tr("Backup","Резервная копия")))
    body.addView(line(tr("Save ZIP","Сохранить ZIP"),R.drawable.outbox){pick(3)})
    body.addView(Space(this),1,px(4))
    body.addView(line(tr("Restore from ZIP","Восстановить из ZIP"),R.drawable.inbox){pick(4)})
    body.addView(label(tr("Restore adds copies and keeps existing pages.","Восстановление добавит копии и сохранит текущие страницы."),14))
    body.addView(heading(tr("Writing","Письмо")))
    body.addView(line(tr("Pen calibration","Калибровка пера"),R.drawable.hb_pencil){ Nib(this).panel(false) })
    body.addView(label("Graphite   1.0.2",13).apply { setTextColor(AMBER) })
    form(tr("Settings","Настройки"),body,tr("Done","Готово")){it.dismiss()}
}
