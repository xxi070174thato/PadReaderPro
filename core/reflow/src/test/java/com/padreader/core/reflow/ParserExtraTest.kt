package com.padreader.core.reflow

import org.junit.Assert.assertTrue
import org.junit.Test

class ParserExtraTest {

    @Test
    fun epubSpineAndImages() {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            fun add(name: String, content: String) {
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            add("META-INF/container.xml", """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""")
            add("OEBPS/content.opf", """<package><metadata><dc:title>测试书</dc:title></metadata><manifest><item id="c1" href="c1.xhtml"/></manifest><spine><itemref idref="c1"/></spine></package>""")
            add("OEBPS/c1.xhtml", "<html><body><h1>第一章</h1><p>正文内容。</p></body></html>")
        }
        val parsed = EbookParsers.parse("EPUB", out.toByteArray())
        assertTrue(parsed.paragraphs.any { it.text.contains("正文") })
    }


    @Test
    fun docxTableCellPropsNotLeaked() {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("word/document.xml"))
            zip.write(
                """<w:document><w:body><w:tbl><w:tr><w:tc>
                <w:tcPr><w:tcW w:w="2000" w:type="dxa"/></w:tcPr>
                <w:p><w:pPr><w:tabs><w:tab w:val="left" w:pos="720"/></w:tabs></w:pPr>
                <w:r><w:t>Hello</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
                </w:body></w:document>""".toByteArray(Charsets.UTF_8)
            )
            zip.closeEntry()
        }
        val parsed = EbookParsers.parse("DOCX", out.toByteArray())
        val joined = parsed.paragraphs.joinToString(" ") { it.text }
        assertTrue(joined.contains("Hello"))
        assertTrue(!joined.contains("<"))
    }

    @Test
    fun rtfWindows1252AndUnicodeFallback() {
        val rtf = "{\\rtf1\\ansi\\ansicpg1252 \\uc1 \\u20320? \\'93hello\\'94}"
        val parsed = EbookParsers.parse("RTF", rtf.toByteArray(Charsets.ISO_8859_1))
        val joined = parsed.paragraphs.joinToString(" ") { it.text }
        assertTrue(joined.contains("你"))
        assertTrue(joined.contains("“hello”"))
        assertTrue(!joined.contains("?"))
    }

    @Test
    fun htmlEmojiEntity() {
        val parsed = EbookParsers.parse(
            "HTML",
            "<html><body><p>hi &#x1F600;</p></body></html>".toByteArray(Charsets.UTF_8)
        )
        assertTrue(parsed.paragraphs.any { it.text.contains("😀") })
    }

    @Test
    fun chapterRomanNumerals() {
        val txt = "My Book\n\nCHAPTER I.\n\nIt was a bright day.\n\nCHAPTER II.\n\nMore text."
        val parsed = EbookParsers.parse("TXT", txt.toByteArray(Charsets.UTF_8))
        assertTrue(parsed.paragraphs.count { it.headingLevel == 2 } >= 2)
    }
}
