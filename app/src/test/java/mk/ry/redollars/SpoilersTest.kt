package mk.ry.redollars

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import mk.ry.redollars.data.BubuScale
import mk.ry.redollars.net.AppJson
import mk.ry.redollars.net.ReplyDetails
import mk.ry.redollars.ui.render.ImageBlock
import mk.ry.redollars.ui.render.BlurredBlock
import mk.ry.redollars.ui.render.blurPixels
import mk.ry.redollars.ui.render.buildInline
import mk.ry.redollars.ui.render.parseBlocks
import org.junit.Assert.*
import org.junit.Test

class SpoilersTest {
    private val url = "https://example.com/a.jpg"
    private fun inline(value: String, reveal: (Int) -> Unit = {}) =
        buildInline(value, Color.Blue, reveal, BubuScale.SMALL).annotated

    @Test fun hiddenImageNeverBecomesAnUnfilteredImageBlock() {
        val input = "[mask][img]$url[/img][/mask]"
        val closed = spoilerDisplay(input, emptySet())
        assertFalse(closed.text.contains(url))
        val block = parseBlocks(closed.text, closed.images).single() as BlurredBlock
        assertEquals(HiddenImage(0, url), block.image)
        val shown = parseBlocks(renderSpoilers(input, setOf(0))).single() as ImageBlock
        assertEquals(listOf(url), shown.urls)
    }

    @Test fun tapBlackBarRevealsOnlySelectedSpoiler() {
        val text = "A[mask]secret[/mask]B[mask]other[/mask]"
        var opened = -1
        val display = inline(spoilerDisplay(text, emptySet()).text) { opened = it }
        assertFalse(display.text.contains("secret"))
        val style = display.spanStyles.first().item
        assertEquals(Color.Black, style.background)
        assertEquals(Color.Black, style.color)
        val link = display.getLinkAnnotations(0, display.length).first().item as LinkAnnotation.Clickable
        link.linkInteractionListener!!.onClick(link)
        assertEquals(1, opened)
        val revealed = renderSpoilers(text, setOf(opened))
        assertTrue(revealed.contains("secret"))
        assertFalse(revealed.contains("other"))
    }

    @Test fun mixedMediaAndTruncatedPreview() {
        for (tag in listOf("img","video","audio","sticker","emoji","url","file=name")) {
            val text = "before[MaSk]hidden\n[$tag]$url[/${tag.substringBefore('=')}][/MASK]after"
            assertEquals("before████after", renderSpoilers(text))
            assertEquals("before████", renderSpoilers(text.substringBefore("[/MASK]")))
        }
    }

    @Test fun nestedMaskKeepsStablePosition() {
        val input = "[mask]a[mask]b[/mask]c[/mask]d"
        assertEquals("████d", renderSpoilers(input))
        assertEquals("a[mask]7[/mask]cd", renderSpoilers(input, setOf(0)))
        assertEquals("abcd", renderSpoilers(input, setOf(0, 7)))
    }

    @Test fun codeIsLiteral() {
        val input = "[code][mask]x[/mask][/code]"
        assertEquals(input, renderSpoilers(input))
        assertEquals("████", renderSpoilers("[mask][code][/mask][/code]y[/mask]"))
    }

    @Test fun replyFlagSurvivesSerialization() {
        val reply = ReplyDetails(firstImage = url, firstImageMasked = true)
        val json = AppJson.encodeToString(ReplyDetails.serializer(), reply)
        assertTrue(AppJson.decodeFromString(ReplyDetails.serializer(), json).firstImageMasked)
        assertFalse(AppJson.decodeFromString(ReplyDetails.serializer(), "{}").firstImageMasked)
    }

    @Test fun standardInlineStylesAndLink() {
        val display = inline("[b]b[/b][i]i[/i][u]u[/u][s]s[/s][url=$url]link[/url]")
        assertEquals("biuslink", display.text)
        assertEquals(5, display.spanStyles.size)
        assertTrue(display.getLinkAnnotations(0, display.length).single().item is LinkAnnotation.Url)
    }

    @Test fun ordinaryMediaAndCodeRemainSeparate() {
        val input = "[code][img]$url[/img][/code][img]$url[/img][img]$url[/img]"
        assertEquals(2, parseBlocks(input).size)
        assertEquals(2, (parseBlocks(input).last() as ImageBlock).urls.size)
    }

    @Test fun barLengthTracksVisibleCharactersAndLineBreaks() {
        val display = spoilerDisplay("[mask]短[/mask] / [mask][b]长一些[/b]\nabc[/mask]", emptySet())
        val text = inline(display.text)
        assertEquals("口 / 口口口\nnnn", text.text)
        assertEquals(2, text.getLinkAnnotations(0, text.length).size)
        assertEquals(1, blackBar("😀").length)
        assertEquals(2, blackBar("[url=$url]链接[/url]").length)
    }

    @Test fun mixedMaskHasOneOwnerAndResets() {
        val raw = "A[mask]秘密[img]$url[/img][sticker]$url[/sticker][/mask]B"
        val hidden = spoilerDisplay(raw, emptySet())
        assertEquals(listOf(1, 1), hidden.images.map { it.owner })
        assertFalse(hidden.text.contains("秘密"))
        assertEquals(2, parseBlocks(hidden.text, hidden.images).filterIsInstance<BlurredBlock>().size)
        val revealed = spoilerDisplay(raw, setOf(1))
        assertTrue(revealed.text.contains("秘密"))
        assertTrue(revealed.images.isEmpty())
        assertEquals(hidden, spoilerDisplay(raw, emptySet()))
    }

    @Test fun quotedCodeAndUnsafeUrlsDoNotTriggerImageLoads() {
        val raw = "[mask][code][img]$url[/img][/code][img]file:///tmp/a[/img][/mask]"
        assertTrue(spoilerDisplay(raw, emptySet()).images.isEmpty())
    }

    @Test fun blurSpreadsAndDarkensWithoutTouchingOriginal() {
        val pixels = IntArray(49)
        pixels[24] = -1
        val output = blurPixels(pixels, 7, 7)
        assertEquals(-1, pixels[24])
        assertTrue((output[23] and 255) > 0)
        assertTrue((output[24] and 255) in 1..127)
        assertEquals(127, blurPixels(intArrayOf(-1), 1, 1).single() and 255)
    }
}
