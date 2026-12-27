package dev.aaa1115910.bv.player.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.unit.toIntSize
import com.caverock.androidsvg.SVG
import dev.aaa1115910.biliapi.entity.danmaku.DanmakuMaskFrame
import dev.aaa1115910.biliapi.entity.danmaku.DanmakuMobMaskFrame
import dev.aaa1115910.biliapi.entity.danmaku.DanmakuWebMaskFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun Modifier.bitmapMask(
    bitmap: Bitmap
): Modifier = composed {
    drawWithContent {
        drawIntoCanvas { canvas ->
            canvas.saveLayer(Rect(Offset.Zero, size), Paint())
            drawContent()
            drawImage(
                image = bitmap.asImageBitmap(),
                dstSize = size.toIntSize(),
                blendMode = BlendMode.DstIn
            )
            canvas.restore()
        }
    }
}

private fun DanmakuMaskFrame.render(): Bitmap = when (this) {
    is DanmakuWebMaskFrame -> {
        val document = SVG.getFromString(svg)
        val width = document.documentWidth.toInt()
        val height = document.documentHeight.toInt()
        require(width in 1..1024 && height in 1..1024 && width * height <= 512 * 512)
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            document.renderToCanvas(Canvas(it))
        }
    }
    is DanmakuMobMaskFrame -> {
        // Each byte encodes eight horizontal pixels, most significant bit first.
        val pixels = IntArray(width * height) { i ->
            val bit = image[i / 8].toInt() and (128 ushr (i % 8))
            if (bit == 0) Color.BLACK else Color.TRANSPARENT
        }
        Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }
}

fun Modifier.danmakuMask(frame: DanmakuMaskFrame?): Modifier = composed {
    if (frame == null) return@composed this
    val bitmap by produceState<Bitmap?>(null, frame) {
        value = withContext(Dispatchers.Default) {
            try {
                frame.render()
            } catch (_: Exception) {
                null
            }
        }
    }
    bitmap?.let { bitmapMask(it) } ?: this
}
