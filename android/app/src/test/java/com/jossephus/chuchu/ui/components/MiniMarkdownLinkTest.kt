package com.jossephus.chuchu.ui.components

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Link phai BAM DUOC du agent boc URL trong kieu nao: **dam**, *nghieng*,
 * `code`, khoi ``` hay [nhan](url). User 16/9 (lan 2) bao URL nam trong
 * **...** khong bam duoc — day la test chan tai phat.
 */
class MiniMarkdownLinkTest {

    private val styles = MdStyles(
        code = SpanStyle(),
        bold = SpanStyle(fontWeight = FontWeight.Bold),
        italic = SpanStyle(),
        link = SpanStyle(),
        quote = SpanStyle(),
        muted = SpanStyle(),
        h1 = SpanStyle(),
        h2 = SpanStyle(),
        h3 = SpanStyle(),
    )

    private fun links(md: String): List<String> {
        val out = mutableListOf<String>()
        splitBlocks(md).forEach { block ->
            if (block is MdBlock.Text) {
                parseMdUnits(block.lines).forEach { unit ->
                    val built = when (unit) {
                        is MdUnit.Para -> inlineAnnotated(unit.text, styles)
                        is MdUnit.Heading -> inlineAnnotated(unit.text, styles)
                        is MdUnit.Bullet -> inlineAnnotated(unit.text, styles)
                        is MdUnit.Numbered -> inlineAnnotated(unit.text, styles)
                        is MdUnit.Quote -> inlineAnnotated(unit.text, styles)
                        is MdUnit.Fence -> fenceAnnotated(unit.lines, styles)
                        MdUnit.Rule -> return@forEach
                    }
                    built.getLinkAnnotations(0, built.length).forEach {
                        out += (it.item as LinkAnnotation.Url).url
                    }
                }
            }
        }
        return out
    }

    @Test
    fun `url trong dam van thanh link`() {
        assertEquals(listOf("https://example.com/a.html"), links("**https://example.com/a.html**"))
    }

    @Test
    fun `url trong nghieng va dam-nghieng thanh link`() {
        assertEquals(listOf("https://example.com/b"), links("*https://example.com/b*"))
        assertEquals(listOf("https://example.com/c"), links("***https://example.com/c***"))
    }

    @Test
    fun `url tran trong code va trong fence thanh link`() {
        assertEquals(listOf("https://example.com/d"), links("xem https://example.com/d nhe"))
        assertEquals(listOf("https://example.com/e"), links("`https://example.com/e`"))
        assertEquals(listOf("https://example.com/f"), links("```\nhttps://example.com/f\n```"))
    }

    @Test
    fun `markdown link co nhan van thanh link`() {
        assertEquals(listOf("https://example.com/g"), links("[mo ra](https://example.com/g)"))
    }

    @Test
    fun `dau cau duoi url khong bi nuot vao link`() {
        assertEquals(listOf("https://example.com/h"), links("xem https://example.com/h."))
    }

    @Test
    fun `markdown link trong bold van bam duoc`() {
        assertEquals(listOf("https://example.com/docs"), links("**[docs](https://example.com/docs)**"))
    }

    @Test
    fun `include khong bi nhan la heading`() {
        val units = parseMdUnits(listOf("#include <stdio.h>", "#123", "# Heading"))
        assertTrue(units[0] is MdUnit.Para)
        assertTrue(units[1] is MdUnit.Heading)
        assertEquals(MdUnit.Heading(1, "Heading"), units[1])
    }

    @Test
    fun `clampTableRow giu dung so cot header`() {
        assertEquals(listOf("a", "b"), clampTableRow(listOf("a", "b", "c"), 2))
        assertEquals(listOf("a", ""), clampTableRow(listOf("a"), 2))
    }
}
