package com.padreader.core.reflow

/**
 * Smart typesetting: an editorial pass over extracted text, the way a
 * publication editor would clean a manuscript before layout.
 *
 * Fixes, in order:
 * - broken paragraphs rejoined across lines and pages
 * - repeated headers, footers, page numbers and duplicate paragraphs removed
 * - English word spacing restored around punctuation
 * - Chinese punctuation normalised to full-width, quotes paired
 * - spacing between Chinese and Latin/digits (pangu spacing)
 * - stray spaces inside Chinese text removed
 * - chapter headings normalised ("CHAPTERONE" -> "CHAPTER ONE")
 *
 * Pure Kotlin with no Android dependencies so the rules stay testable.
 */
object SmartTypesetter {

    private val pageNumberRegex = Regex("""^(\d{1,4}|第\s*\d+\s*页|-\s*\d+\s*-)$""")
    private val chapterOneRegex = Regex(
        """^CHAPTER\s*(ONE|TWO|THREE|FOUR|FIVE|SIX|SEVEN|EIGHT|NINE|TEN|ELEVEN|TWELVE|\d+)\b""",
        RegexOption.IGNORE_CASE
    )

    fun cleanParagraphs(
        paragraphs: List<EditableParagraph>,
        fromPdf: Boolean = false
    ): List<EditableParagraph> {
        // PDF reflow follows the original layout exactly: page, then
        // column, then vertical position on the page.
        val ordered = if (fromPdf) {
            paragraphs.sortedWith(
                compareBy({ it.pageIndex }, { it.columnIndex }, { it.anchorY })
            )
        } else paragraphs
        val cleaned = ordered
            .map {
                if (it.text.trim().startsWith("[[IMG:")) it
                else it.copy(text = cleanText(it.text, it.headingLevel > 0))
            }
            .filter {
                it.text.isNotBlank() &&
                    !(fromPdf && pageNumberRegex.matches(it.text.trim()))
            }

        val result = mutableListOf<EditableParagraph>()
        for (para in cleaned) {
            val prev = result.lastOrNull()
            when {
                fromPdf && prev != null && prev.text == para.text &&
                    prev.pageIndex == para.pageIndex -> {
                    // Duplicate paragraph from double extraction: drop it.
                }
                prev != null && shouldMergeAcrossBreak(prev, para) -> {
                    result[result.lastIndex] = prev.copy(text = joinTexts(prev.text, para.text))
                }
                else -> result.add(para)
            }
        }
        return result
    }

    /**
     * A paragraph split by a page break (or a column break) continues on the
     * next page without sentence-ending punctuation. Bilingual books alternate
     * languages, so only merge when both sides are the same script.
     */
    private fun shouldMergeAcrossBreak(prev: EditableParagraph, next: EditableParagraph): Boolean {
        if (prev.text.trim().startsWith("[[IMG:") || next.text.trim().startsWith("[[IMG:")) return false
        if (prev.headingLevel > 0 || next.headingLevel > 0) return false
        if (next.pageIndex - prev.pageIndex !in 0..1) return false
        if (isChineseDominant(prev.text) != isChineseDominant(next.text)) return false
        val last = prev.text.trimEnd().lastOrNull() ?: return false
        if (last in listOf('.', '!', '?', '。', '！', '？', '”', '"', '…')) return false
        val first = next.text.trimStart().firstOrNull() ?: return false
        // Continuation: lowercase Latin, or Chinese text after a comma / no stop.
        return first.isLowerCase() || isCjk(first) || last in listOf(',', '，', ';', '；', '、', '-')
    }

    fun joinTexts(left: String, right: String): String {
        val a = left.trimEnd()
        val b = right.trimStart()
        if (a.isEmpty()) return b
        if (b.isEmpty()) return a
        val last = a.last()
        val first = b.first()
        return when {
            last == '-' && first.isLetter() -> a.dropLast(1) + b
            last.code < 128 && first.code < 128 && last != ' ' -> "$a $b"
            else -> a + b
        }
    }

    fun isCjk(ch: Char): Boolean = ch.code in 0x4E00..0x9FFF || ch.code in 0x3400..0x4DBF

    fun isChineseDominant(text: String): Boolean {
        var cjk = 0
        var latin = 0
        for (ch in text) {
            when {
                isCjk(ch) -> cjk++
                ch.isLetter() && ch.code < 128 -> latin++
            }
        }
        return cjk > latin / 2 && cjk > 0
    }

