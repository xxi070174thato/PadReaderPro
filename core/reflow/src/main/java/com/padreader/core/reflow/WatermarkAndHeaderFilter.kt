package com.padreader.core.reflow

/**
 * 智能水印与页眉页脚过滤器：
 * 1. 识别并剔除电子书常见的推广水印（如“更多资料分享”、“微信公众号：XXX”、“关注公众号”、“扫码领取”等）。
 * 2. 识别并剔除页顶/页底孤立页码与跨页重复出现的页眉页脚。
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

        // 1. 推广水印关键词命中（短行或位于页顶/页底 14% 区域）
        if (trimmed.length <= 70 && promoKeywords.any { trimmed.contains(it, ignoreCase = true) }) {
            return true
        }

        // 2. 顶部 8.5% 或底部 7.5% 区域内的纯页码或短页眉
        val inTopBand = normalizedY in 0f..0.085f
        val inBottomBand = normalizedY in 0.925f..1.0f
        if ((inTopBand || inBottomBand) && (pageNumberRegex.matches(trimmed) || trimmed.length <= 24)) {
            return true
        }
        return false
    }

    /**
     * 跨页重复文本过滤：若同一短行在全书顶部/底部出现 >= 3 次，视为页眉/页脚或重复水印整本剔除。
     */
    fun removeRepeatedHeadersFooters(paragraphs: List<EditableParagraph>): List<EditableParagraph> {
        val freq = paragraphs
            .filter { it.headingLevel == 0 && it.text.length <= 50 }
            .groupingBy { it.text.trim() }
            .eachCount()
        val repeated = freq.filterValues { it >= 3 }.keys
        if (repeated.isEmpty()) return paragraphs
        return paragraphs.filterNot { it.text.trim() in repeated }
    }
}
