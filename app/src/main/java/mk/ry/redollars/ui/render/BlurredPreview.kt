package mk.ry.redollars.ui.render

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Low-pass filter a small software thumbnail. No unfiltered painter is ever
// attached to the view, including during loading, GIF playback or cancellation.
@Composable
internal fun BlurredPreview(url: String, reveal: () -> Unit) = key(url) {
    val context = LocalContext.current
    val thumbnail by produceState<ImageBitmap?>(null, url) {
        value = withContext(Dispatchers.Default) {
            try {
                val request = ImageRequest.Builder(context).data(url)
                    .size(128, 128).allowHardware(false).build()
                val image = (context.imageLoader.execute(request) as? SuccessResult)?.image
                    ?: return@withContext null
                val ratio = 36f / maxOf(image.width, image.height).coerceAtLeast(1)
                val w = (image.width * ratio).toInt().coerceIn(1, 36)
                val h = (image.height * ratio).toInt().coerceIn(1, 36)
                val pixels = IntArray(w * h)
                image.toBitmap(w, h).getPixels(pixels, 0, w, 0, 0, w, h)
                Bitmap.createBitmap(blurPixels(pixels, w, h), w, h, Bitmap.Config.ARGB_8888)
                    .asImageBitmap()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null // Keep the concealed placeholder if decoding fails.
            }
        }
    }
    Box(
        Modifier.padding(vertical = 4.dp).sizeIn(maxWidth = 240.dp, maxHeight = 280.dp)
            .clip(RoundedCornerShape(10.dp)).background(Color(0xFF302F35))
            .clickable(onClickLabel = "展开遮罩图片", onClick = reveal),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = thumbnail
        if (bitmap != null) {
            val factor = minOf(240f / bitmap.width, 280f / bitmap.height)
            Image(
                bitmap = bitmap,
                contentDescription = "已模糊的图片",
                contentScale = ContentScale.FillBounds,
                filterQuality = FilterQuality.High,
                modifier = Modifier.size((bitmap.width * factor).dp, (bitmap.height * factor).dp),
            )
        } else {
            Text("点击展开图片", color = Color.White, modifier = Modifier.padding(24.dp))
        }
    }
}

// Repeated small box kernels approximate a Gaussian at thumbnail resolution.
internal fun blurPixels(input: IntArray, width: Int, height: Int): IntArray {
    var src = input
    repeat(3) {
        val dst = IntArray(src.size)
        for (y in 0 until height) for (x in 0 until width) {
            var r = 0
            var g = 0
            var b = 0
            var count = 0
            for (row in maxOf(0, y - 2)..minOf(height - 1, y + 2)) {
                for (col in maxOf(0, x - 2)..minOf(width - 1, x + 2)) {
                    val c = src[row * width + col]
                    r += (c ushr 16) and 255
                    g += (c ushr 8) and 255
                    b += c and 255
                    count++
                }
            }
            val divisor = if (it == 2) count * 2 else count
            dst[y * width + x] = (255 shl 24) or ((r / divisor) shl 16) or
                ((g / divisor) shl 8) or (b / divisor)
        }
        src = dst
    }
    return src
}
