package mk.ry.redollars

private val spoilerTags = Regex("""\[(/?)(mask|code)]""", RegexOption.IGNORE_CASE)

/** Remove hidden bodies before media, links or inline images can be parsed.
 * Original offsets keep reveal state stable when another spoiler opens.
 * An unfinished mask in a truncated quote hides the remaining text. */
internal fun renderSpoilers(text: String, opened: Set<Int>? = null,
    placeholder: ((Int, String) -> String)? = null,
): String {
    if (!text.contains("[mask]", ignoreCase = true)) return text
    val result = StringBuilder()
    var code = false
    var openedDepth = 0
    var cursor = 0
    var hiddenDepth = 0
    var hiddenStart = 0
    fun emit(end: Int) {
        if (opened == null) result.append("████")
        else if (placeholder == null) result.append("[mask]$hiddenStart[/mask]")
        else result.append(placeholder(hiddenStart, text.substring(cursor, end)))
    }
    for (tag in spoilerTags.findAll(text)) {
        val closing = tag.groupValues[1].isNotEmpty()
        if (tag.groupValues[2].equals("code", true)) {
            code = !closing
            continue
        }
        if (code) continue
        val start = tag.range.first
        val end = tag.range.last + 1
        if (hiddenDepth > 0) {
            hiddenDepth += if (closing) -1 else 1
            if (hiddenDepth == 0) {
                emit(start)
                cursor = end
            }
            continue
        }
        if (closing && openedDepth == 0) continue
        result.append(text, cursor, start)
        cursor = end
        when {
            closing -> openedDepth--
            opened != null && start in opened -> openedDepth++
            else -> {
                hiddenDepth = 1
                hiddenStart = start
            }
        }
    }
    if (hiddenDepth == 0) result.append(text, cursor, text.length) else emit(text.length)
    return result.toString()
}

internal data class HiddenImage(val owner: Int, val url: String)
internal data class SpoilerDisplay(val text: String, val images: List<HiddenImage>)

private val media = Regex(
    """\[code][\s\S]*?\[/code]|\[(img|emoji|sticker)]\s*(https?://[^\s\[\]]+)\s*\[/\1]""",
    RegexOption.IGNORE_CASE,
)
private val formatting = Regex("""\[/?(?:b|i|u|s|mask|quote|url|user|code|size|color)(?:=[^]]*)?]""", RegexOption.IGNORE_CASE)
private val nonText = Regex("""\[(video|audio|file)(?:=[^]]*)?][\s\S]*?\[/\1]""", RegexOption.IGNORE_CASE)

// Carry only width surrogates to Compose. Never put the original spoiler text
// in the semantics tree or the hidden link label.
internal fun blackBar(body: String): String = buildString {
    val plain = formatting.replace(nonText.replace(body, "■■■■"), "")
    var i = 0
    while (i < plain.length) {
        val cp = plain.codePointAt(i)
        i += Character.charCount(cp)
        when {
            cp == 10 -> append('\n')
            cp == 13 || cp == 0x200d || cp == 0xfe0f ||
                Character.getType(cp) == Character.NON_SPACING_MARK.toInt() -> Unit
            cp < 0x1100 -> append('n')
            else -> append('口')
        }
    }
}

internal fun spoilerDisplay(message: String, opened: Set<Int>): SpoilerDisplay {
    val images = mutableListOf<HiddenImage>()
    val text = renderSpoilers(message, opened) { id, body ->
        buildString {
            fun bar(chunk: String) {
                val width = blackBar(chunk)
                if (width.isNotBlank()) append("[mask]$id:$width[/mask]")
            }
            var start = 0
            for (match in media.findAll(body)) {
                val url = match.groups[2]?.value ?: continue
                bar(body.substring(start, match.range.first))
                append("\uE000${images.size}\uE001")
                images.add(HiddenImage(id, url))
                start = match.range.last + 1
            }
            bar(body.substring(start))
        }
    }
    return SpoilerDisplay(text, images)
}
