package com.padreader.core.reflow

/**
 * Unified semantic document model: every format (PDF, EPUB, MOBI, DOCX…)
 * is normalised into these block types before typesetting, pagination,
 * export and annotation, so downstream code never cares about the source.
 */
enum class BlockType { HEADING, PARAGRAPH, IMAGE, QUOTE, LIST_ITEM, CAPTION, FOOTNOTE }

data class SemanticBlock(
    val type: BlockType,
    val text: String,
    val pageIndex: Int,
    val headingLevel: Int = 0,
    val imageName: String? = null
)

object DocumentModel {
    fun classify(paragraph: EditableParagraph): SemanticBlock {
        val text = paragraph.text.trim()
        return when {
            text.startsWith("[[IMG:") -> SemanticBlock(
                BlockType.IMAGE, text, paragraph.pageIndex,
                imageName = text.removePrefix("[[IMG:").removeSuffix("]]")
            )
            paragraph.headingLevel > 0 -> SemanticBlock(
                BlockType.HEADING, text, paragraph.pageIndex, paragraph.headingLevel
            )
            text.startsWith("图") && text.length < 80 && text.getOrNull(1)?.isDigit() == true ->
                SemanticBlock(BlockType.CAPTION, text, paragraph.pageIndex)
            text.startsWith("注") && text.length < 200 && text.getOrNull(1) in listOf(':', '：') ->
                SemanticBlock(BlockType.FOOTNOTE, text, paragraph.pageIndex)
            text.startsWith("“") && text.endsWith("”") && text.length < 300 ->
                SemanticBlock(BlockType.QUOTE, text, paragraph.pageIndex)
            Regex("""^([-*•·]|\d+[.、)])\s""").containsMatchIn(text) ->
                SemanticBlock(BlockType.LIST_ITEM, text, paragraph.pageIndex)
            else -> SemanticBlock(BlockType.PARAGRAPH, text, paragraph.pageIndex)
        }
    }

    fun fromParagraphs(paragraphs: List<EditableParagraph>): List<SemanticBlock> =
        paragraphs.map(::classify)
}
