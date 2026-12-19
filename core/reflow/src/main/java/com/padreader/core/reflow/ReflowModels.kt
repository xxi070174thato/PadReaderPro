package com.padreader.core.reflow

enum class ReadingMode(val label: String) {
    ORIGINAL("原版"),
    EDITABLE_REFLOW("可编辑重排"),
    COMPARE("对照")
}

enum class ReaderFontFamily(val label: String) {
    MISANS("MiSans"),
    APPLE_SANS("Apple Sans 风格"),
    SYSTEM_SANS("系统黑体"),
    SERIF("衬线宋体"),
    MONOSPACE("等宽字体"),
    LXGW_WENKAI("霞鹜文楷"),
    NOTO_SERIF_SC("思源宋体"),
    CUSTOM("自定义字体")
}

enum class ReaderFontWeight(val label: String) {
    LIGHT("轻细"),
    NORMAL("常规"),
    MEDIUM("中等"),
    SEMIBOLD("半粗"),
    BOLD("粗体")
}

enum class ReaderTextAlign(val label: String) {
    LEFT("左对齐"),
    JUSTIFY("两端对齐")
}

data class ReflowTypographyConfig(
    val fontSizeSp: Float = 19f,
    val fontFamily: ReaderFontFamily = ReaderFontFamily.MISANS,
    val lineHeightMultiplier: Float = 1.65f,
    val paragraphSpacingDp: Float = 14f,
    val horizontalMarginDp: Float = 40f,
    val verticalMarginDp: Float = 28f,
    val textAlign: ReaderTextAlign = ReaderTextAlign.JUSTIFY,
    val continuousScroll: Boolean = false,
    val fontWeight: ReaderFontWeight = ReaderFontWeight.NORMAL,
    /** 0 = follow the page theme; otherwise an ARGB colour chosen by the reader. */
    val textColorArgb: Long = 0L,
    /** Interleave English and Chinese sentences for bilingual books. */
    val bilingualInterleave: Boolean = true,
    /** Editorial cleanup: spacing, punctuation, paragraph repair. */
    val smartTypesetting: Boolean = true,
    /** Two-character first-line indent for Chinese paragraphs (default on). */
    val firstLineIndent: Boolean = true,
    /** false = left/right swipe turns, true = up/down swipe turns. */
    val verticalPageTurn: Boolean = false,
    /** Custom background ARGB; 0 = use the preset colour. */
    val customBackgroundArgb: Long = 0L
)

data class EditableParagraph(
    val id: String,
    val pageIndex: Int,
    val columnIndex: Int,
    val anchorY: Float,
    val text: String,
    val headingLevel: Int = 0
)

data class EditableDocumentResult(
    val editablePdfPath: String,
    val paragraphs: List<EditableParagraph>
)
