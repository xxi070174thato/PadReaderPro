package com.padreader.core.reflow

/**
 * Header/footer and promo-watermark filter.
 *
 * Conservative by design: body text must never be deleted. A line is
 * only removed when it is a page number in the page band, a promo line
 * that is mostly keyword, or the same short line repeated at the top
 * or bottom of at least three different pages.
 */
object WatermarkAndHeaderFilter {

    private val promoKeywords = listOf(
        "更多资料", "资料分享", "微信公众号", "公众号", "关注微信", "微信号",
        "免费分享", "资源分享", "电子书分享", "仅供试读", "版权归原作者",
        "加微", "扫码", "QQ群", "微信群", "关注回复"
    )

    private val pageNumberRegex = Regex("""^[-—\s]*(\d{1,4}|第\s*\d{1,4}\s*页)[-\s—]*$""")

    fun isWatermarkOrBoilerplate(text: String, normalizedY: Float): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return true
        val inBand = normalizedY in 0f..0.085f || normalizedY in 0.925f..1.0f
        if (inBand && pageNumberRegex.matches(trimmed)) return true
        val keyword = promoKeywords.firstOrNull { trimmed.contains(it, ignoreCase = true) }
        if (keyword != null && trimmed.length <= 70 &&
            (inBand || trimmed.length <= keyword.length + 14)
        ) {
            return true
        }
        return false
    }

    /**
     * Remove lines repeated at the same edge of many pages. Position is
     * judged per page: the first or last paragraph (by anchorY) of a page
     * counts as header/footer band. Lines ending in sentence punctuation
     * or quotes (dialogue like "嗯。") are never removed.
     */
    fun removeRepeatedHeadersFooters(paragraphs: List<EditableParagraph>): List<EditableParagraph> {
        fun normalize(text: String) = text.trim().replace(Regex("\\d+"), "#")
        val byPage = paragraphs.groupBy { it.pageIndex }
        val edgeIds = HashSet<String>()
        val pagesByText = mutableMapOf<String, MutableSet<Int>>()
        for ((page, paras) in byPage) {
            if (paras.size < 3) continue
            val sorted = paras.sortedBy { it.anchorY }
            for (para in listOf(sorted.first(), sorted.last())) {
                val text = para.text.trim()
                if (para.headingLevel > 0 || text.length > 50) continue
                if (text.lastOrNull() in listOf('。', '！', '？', '”', '"', '.', '!', '?')) continue
                edgeIds.add(para.id)
                pagesByText.getOrPut(normalize(text)) { mutableSetOf() }.add(page)
            }
        }
        val repeated = pagesByText.filterValues { it.size >= 3 }.keys
        if (repeated.isEmpty()) return paragraphs
        return paragraphs.filterNot {
            it.id in edgeIds && normalize(it.text) in repeated
        }
    }
}
