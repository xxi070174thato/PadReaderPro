package com.padreader.feature.reader

import com.padreader.core.reflow.EditableParagraph
import com.padreader.core.reflow.ReflowTypographyConfig
import com.padreader.core.reflow.SmartTypesetter

/**
 * Tablet Layout Engine: turns semantic paragraphs into display blocks
 * (bilingual sentence interleave) and packs them into screen pages with
 * real font metrics. Split out of ReaderScreen for maintainability.
 */

data class DisplayBlock(
    val id: String,
    val text: String,
    val headingLevel: Int,
    val pageIndex: Int,
    val isChineseSentence: Boolean = false,
    val indent: Boolean = false,
    val spacingAfterDp: Float = 14f
)

data class Pagination(
    val leftPages: List<List<DisplayBlock>>,
    val rightPages: List<List<DisplayBlock>>
)

/**
 * Turn extracted paragraphs into display blocks. With bilingual interleave
 * on, an English paragraph followed by its Chinese translation is paired
 * sentence by sentence: English sentence, Chinese sentence, and so on.
 */
fun buildDisplayBlocks(
    paragraphs: List<EditableParagraph>,
    interleave: Boolean,
    smart: Boolean,
    firstLineIndent: Boolean = true,
    shouldContinue: () -> Boolean = { true }
): List<DisplayBlock> {
    // cleanText runs ~17 regex passes; memoise per paragraph so the
    // look-ahead for bilingual pairing never cleans the same text twice.
    val cleanCache = HashMap<String, String>()
    fun cleaned(para: EditableParagraph): String = cleanCache.getOrPut(para.id) {
        if (smart) SmartTypesetter.cleanText(para.text, para.headingLevel > 0) else para.text.trim()
    }

    val blocks = mutableListOf<DisplayBlock>()
    var i = 0
    while (i < paragraphs.size) {
        if (i % 64 == 0 && !shouldContinue()) {
            throw kotlinx.coroutines.CancellationException("pagination superseded")
        }
        val para = paragraphs[i]
        val next = paragraphs.getOrNull(i + 1)
        val paraText = cleaned(para)
        if (paraText.isBlank()) {
            i++
            continue
        }
        val canPair = interleave && next != null &&
            para.headingLevel == 0 && next.headingLevel == 0 &&
            !SmartTypesetter.isChineseDominant(paraText) &&
            SmartTypesetter.isChineseDominant(cleaned(next))
        if (canPair && next != null) {
            val english = splitEnglishSentences(paraText)
            val chinese = splitChineseSentences(cleaned(next))
            val pairs = maxOf(english.size, chinese.size)
            for (index in 0 until pairs) {
                if (index < english.size) {
                    blocks.add(
                        DisplayBlock(
                            id = "${para.id}_en$index",
                            text = english[index],
                            headingLevel = 0,
                            pageIndex = para.pageIndex,
                            spacingAfterDp = 5f
                        )
                    )
                }
                if (index < chinese.size) {
                    blocks.add(
                        DisplayBlock(
                            id = "${next.id}_zh$index",
                            text = chinese[index],
                            headingLevel = 0,
                            pageIndex = next.pageIndex,
                            isChineseSentence = true,
                            spacingAfterDp = 16f
                        )
                    )
                }
            }
            i += 2
        } else {
            blocks.add(
                DisplayBlock(
                    id = para.id,
                    text = paraText,
                    headingLevel = para.headingLevel,
                    pageIndex = para.pageIndex,
                    indent = firstLineIndent && SmartTypesetter.isChineseDominant(paraText),
                    spacingAfterDp = if (para.headingLevel > 0) 10f else 14f
                )
            )
            i++
        }
    }
    return blocks
}

fun splitEnglishSentences(text: String): List<String> {
    // Protect abbreviations and initials from being treated as sentence ends.
    val protected = text
        .replace(Regex("(?i)\\b(Mr|Mrs|Ms|Dr|St|Prof|Sr|Jr|vs|etc)\\."), "$1\u0001")
        .replace(Regex("\\b([A-Z])\\.(?=[A-Z])"), "$1\u0001")
        .replace(Regex("(\\d)\\.(\\d)"), "$1\u0001$2")
    return protected
        .split(Regex("(?<=[.!?])\\s+(?=[\"“'‘(A-Z0-9])"))
        .map { it.replace('\u0001', '.').trim() }
        .filter { it.isNotEmpty() }
}

