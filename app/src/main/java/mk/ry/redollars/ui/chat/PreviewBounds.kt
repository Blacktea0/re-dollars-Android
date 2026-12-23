package mk.ry.redollars.ui.chat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.unit.IntSize

/** ContentScale.Fit centers the image. Only overflow after zoom is pannable. */
internal fun limitPan(pan: Offset, zoom: Float, view: IntSize, image: Size): Offset {
    if (zoom <= 1f || view.width <= 0 || view.height <= 0 ||
        !image.isSpecified || image.width <= 0f || image.height <= 0f
    ) return Offset.Zero
    val fit = minOf(view.width / image.width, view.height / image.height)
    val dx = ((image.width * fit * zoom - view.width) / 2f).coerceAtLeast(0f)
    val dy = ((image.height * fit * zoom - view.height) / 2f).coerceAtLeast(0f)
    return Offset(
        if (dx == 0f) 0f else pan.x.coerceIn(-dx, dx),
        if (dy == 0f) 0f else pan.y.coerceIn(-dy, dy),
    )
}
