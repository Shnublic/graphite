package io.github.shnublic.grafit

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.*
import android.view.*
import android.widget.*
import kotlin.math.roundToInt

internal const val IVORY = 0xfff3ebdd.toInt()
internal const val AMBER = 0xffebc184.toInt()
internal const val GRAPHITE = 0xff2c2924.toInt()
internal fun Context.px(n: Int) = (resources.displayMetrics.density*n).roundToInt()

internal fun Context.control(label: String) = TextView(this).apply {
    text = label
    textSize = 15f
    gravity = Gravity.CENTER
    setTextColor(IVORY)
    minWidth = px(48)
    minHeight = px(48)
    setSingleLine()
    ellipsize = android.text.TextUtils.TruncateAt.END
    val focused = GradientDrawable().apply {
        cornerRadius = px(9).toFloat()
        setStroke(px(2), AMBER)
    }
    background = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(0x33ebc184))
        addState(intArrayOf(android.R.attr.state_focused), focused)
        addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
    }
    isFocusable = true
    isClickable = true
    accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View,
            info: android.view.accessibility.AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = "android.widget.Button"
        }
    }
}

internal class LightPanel(private val context: Context, private val page: Viewport,
                          private val sheet: SheetView, private val place: () -> Unit) {
    private val prefs = context.getSharedPreferences("paper_light", Context.MODE_PRIVATE)
    private val lamp = Lamp(prefs.getInt("level",35), prefs.getInt("last",35))

    init {
        sheet.brightness = prefs.getInt("brightness",100)
        sheet.temperature = prefs.getInt("temperature", 8).coerceIn(0,100)
        sheet.level = lamp.value
    }

    fun show(anchor: View): Unit = with(context) {
        val wideText = resources.configuration.fontScale > 1.25f || anchor.width < px(350)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14),px(6),px(14),px(8))
            setBackgroundColor(Color.TRANSPARENT)
            accessibilityPaneTitle = getString(R.string.light_zoom)
        }
        fun row() = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(48)
            box.addView(this, -1, -2)
        }
        fun caption(label: String) = TextView(this).apply {
            text = label
            textSize = 15f
            setTextColor(IVORY)
            gravity = Gravity.CENTER
            setSingleLine()
        }
        val head = row()
        val value = caption("").apply { setTextColor(AMBER) }
        val toggle = Switch(this).apply {
            text = getString(R.string.pen_light)
            isSingleLine = false
            contentDescription = getString(R.string.toggle_light)
            textSize = 17f
            setTextColor(IVORY)
            minHeight = px(48)
            switchPadding = px(8)
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),
                intArrayOf()), intArrayOf(AMBER,IVORY))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),
                intArrayOf()), intArrayOf(0xff86633b.toInt(),0xff746e66.toInt()))
        }
        head.addView(toggle, LinearLayout.LayoutParams(0,-2,1f))
        head.addView(value,-2,-2)
        value.setPadding(px(8),0,0,0)
        fun slider(label: String, current: Int, minimum: Int = 0) = SeekBar(this).apply {
            min = minimum
            max = 100
            progress = current
            contentDescription = label
            progressTintList = ColorStateList.valueOf(AMBER)
            thumbTintList = ColorStateList.valueOf(AMBER)
            box.addView(this,-1,px(48))
        }
        val intensity = slider(getString(R.string.pen_light), lamp.value)
        val canvasLabel = caption(getString(R.string.canvas_brightness)).apply {
            isSingleLine = false
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val canvasValue = caption("").apply { setTextColor(AMBER) }
        row().apply {
            addView(canvasLabel,LinearLayout.LayoutParams(0,-2,1f))
            addView(canvasValue,-2,-2)
        }
        val brightness = slider(getString(R.string.canvas_brightness),sheet.brightness,50)
        val warmth = row()
        val name = caption(getString(R.string.temperature)).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            isSingleLine = false
        }
        val tone = caption("").apply { isSingleLine = false }
        if (wideText) warmth.orientation = LinearLayout.VERTICAL
        if (wideText) {
            warmth.addView(name,-1,-2)
            warmth.addView(tone,-1,-2)
            tone.gravity = Gravity.START
        } else {
            warmth.addView(name,LinearLayout.LayoutParams(0,-2,1f))
            warmth.addView(tone,-2,-2)
        }
        val temperature = slider(getString(R.string.light_temperature),sheet.temperature)
        fun save() {
            prefs.edit().putInt("level",lamp.value).putInt("last",lamp.last)
                .putInt("temperature",sheet.temperature).putInt("brightness",sheet.brightness).apply()
        }
        fun refresh() {
            value.text = getString(R.string.percent,lamp.value)
            toggle.isChecked = lamp.value > 0
            toggle.stateDescription = if (toggle.isChecked) getString(R.string.on) else getString(R.string.off)
            intensity.stateDescription = value.text
            sheet.brightness = brightness.progress
            canvasValue.text = getString(R.string.percent,sheet.brightness)
            brightness.stateDescription = canvasValue.text
            val t = temperature.progress
            tone.text = when (t) {
                in 0..44 -> getString(R.string.warm)
                in 45..55 -> getString(R.string.neutral)
                else -> getString(R.string.cool)
            }
            tone.setTextColor(Color.rgb(235-t/2,193+t/4,132+t))
            temperature.thumbTintList = ColorStateList.valueOf(tone.currentTextColor)
            temperature.progressTintList = temperature.thumbTintList
            temperature.stateDescription = getString(R.string.temperature_state, tone.text.toString(), t)
            sheet.temperature = t
            sheet.level = lamp.value
            if (lamp.value > 0) sheet.spot(page.left+page.windowWidth*.45f,page.top+page.windowHeight*.69f,1f)
        }
        sheet.penLight.reset()
        refresh()
        toggle.setOnCheckedChangeListener { _, on ->
            if (on == (lamp.value > 0)) return@setOnCheckedChangeListener
            lamp.toggle()
            intensity.progress = lamp.value
            refresh()
            save()
        }
        val listener = object : SeekBar.OnSeekBarChangeListener {
            private var dragging = false
            override fun onStartTrackingTouch(bar: SeekBar) { dragging = true }
            override fun onProgressChanged(bar: SeekBar, progress: Int, user: Boolean) {
                if (!user) return
                if (bar === intensity) lamp.set(progress)
                refresh()
                if (!dragging) save()
            }
            override fun onStopTrackingTouch(bar: SeekBar) { dragging = false; save() }
        }
        intensity.setOnSeekBarChangeListener(listener)
        brightness.setOnSeekBarChangeListener(listener)
        temperature.setOnSeekBarChangeListener(listener)

        box.addView(View(this).apply { setBackgroundColor(0x28f3ebdd) },-1,px(1))
        val zoom = row()
        val less = control("−").apply { contentDescription = getString(R.string.zoom_out); textSize = 22f }
        val more = control("+").apply { contentDescription = getString(R.string.zoom_in); textSize = 22f }
        val amount = caption("")
        val fit = control(getString(R.string.fit)).apply { setTextColor(AMBER) }
        zoom.addView(less,px(48),-2)
        zoom.addView(amount,LinearLayout.LayoutParams(0,-2,1f))
        zoom.addView(more,px(48),-2)
        if (wideText) box.addView(fit,-1,-2) else zoom.addView(fit,px(104),-2)
        fun sync() {
            amount.text = getString(R.string.percent,page.percent)
            amount.contentDescription = getString(R.string.zoom_amount, page.percent)
            less.isEnabled = page.zoom > .75f
            more.isEnabled = page.zoom < 4f
            less.alpha = if (less.isEnabled) 1f else .4f
            more.alpha = if (more.isEnabled) 1f else .4f
        }
        less.setOnClickListener { page.step(false); place(); sync() }
        more.setOnClickListener { page.step(true); place(); sync() }
        fit.setOnClickListener { page.fit(); place(); sync() }
        sync()
        val width = minOf(px(340),anchor.width - px(20))
        box.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
        val height = minOf(box.measuredHeight,(page.windowHeight*.56f).toInt())
        PopupWindow(ScrollView(this).apply { addView(box) },width,height,true).apply {
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(0xff35312b.toInt())
                cornerRadius = px(18).toFloat()
            })
            elevation = px(9).toFloat()
            isOutsideTouchable = true
            setOnDismissListener { sheet.penLight.reset(); save() }
            showAsDropDown(anchor,-px(10),px(8),Gravity.END)
        }
        Unit
    }
}