fun splitChineseSentences(text: String): List<String> {
    val sentences = mutableListOf<String>()
    val current = StringBuilder()
    for (ch in text) {
        current.append(ch)
        if (ch in "。！？；…") {
            sentences.add(current.toString().trim())
            current.clear()
        }
    }
    if (current.isNotBlank()) sentences.add(current.toString().trim())
    // Closing quotes belong to the sentence before them.
    val merged = mutableListOf<String>()
    for (sentence in sentences) {
        if ((sentence == "”" || sentence == "’" || sentence == "」") && merged.isNotEmpty()) {
            merged[merged.lastIndex] = merged.last() + sentence
        } else {
            merged.add(sentence)
        }
    }
    return merged.filter { it.isNotEmpty() }
}

/**
 * Pack display blocks into screen pages for the whole book. Heights are
 * estimated from character widths (fast enough to re-paginate a full book
 * on every font change) with a safety margin so a page never overflows.
 * A block that does not fit moves to the next page; a long block splits
 * across pages with widow/orphan control (never one stranded line).
 */
fun paginateBlocksEstimated(
    blocks: List<DisplayBlock>,
    textWidthDp: Float,
    textHeightDp: Float,
    typography: ReflowTypographyConfig,
    fontScale: Float,
    imageHeightsDp: Map<String, Float> = emptyMap(),
    shouldContinue: () -> Boolean = { true }
): List<List<DisplayBlock>> {
    if (blocks.isEmpty() || textHeightDp <= 0f) return listOf(emptyList())
    val capacity = textHeightDp * 0.94f
    val lineHeightDp = typography.fontSizeSp * typography.lineHeightMultiplier * fontScale

    // Real font metrics: measure with the platform Paint at the exact
    // text size instead of guessing character widths, so pagination
    // matches what Compose actually lays out. Widths are in dp units
    // (textSize set in sp, treated 1:1 with dp for layout purposes).
    val measurePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    // Typefaces are built once per pagination, not once per token
    // (the old code called Typeface.create for every measured word).
    val baseTypeface = when (typography.fontFamily) {
        com.padreader.core.reflow.ReaderFontFamily.SERIF,
        com.padreader.core.reflow.ReaderFontFamily.LXGW_WENKAI,
        com.padreader.core.reflow.ReaderFontFamily.NOTO_SERIF_SC ->
            android.graphics.Typeface.SERIF
        com.padreader.core.reflow.ReaderFontFamily.MONOSPACE ->
            android.graphics.Typeface.MONOSPACE
        else -> android.graphics.Typeface.DEFAULT
    }
    val boldTypeface = android.graphics.Typeface.create(
        baseTypeface, android.graphics.Typeface.BOLD
    )
    fun measuredTextWidth(text: String, fontSize: Float, bold: Boolean): Float {
        measurePaint.textSize = fontSize
        measurePaint.typeface = if (bold) boldTypeface else baseTypeface
        return measurePaint.measureText(text)
    }

    fun wrappedLines(text: String, fontSize: Float, bold: Boolean, availableWidth: Float): Int {
        if (text.isEmpty()) return 1
        // Greedy wrap on word boundaries for Latin, per character for CJK.
        var lines = 1
        var lineWidth = 0f
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            val token: String
            if (SmartTypesetter.isCjk(ch) || ch in "，。！？；：、…—《》「」『』") {
                token = ch.toString()
                i++
            } else {
                var j = i
                while (j < text.length && !SmartTypesetter.isCjk(text[j]) && text[j] != ' ') j++
                if (j == i) j = i + 1
                token = text.substring(i, j)
                i = j
                if (i < text.length && text[i] == ' ') i++
            }
            val tokenWidth = measuredTextWidth(token, fontSize, bold) +
                if (token.length > 1 || token[0].code < 128) fontSize * 0.28f else 0f
            if (lineWidth > 0f && lineWidth + tokenWidth > availableWidth) {
                lines++
                lineWidth = tokenWidth
            } else {
                lineWidth += tokenWidth
            }
        }
        return lines
    }

    fun estimatedHeight(block: DisplayBlock, text: String = block.text): Float {
        if (text.trim().startsWith("[[IMG:")) {
            val name = text.trim().removePrefix("[[IMG:").removeSuffix("]]")
            // Conservative maximum when the real aspect is unknown, so a
            // tall image can never push text off the clipped page.
            return (imageHeightsDp[name] ?: 520f) + 24f
        }
        val fontSize = when {
            block.headingLevel > 0 -> typography.fontSizeSp * 1.38f
            block.isChineseSentence -> typography.fontSizeSp * 0.96f
            else -> typography.fontSizeSp
        } * fontScale
        val indentDp = (if (block.isChineseSentence) 14f else 0f) +
            if (block.indent && block.headingLevel == 0) fontSize * 2f else 0f
        val availableWidth = (textWidthDp - indentDp).coerceAtLeast(1f)
        val lines = wrappedLines(text, fontSize, block.headingLevel > 0, availableWidth)
        val extra = block.spacingAfterDp + if (block.headingLevel > 0) 16f else 0f
        return lines * lineHeightDp + extra
    }

    val pages = mutableListOf<List<DisplayBlock>>()
    var current = mutableListOf<DisplayBlock>()
    var remaining = capacity

    fun newPage() {
        if (current.isNotEmpty()) pages.add(current)
        current = mutableListOf()
        remaining = capacity
    }

    for ((blockIndex, block) in blocks.withIndex()) {
        if (blockIndex % 32 == 0 && !shouldContinue()) {
            throw kotlinx.coroutines.CancellationException("pagination superseded")
        }
        var rest = block
        while (true) {
            val height = estimatedHeight(rest)
            when {
                height <= remaining -> {
                    current.add(rest)
                    remaining -= height
                    break
                }
                remaining < lineHeightDp * 2.2f && current.isNotEmpty() -> newPage()
                height <= capacity && current.isNotEmpty() -> newPage()
                else -> {
                    var low = 1
                    var high = rest.text.length
                    var best = 1
                    while (low <= high) {
                        val mid = (low + high) / 2
                        if (estimatedHeight(rest, rest.text.substring(0, mid)) <= remaining) {
                            best = mid
                            low = mid + 1
                        } else {
                            high = mid - 1
                        }
                    }
                    val remainderText = rest.text.substring(best)
                    if (remainderText.isNotBlank() &&
                        estimatedHeight(rest, remainderText) < lineHeightDp * 1.6f &&
                        best > 40
                    ) {
                        var lo = 1
                        var hi = best
                        var adjusted = best
                        val target = remaining - lineHeightDp
                        while (lo <= hi) {
                            val mid = (lo + hi) / 2
                            if (estimatedHeight(rest, rest.text.substring(0, mid)) <= target) {
                                adjusted = mid
                                lo = mid + 1
                            } else {
                                hi = mid - 1
                            }
                        }
                        if (adjusted in 1 until best) best = adjusted
                    }
                    val windowStart = (best - 40).coerceAtLeast(1)
                    val breakAt = rest.text.substring(windowStart, best)
                        .lastIndexOfAny(charArrayOf(' ', '。', '，', '.', ','))
                    if (breakAt > 0) best = windowStart + breakAt + 1

                    val head = rest.copy(
                        id = rest.id + "_a",
                        text = rest.text.substring(0, best).trim(),
                        spacingAfterDp = 0f
                    )
                    if (head.text.isNotEmpty()) current.add(head)
                    val tailText = rest.text.substring(best).trim()
                    newPage()
                    if (tailText.isEmpty()) break
                    rest = rest.copy(id = rest.id + "_b", text = tailText, indent = false)
                }
            }
        }
    }
    if (current.isNotEmpty() || pages.isEmpty()) pages.add(current)
    return pages
}

