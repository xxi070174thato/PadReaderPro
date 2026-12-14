package com.padreader.core.reflow

import android.graphics.RectF
import android.util.SizeF
import com.padreader.core.pdf.PdfCharBox
import kotlin.math.abs

class NativeLayoutAnalyzer {
    private data class TextLine(
        val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float,
        val avgFontSize: Float, val isAllBold: Boolean
    ) {
        val width: Float get() = (right - left).coerceAtLeast(0f)
        val height: Float get() = (bottom - top).coerceAtLeast(1f)
    }

    private val chapterRegex = Regex("""^(CHAPTER\s+\w+|第[一二三四五六七八九十百千0-9]+[章节回部篇].*|序言|前言|后记)$""", RegexOption.IGNORE_CASE)

    fun extractStructuredParagraphs(pageIndex: Int, chars: List<PdfCharBox>, pageSize: SizeF): List<EditableParagraph> {
        if (chars.isEmpty() || pageSize.height <= 0f) return emptyList()
        val columns = splitColumnsByXProjection(chars, pageSize.width)
        val baseFontSize = chars.groupingBy { ((it.fontSize * 2f).toInt() / 2f) }.eachCount().maxByOrNull { it.value }?.key ?: 11f
        val result = mutableListOf<EditableParagraph>()
        var seq = 0
        columns.forEachIndexed { colIdx, colRect ->
            val colChars = chars.filter { colRect.contains(it.rect.centerX(), it.rect.centerY()) }
            val lines = groupCharsIntoLines(colChars)
                .filterNot { line ->
                    val normY = (line.top / pageSize.height).coerceIn(0f, 1f)
                    WatermarkAndHeaderFilter.isWatermarkOrBoilerplate(line.text, normY)
                }
            result.addAll(mergeBrokenLines(pageIndex, colIdx, lines, colRect.width(), baseFontSize) { "p${pageIndex}_c${colIdx}_b${seq++}" })
        }
        return result.sortedWith(compareBy({ it.columnIndex }, { it.anchorY }))
    }

    fun isHeadingText(text: String, fontSize: Float, baseFontSize: Float, isAllBold: Boolean): Boolean {
        val t = text.trim()
        if (t.length > 60) return false
        return chapterRegex.matches(t) || fontSize >= baseFontSize * 1.18f || (isAllBold && t.length < 40)
    }

    internal fun splitColumnsByXProjection(chars: List<PdfCharBox>, pageWidth: Float): List<RectF> {
        // Titles spanning both columns would fill the gutter in a plain
        // projection, so only body-sized chars vote for the gutter.
        val baseSize = chars.groupingBy { ((it.fontSize * 2f).toInt() / 2f) }
            .eachCount().maxByOrNull { it.value }?.key ?: 11f
        val body = chars.filter { it.fontSize <= baseSize * 1.15f }
            .ifEmpty { chars }
        fun findGutter(from: Float, to: Float): Float? {
            val w = pageWidth.toInt().coerceAtLeast(1)
            val bins = IntArray(w)
            for (c in body) {
                if (c.rect.centerX() < from || c.rect.centerX() > to) continue
                for (x in c.rect.left.toInt().coerceIn(0, w - 1)..c.rect.right.toInt().coerceIn(0, w - 1)) bins[x]++
            }
            val start = (from + (to - from) * 0.25f).toInt()
            val end = (from + (to - from) * 0.75f).toInt()
            var zeroRun = 0
            for (x in start..end.coerceAtMost(w - 1)) {
                if (bins[x] == 0) zeroRun++ else {
                    if (zeroRun >= 12) return x - zeroRun / 2f
                    zeroRun = 0
                }
            }
            return null
        }
        val first = findGutter(0f, pageWidth) ?: return listOf(RectF(0f, 0f, pageWidth, Float.MAX_VALUE))
        val leftCount = body.count { it.rect.centerX() < first }
        val rightCount = body.count { it.rect.centerX() >= first }
        if (leftCount < body.size / 6 || rightCount < body.size / 6) {
            return listOf(RectF(0f, 0f, pageWidth, Float.MAX_VALUE))
        }
        // Try a third column on the right half.
        val second = findGutter(first, pageWidth)
        return if (second != null &&
            body.count { it.rect.centerX() in first..second } >= body.size / 8 &&
            body.count { it.rect.centerX() > second } >= body.size / 8
        ) {
            listOf(
                RectF(0f, 0f, first, Float.MAX_VALUE),
                RectF(first, 0f, second, Float.MAX_VALUE),
                RectF(second, 0f, pageWidth, Float.MAX_VALUE)
            )
        } else {
            listOf(RectF(0f, 0f, first, Float.MAX_VALUE), RectF(first, 0f, pageWidth, Float.MAX_VALUE))
        }
    }

