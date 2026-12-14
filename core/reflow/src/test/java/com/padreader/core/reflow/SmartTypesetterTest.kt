package com.padreader.core.reflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartTypesetterTest {

    private fun para(text: String, page: Int = 0, heading: Int = 0) =
        EditableParagraph(id = "t", pageIndex = page, columnIndex = 0, anchorY = 0f, text = text, headingLevel = heading)

    @Test
    fun chapterHeadingGetsSpace() {
        val out = SmartTypesetter.cleanParagraphs(listOf(para("CHAPTERONE", heading = 1)))
        assertEquals("CHAPTER ONE", out.first().text)
    }

    @Test
    fun chineseStraySpacesRemoved() {
        val out = SmartTypesetter.cleanParagraphs(listOf(para("哈 利 波 特 住 在 女 贞 路 四 号 。")))
        assertTrue(!out.first().text.contains(" "))
    }

    @Test
    fun pageNumbersDropped() {
        val out = SmartTypesetter.cleanParagraphs(listOf(para("正文内容。"), para("12")), fromPdf = true)
        assertEquals(1, out.size)
    }

    @Test
    fun imageMarkersPassThrough() {
        val out = SmartTypesetter.cleanParagraphs(listOf(para("[[IMG:img_0.jpg]]")))
        assertEquals("[[IMG:img_0.jpg]]", out.first().text)
    }

    @Test
    fun txtChaptersDetected() {
        val txt = "第一章 开始\n这是正文。\n\n第二章 继续\n更多正文。"
        val parsed = EbookParsers.parse("TXT", txt.toByteArray(Charsets.UTF_8))
        assertTrue(parsed.paragraphs.any { it.headingLevel > 0 })
        assertTrue(parsed.paragraphs.any { it.text.contains("正文") })
    }

    @Test
    fun txtGbkDecoded() {
        val bytes = "第一章 开始\n中文正文内容。".toByteArray(java.nio.charset.Charset.forName("GB18030"))
        val parsed = EbookParsers.parse("TXT", bytes)
        assertTrue(parsed.paragraphs.any { it.text.contains("中文正文") })
    }

    @Test
    fun txtUtf16Decoded() {
        val bytes = "第一章 开始\n中文正文内容。".toByteArray(Charsets.UTF_16)
        val parsed = EbookParsers.parse("TXT", bytes)
        assertTrue(parsed.paragraphs.any { it.text.contains("中文正文") })
    }

    @Test
    fun docxTableAndHeading() {
        val documentXml = """
            <w:document><w:body>
            <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>标题一</w:t></w:r></w:p>
            <w:tbl><w:tr><w:tc><w:p><w:r><w:t>甲</w:t></w:r></w:p></w:tc>
            <w:tc><w:p><w:r><w:t>乙</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
            </w:body></w:document>
        """.trimIndent()
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("word/document.xml"))
            zip.write(documentXml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        val parsed = EbookParsers.parse("DOCX", out.toByteArray())
        assertTrue(parsed.paragraphs.any { it.headingLevel == 1 })
        assertTrue(parsed.paragraphs.any { it.text.contains("甲") && it.text.contains("乙") })
    }

    @Test
    fun urlAndAbbreviationUntouched() {
        val out = SmartTypesetter.cleanText("Visit www.example.com or me@site.org, e.g. Node.js")
        assertEquals("Visit www.example.com or me@site.org, e.g. Node.js", out)
    }

    @Test
    fun hangingHyphenUntouched() {
        assertEquals(
            "a pre- and post-war economy",
            SmartTypesetter.cleanText("a pre- and post-war economy")
        )
    }

    @Test
    fun nativeNumericParagraphsKept() {
        val out = SmartTypesetter.cleanParagraphs(listOf(para("1"), para("2"), para("3")))
        assertEquals(3, out.size)
    }

    @Test
    fun repeatedDialogueKeptAndHeaderRemoved() {
        val paras = mutableListOf<EditableParagraph>()
        for (page in 0 until 5) {
            paras.add(EditableParagraph("h$page", page, 0, 10f, "XX 出版社"))
            paras.add(EditableParagraph("a$page", page, 0, 100f, "正文段落内容。"))
            paras.add(EditableParagraph("b$page", page, 0, 200f, "“嗯。”"))
            paras.add(EditableParagraph("c$page", page, 0, 300f, "更多正文。"))
        }
        repeat(5) { paras.add(EditableParagraph("d$it", 9, 0, 100f + it, "“嗯。”")) }
        val out = WatermarkAndHeaderFilter.removeRepeatedHeadersFooters(paras)
        assertEquals(10, out.count { it.text == "“嗯。”" })
        assertEquals(0, out.count { it.text == "XX 出版社" })
    }
}
