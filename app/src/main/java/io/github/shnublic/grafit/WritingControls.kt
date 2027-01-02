package io.github.shnublic.grafit

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.widget.*

internal class WritingControls(private val ctx:Context,quick:Boolean,pageTitle:String,status:TextView,close:()->Unit) {
    private fun px(n:Int)=ctx.px(n)
    fun iconButton(image: Int) = ctx.control("").apply {
        setCompoundDrawablesRelativeWithIntrinsicBounds(image,0,0,0)
        compoundDrawableTintList = ColorStateList.valueOf(IVORY)
        setPadding(px(12),0,px(12),0)
    }
    val stock = iconButton(R.drawable.grafit_paper)
    val menuButton = iconButton(R.drawable.hb_more).apply {
        contentDescription = ctx.getString(R.string.sheet_actions)
        tooltipText = ctx.getString(R.string.menu_label)
    }
    val undo=iconButton(R.drawable.hb_undo).apply { contentDescription=ctx.getString(R.string.undo_stroke) }
    val redo=iconButton(R.drawable.hb_undo).apply { scaleX=-1f;contentDescription=ctx.getString(R.string.redo) }
    val bar = LinearLayout(ctx).apply {
        setBackgroundColor(MOCHA)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(4),0,px(4),0)
        addView(iconButton(if(quick)R.drawable.tick else R.drawable.nav_back).apply {
            contentDescription=ctx.tr("Close","Закрыть");setOnClickListener { if(menuButton.isEnabled) close() }
        })
        fill(ctx.label(pageTitle,21).apply { typeface=ctx.handwriting();setPadding(0,0,0,0); setSingleLine();ellipsize=android.text.TextUtils.TruncateAt.END })
        addView(status)
        addView(undo,px(48),-1);addView(redo,px(48),-1)
        addView(menuButton,px(48),-1)
    }
    val tools=ctx.stack(true)
    val strip=HorizontalScrollView(ctx).apply {
        background=ctx.round(0xeb493a2e.toInt());isHorizontalScrollBarEnabled=false;addView(tools)
    }
    val compact=ctx.resources.configuration.screenWidthDp<412 || quick
    val pencils=(if(compact) listOf(Lead.HB) else Lead.entries).map { lead->
        ctx.control(lead.label).apply {
            textSize=13f
            val glyph=ctx.getDrawable(R.drawable.hb_pencil)!!.mutate()
            glyph.setBounds(0,0,px(18),px(18))
            setCompoundDrawables(null,glyph,null,null)
            includeFontPadding=false
            setSingleLine(false)
            gravity=Gravity.CENTER
            compoundDrawableTintList=ColorStateList.valueOf(IVORY)
            contentDescription=ctx.getString(R.string.pencil_select,lead.label)
            tooltipText=ctx.getString(R.string.pencil_tool,lead.label)
        }
    }
    val eraser=iconButton(R.drawable.eraser).apply { contentDescription=ctx.tr("Eraser","Ластик") }
    val blend=iconButton(R.drawable.grafit_blend_finger).apply { contentDescription=ctx.getString(R.string.blend_select);tooltipText=ctx.getString(R.string.blend) }
    val light=iconButton(R.drawable.hb_light).apply { contentDescription=ctx.getString(R.string.light_zoom) }
    val lasso=iconButton(R.drawable.lasso).apply { contentDescription=ctx.tr("Lasso","Лассо") }
    init {
        val visible=pencils+listOf(eraser,blend)+(if(quick) emptyList() else listOf(stock,light,lasso))
        visible.forEach { tools.addView(it,px(48),px(48)) }
        highlight(pencils[if(compact)0 else Lead.HB.ordinal])
    }
    fun highlight(active:android.view.View) {
        for(i in 0 until tools.childCount) {
            val v=tools.getChildAt(i)
            v.isSelected=v===active
            v.background=ctx.round(if(v.isSelected)0x55d4a36b else 0,v.isSelected)
        }
    }
}