    fun cleanText(raw: String, isHeading: Boolean = false): String {
        var text = raw.replace('\u00A0', ' ').replace(Regex("[ \\t]{2,}"), " ").trim()
        if (text.isEmpty()) return text
        val chinese = isChineseDominant(text)

        // Chapter heading normalisation.
        text = chapterOneRegex.replace(text) { m ->
            "CHAPTER " + m.groupValues[1].uppercase()
        }

        // Line-break hyphenation artefacts: "pro- ud" / "pro -ud" -> "proud".
        text = text.replace(Regex("(?<=[a-z])-\\s+(?!(?:and|or|to)\\b)(?=[a-z])"), "")

        // No space before punctuation; one space after English punctuation.
        // URLs, emails, domains, filenames and abbreviations are protected
        // first so "www.example.com" / "e.g." / "Node.js" stay intact.
        val protectedTokens = mutableListOf<String>()
        text = text.replace(
            Regex("\\S*(?:://|@)\\S*|\\b\\w+(?:\\.\\w+)+\\b|\\b(?:e\\.g|i\\.e|etc|Mr|Mrs|Ms|Dr|vs)\\.")
        ) { m ->
            protectedTokens.add(m.value)
            "\uE000${protectedTokens.lastIndex}\uE001"
        }
        text = text.replace(Regex("\\s+([,.!?;:%])"), "$1")
        text = text.replace(Regex("(?<=[A-Za-z])([,.!?;:])(?=[A-Za-z])"), "$1 ")
        text = text.replace(Regex("\uE000(\\d+)\uE001")) { m ->
            protectedTokens[m.groupValues[1].toInt()]
        }
        // Decimal points and initials stay tight: "3. 14" -> "3.14" is wrong to
        // force, but "Mr. and" above is right; only repair digit.digit.
        text = text.replace(Regex("(\\d)\\.\\s+(\\d)"), "$1.$2")

        // Remove stray spaces inside Chinese text and around Chinese punctuation.
        text = text.replace(Regex("(?<=[\\u4e00-\\u9fff])\\s+(?=[\\u4e00-\\u9fff])"), "")
        text = text.replace(Regex("\\s+([，。！？；：、])"), "$1")
        text = text.replace(Regex("([“‘《（])\\s+"), "$1")
        text = text.replace(Regex("\\s+([”’》）])"), "$1")

        if (chinese) {
            // Half-width punctuation next to Chinese becomes full-width.
            text = text.replace(Regex("(?<=[\\u4e00-\\u9fff]),"), "，")
            text = text.replace(Regex("(?<=[\\u4e00-\\u9fff])\\.(?![0-9A-Za-z])"), "。")
            text = text.replace(Regex("(?<=[\\u4e00-\\u9fff])\\?"), "？")
            text = text.replace(Regex("(?<=[\\u4e00-\\u9fff])!"), "！")
            text = text.replace(Regex("(?<=[\\u4e00-\\u9fff]);"), "；")
            text = text.replace(Regex("(?<=[\\u4e00-\\u9fff]):(?![0-9])"), "：")
            text = text.replace("...", "……").replace("--", "——")
            text = pairQuotes(text)
        }

        // Pangu spacing between Chinese and Latin/digits.
        text = text.replace(Regex("(?<=[\\u4e00-\\u9fff])(?=[A-Za-z0-9])"), " ")
        text = text.replace(Regex("(?<=[A-Za-z0-9])(?=[\\u4e00-\\u9fff])"), " ")

        return text.replace(Regex(" {2,}"), " ").trim()
    }

    /** Straight quotes in Chinese text become paired curly quotes. */
    private fun pairQuotes(text: String): String {
        val sb = StringBuilder(text.length)
        var openDouble = true
        var openSingle = true
        for (ch in text) {
            when (ch) {
                '"' -> {
                    sb.append(if (openDouble) '“' else '”')
                    openDouble = !openDouble
                }
                '\'' -> {
                    // Apostrophes inside English words stay as-is.
                    val prev = sb.lastOrNull()
                    if (prev != null && prev.isLetter() && prev.code < 128) {
                        sb.append('’')
                    } else {
                        sb.append(if (openSingle) '‘' else '’')
                        openSingle = !openSingle
                    }
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
