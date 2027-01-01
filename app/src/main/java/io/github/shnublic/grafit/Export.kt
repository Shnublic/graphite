package io.github.shnublic.grafit

import android.content.ContentResolver
import android.content.ContentValues
import android.graphics.*
import android.hardware.HardwareBuffer
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.MediaStore.Images.Media
import androidx.ink.brush.TextureBitmapStore
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.math.*

internal fun exportScale(width: Int, height: Int): Float {
    require(width > 0 && height > 0)
    return minOf(1f, 4096f / max(width,height), sqrt(5_000_000f / width / height))
}

// Keep the same textured Ink mesh path as the screen, with a separate renderer on
// the worker. A software canvas would select the fallback path renderer.
internal fun renderSheet(width: Int, height: Int, paper: Bitmap, marks: List<Mark>,
                         store: TextureBitmapStore, ruling: Int = 0, ground: Bitmap? = null, transparent: Boolean = false): Bitmap {
    val scale = exportScale(width,height)
    val w = ceil(width * scale).toInt()
    val h = ceil(height * scale).toInt()
    val node = RenderNode("PNG")
    node.setPosition(0,0,w,h)
    val canvas = node.beginRecording()
    try {
        canvas.scale(scale,scale)
        if (!transparent) canvas.drawPaint(Paint().apply {
            shader = BitmapShader(paper,Shader.TileMode.REPEAT,Shader.TileMode.REPEAT).apply {
                setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
            }
        })
        if (!transparent) backgroundLayer(canvas,width,height,ruling,ground,100)
        val matrix = Matrix().apply { setScale(scale,scale) }
        val renderer = CanvasStrokeRenderer.create(store)
        val isolate = marks.any { it.erasures.isNotEmpty() }
        if (isolate) canvas.saveLayer(null, null)
        for (mark in marks) {
            renderer.draw(canvas,mark.stroke,matrix)
            for (rub in mark.erasures) rub.draw(canvas)
        }
        if (isolate) canvas.restore()
    } finally { node.endRecording() }

    return try { readPixels(node,w,h) } finally { node.discardDisplayList() }
}

private fun readPixels(node: RenderNode, w: Int, h: Int): Bitmap {
    val usage = HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
    HardwareBuffer.create(w,h,HardwareBuffer.RGBA_8888,1,usage).use { buffer ->
        HardwareBufferRenderer(buffer).use { gpu ->
            gpu.setContentRoot(node)
            val done = CompletableFuture<HardwareBufferRenderer.RenderResult>()
            gpu.obtainRenderRequest().draw({ it.run() }) {
                if (!done.complete(it)) it.fence.close()
            }
            val result = done.orTimeout(10,TimeUnit.SECONDS).get()
            result.fence.use {
                check(result.status == HardwareBufferRenderer.RenderResult.SUCCESS)
                check(!it.isValid || it.await(Duration.ofSeconds(10)))
            }
            val image = checkNotNull(Bitmap.wrapHardwareBuffer(buffer,ColorSpace.get(ColorSpace.Named.SRGB)))
            try { return checkNotNull(image.copy(Bitmap.Config.ARGB_8888,false)) }
            finally { image.recycle() }
        }
    }
}

internal fun saveSheet(resolver: ContentResolver, width: Int, height: Int, paper: Bitmap,
                       marks: List<Mark>, store: TextureBitmapStore, ruling: Int = 0, ground: Bitmap? = null) {
    val bitmap = renderSheet(width,height,paper,marks,store,ruling,ground)
    try {
        val values = ContentValues().apply {
            put(Media.DISPLAY_NAME,"Graphite-${System.currentTimeMillis()}.png")
            put(Media.MIME_TYPE,"image/png")
            put(Media.RELATIVE_PATH,"${Environment.DIRECTORY_PICTURES}/Graphite")
            put(Media.IS_PENDING,1)
        }
        val album = Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = checkNotNull(resolver.insert(album,values))
        try {
            val fd = checkNotNull(resolver.openFileDescriptor(uri,"w"))
            ParcelFileDescriptor.AutoCloseOutputStream(fd).use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                it.flush()
                it.fd.sync()
                check(fd.statSize > 0)
            }
            values.clear()
            values.put(Media.IS_PENDING,0)
            check(resolver.update(uri,values,null,null) == 1)
        } catch (failure: Throwable) {
            runCatching { check(resolver.delete(uri,null,null) == 1) }
                .onFailure { failure.addSuppressed(it) }
            throw failure
        }
    } finally { bitmap.recycle() }
}