    private fun groupCharsIntoLines(chars: List<PdfCharBox>): List<TextLine> {
        val sorted = chars.sortedWith(compareBy({ it.rect.centerY() }, { it.rect.left }))
        val lines = mutableListOf<MutableList<PdfCharBox>>()
        for (ch in sorted) {
            val last = lines.lastOrNull()
            if (last == null || abs(ch.rect.centerY() - last.first().rect.centerY()) > ch.fontSize * 0.6f) lines.add(mutableListOf(ch)) else last.add(ch)
        }
        return lines.map { lc ->
            val ord = lc.sortedBy { it.rect.left }
            TextLine(
                text = joinCharsWithSpaces(ord),
                left = ord.minOf { it.rect.left }, top = ord.minOf { it.rect.top },
                right = ord.maxOf { it.rect.right }, bottom = ord.maxOf { it.rect.bottom },
                avgFontSize = ord.map { it.fontSize }.average().toFloat(), isAllBold = ord.all { it.isBold }
            )
        }.filter { it.text.isNotBlank() }
    }


    /**
     * PDF glyphs carry no space characters: word gaps exist only as horizontal
     * distance between glyphs. Rebuild spaces from those gaps, otherwise
     * English comes out as one long token ("Mr.andMrs.Dursley").
     * Chinese glyphs sit ~1em wide with near-zero gaps, so they stay joined.
     */
    private fun joinCharsWithSpaces(chars: List<PdfCharBox>): String {
        val sb = StringBuilder()
        var prev: PdfCharBox? = null
        for (ch in chars) {
            val p = prev
            if (p != null && sb.isNotEmpty() && sb.last() != ' ' && ch.char != ' ') {
                val gap = ch.rect.left - p.rect.right
                val em = maxOf(p.fontSize, ch.fontSize).coerceAtLeast(1f)
                val noSpaceBefore = ch.char in ",.!?;:%)]}'\u2019\u201D\u3001\u3002\uFF0C\uFF01\uFF1F\uFF1B\uFF1A"
                val noSpaceAfter = p.char in "([{'\u2018\u201C"
                val afterPunctuation = p.char in ".,;:!?"
                val threshold = if (afterPunctuation) em * 0.12f else em * 0.20f
                if (!noSpaceBefore && !noSpaceAfter && gap > threshold) sb.append(' ')
            }
            sb.append(ch.char)
            prev = ch
        }
        return sb.toString().replace(Regex(" {2,}"), " ").trim()
    }

    private fun mergeBrokenLines(pageIndex: Int, colIndex: Int, lines: List<TextLine>, colWidth: Float, baseFontSize: Float, nextId: () -> String): List<EditableParagraph> {
        if (lines.isEmpty()) return emptyList()
        // Compare line widths with the text block itself, not the page/column
        // width: margins make every full line look "short" against the page,
        // which used to split every Chinese line into its own paragraph.
        val textBlockWidth = lines.maxOf { it.width }.coerceAtLeast(1f)
        val leftEdge = lines.minOf { it.left }
        val result = mutableListOf<EditableParagraph>(); val buffer = StringBuilder(); var anchorY = 0f
        for (i in lines.indices) {
            val line = lines[i]
            val isHeading = isHeadingText(line.text, line.avgFontSize, baseFontSize, line.isAllBold)
            if (isHeading && buffer.isNotEmpty()) { result.add(EditableParagraph(nextId(), pageIndex, colIndex, anchorY, buffer.toString(), 0)); buffer.clear() }
            if (buffer.isEmpty()) anchorY = line.top
            appendLineText(buffer, line.text)
            val next = lines.getOrNull(i + 1)
            val nextIsHeading = next != null && isHeadingText(next.text, next.avgFontSize, baseFontSize, next.isAllBold)
            val endsSentence = line.text.trimEnd().lastOrNull() in listOf('.', '!', '?', '。', '！', '？', '”', '"')
            val scriptSwitch = next != null && isChineseStart(line.text) != isChineseStart(next.text)
            val verticalGap = if (next != null) next.top - line.bottom else 0f
            val nextIndented = next != null && (next.left - leftEdge) > baseFontSize * 1.4f
            val lineIsShort = line.width < textBlockWidth * 0.72f
            val lineIsVeryShort = line.width < textBlockWidth * 0.50f
            val shouldBreak = next == null || isHeading || nextIsHeading ||
                verticalGap > line.height * 0.95f ||
                (nextIndented && (lineIsShort || endsSentence)) ||
                (scriptSwitch && (lineIsShort || endsSentence)) ||
                lineIsVeryShort
            if (shouldBreak) { result.add(EditableParagraph(nextId(), pageIndex, colIndex, anchorY, buffer.toString(), if (isHeading) 1 else 0)); buffer.clear() }
        }
        return result
    }

    private fun isChineseStart(s: String): Boolean = s.trimStart().firstOrNull()?.code?.let { it in 0x4E00..0x9FFF } == true

    private fun appendLineText(sb: StringBuilder, nextLine: String) {
        val t = nextLine.trim(); if (t.isEmpty()) return
        if (sb.isEmpty()) { sb.append(t); return }
        val last = sb.last(); val first = t.first()
        if (last == '-' && first.isLetter()) { sb.deleteCharAt(sb.lastIndex); sb.append(t) }
        else if (last.code < 128 && first.code < 128) sb.append(' ').append(t) else sb.append(t)
    }
}
