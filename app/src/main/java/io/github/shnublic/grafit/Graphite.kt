package io.github.shnublic.grafit

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.ink.brush.*
import androidx.ink.brush.behavior.*
import androidx.ink.brush.behavior.SourceNode.Source
import androidx.ink.brush.behavior.TargetNode.Target
import kotlin.math.PI

internal enum class Stock(val file: String, val label: Int) {
    RECYCLED("recycled", R.string.paper_recycled),
    KRAFT("kraft", R.string.paper_kraft),
    CREAM("cream", R.string.paper_watercolor)
}

internal enum class Lead(val label: String, val note: Int, val mm: Float,
                        val shade: Float, val faint: Float, val dark: Float,
                        val fill: Float, val graphite: Int) {
    H("2H", R.string.pencil_fine, .154f, 1.84f, .18f, .72f, .40f, 0xff3b3835.toInt()),
    HB("HB", R.string.pencil_writing, .202f, 2.75f, .32f, .93f, .62f, 0xff242322.toInt()),
    B("2B", R.string.pencil_shading, .268f, 4.1f, .38f, 1f, .79f, 0xff181819.toInt())
}

private fun drive(source: Source, start: Float, end: Float, target: Target,
                  low: Float, high: Float, smooth: Float): BrushBehavior {
    val input = SourceNode(source = source, sourceValueRangeStart = start, sourceValueRangeEnd = end)
    return BrushBehavior(TargetNode(target = target, targetModifierRangeStart = low,
        targetModifierRangeEnd = high, input = DampingNode(
            dampOver = ProgressDomain.TIME_IN_SECONDS, strength = smooth, input = input)))
}

internal class SurfacePaper(assets: AssetManager, val stock: Stock, density: Float) {
    private fun read(assets: AssetManager, file: String): Bitmap =
        assets.open("grafit/${stock.file}/$file").use {
            checkNotNull(BitmapFactory.decodeStream(it)) { "Unreadable $file" }
        }.apply { this.density = Bitmap.DENSITY_NONE }

    val sheet = read(assets, "sheet.webp")
    val textures = listOf("peak", "valley").associate { layer ->
        val mask = read(assets, "$layer.png")
        check(mask.width == sheet.width && mask.height == sheet.height && mask.hasAlpha())
        "${stock.file}/$layer" to mask
    }

    // Narrower pressure core inside the fibre contact. The two geometries remain
    // identical across papers, so a change of stock can reuse the stroke mesh.
    // Raw orientation is periodic, so never smooth across the 2π seam.
    private fun coat(lead: Lead, top: Boolean): BrushCoat {
        val layer = if (top) "peak" else "valley"
        val pressure = if (top)
            drive(Source.NORMALIZED_PRESSURE, 0f, .77f, Target.OPACITY_MULTIPLIER,
                lead.faint, lead.dark, .013f)
        else
            drive(Source.NORMALIZED_PRESSURE, .17f, .92f, Target.OPACITY_MULTIPLIER,
                0f, lead.fill, .013f)
        val circle = (2 * PI).toFloat()
        val spread = if (top) 1.04f else .81f
        val tip = BrushTip(scaleX = spread, scaleY = spread, behaviors = listOf(
            pressure,
            drive(Source.NORMALIZED_PRESSURE, 0f, .9f, Target.SIZE_MULTIPLIER, .83f, 1.13f, .013f),
            drive(Source.TILT_IN_RADIANS, .56f, 1.34f, Target.WIDTH_MULTIPLIER, 1f, lead.shade, .026f),
            drive(Source.TILT_IN_RADIANS, .56f, 1.34f, Target.HEIGHT_MULTIPLIER, 1f, 1.24f, .026f),
            drive(Source.TILT_IN_RADIANS, .56f, 1.34f, Target.OPACITY_MULTIPLIER, 1f, .74f, .026f),
            BrushBehavior(TargetNode(target = Target.ROTATION_OFFSET_IN_RADIANS,
                targetModifierRangeStart = 0f, targetModifierRangeEnd = circle,
                input = SourceNode(source = Source.ORIENTATION_IN_RADIANS,
                    sourceValueRangeStart = 0f, sourceValueRangeEnd = circle)))
        ))
        val map = BrushPaint.TilingTexture(clientTextureId = "${stock.file}/$layer",
            sizeX = sheet.width.toFloat(), sizeY = sheet.height.toFloat(),
            sizeUnit = BrushPaint.TextureLayer.SizeUnit.STROKE_COORDINATES,
            origin = BrushPaint.TilingTexture.Origin.STROKE_SPACE_ORIGIN)
        return BrushCoat(tip = tip, paint = BrushPaint(textureLayers = listOf(map)))
    }

    val pencils = Lead.values().associateWith { lead ->
        val family = BrushFamily(coats = listOf(coat(lead, true), coat(lead, false)))
        // Nominal millimetres on Android's 160 dpi density grid.
        Brush.createWithColorIntArgb(family, lead.graphite, lead.mm * density * (160f / 25.4f), .12f)
    }
}
