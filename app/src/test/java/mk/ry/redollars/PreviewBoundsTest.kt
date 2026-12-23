package mk.ry.redollars

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import mk.ry.redollars.ui.chat.limitPan
import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewBoundsTest {
    private val pan = Offset(4000f, -4000f)
    private val view = IntSize(1080, 1920)

    @Test fun dragAtFitScaleRemainsCentered() {
        for (zoom in listOf(0.55f, 1f)) {
            assertEquals(Offset.Zero, limitPan(pan, zoom, view, Size(1080f, 1920f)))
        }
    }

    @Test fun wideImageOnlyPansHorizontally() {
        assertEquals(Offset(540f, 0f), limitPan(pan, 2f, view, Size(2160f, 720f)))
    }

    @Test fun tallImageOnlyPansVertically() {
        assertEquals(Offset(0f, -960f), limitPan(pan, 2f, view, Size(400f, 3840f)))
    }

    @Test fun noPanBeforeImageLoads() {
        assertEquals(Offset.Zero, limitPan(pan, 2f, view, Size.Unspecified))
    }
}
