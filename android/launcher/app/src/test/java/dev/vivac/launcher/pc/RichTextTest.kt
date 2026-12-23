package dev.vivac.launcher.pc

import dev.vivac.launcher.pc.MdBlock.Code
import dev.vivac.launcher.pc.MdBlock.Heading
import dev.vivac.launcher.pc.MdBlock.Items
import dev.vivac.launcher.pc.MdBlock.Para
import dev.vivac.launcher.pc.MdBlock.Quote
import dev.vivac.launcher.pc.MdBlock.Table
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RichTextTest {
    private fun run(t: String, bold: Boolean = false, italic: Boolean = false, strike: Boolean = false, code: Boolean = false, link: String? = null) =
        MdSpan.Run(t, bold, italic, strike, code, link)

    private fun para(vararg s: MdSpan.Run) = Para(s.toList())
    private fun p(t: String) = para(run(t))
    private fun md(t: String) = parseReply(t)
    private fun one(t: String) = md(t).single()
    private fun spans(t: String) = (one(t) as Para).spans

    @Test
    fun `headings of both forms, paragraphs and rules`() {
        assertEquals(listOf(Heading(1, listOf(run("Title"))), p("text")), md("# Title\n\ntext"))
        assertEquals(Heading(3, listOf(run("a "), run("b", bold = true))), one("### a **b** ###"))
        assertEquals(Heading(6, listOf(run("six"))), one("###### six"))
        assertEquals(Heading(1, listOf(run("One"))), one("One\n==="))
        assertEquals(Heading(2, listOf(run("Two"))), one("Two\n---"))
        assertEquals(listOf(p("a"), MdBlock.Rule, p("b")), md("a\n\n***\n\nb"))
    }

    @Test
    fun `a single newline stays a newline`() {
        assertEquals(p("one\ntwo\nthree"), one("one\ntwo  \nthree"))
    }

    @Test
    fun `fenced and indented code is literal`() {
        assertEquals(Code("**x**\n\n  [a](http://b)"), one("```kotlin\n**x**\n\n  [a](http://b)\n```"))
        assertEquals(Code("a\n  b"), one("~~~\na\n  b\n~~~"))
        assertEquals(Code("a\n  b"), one("    a\n      b"))
        assertEquals(listOf(p("run:"), Code("make test\nmake lint")), md("run:\n```bash\nmake test\nmake lint"))
        assertEquals(Items(null, listOf(Items.Item(null, listOf(p("x"), Code("a\nb"))))), one("- x\n\n  ```\n  a\n  b\n  ```"))
        assertEquals(Quote(listOf(Code("a\nb"))), one("> ```\n> a\n> b\n> ```"))
    }

    @Test
    fun `raw html and definitions stay as their source`() {
        assertEquals("<b>x</b>", (one("<b>x</b>") as Para).spans.joinToString("") { it.text })
        assertEquals(p("<div>\nhi\n</div>"), one("<div>\nhi\n</div>"))
    }

    @Test
    fun `a table is its cells, every row as wide as its head`() {
        assertEquals(
            Table(listOf(listOf(run("h")), listOf(run("i", bold = true))), listOf(listOf(listOf(run("1")), listOf(run("2", code = true))))),
            one("| h | **i** |\n|---|:-:|\n| 1 | `2` |"),
        )
        val ragged = one("| a | b | c |\n|---|---|---|\n| 1 |\n| 1 | 2 | 3 | 4 |") as Table
        assertEquals(listOf(listOf("1", "", ""), listOf("1", "2", "3")), ragged.rows.map { row -> row.map { cell -> cell.joinToString("") { it.text } } })
        val piped = one("| a \\| b | c |\n|---|---|\n| [x](https://e.org) | y z |") as Table
        assertEquals(listOf("a | b", "c"), piped.head.map { cell -> cell.joinToString("") { it.text } })
        assertEquals(listOf(listOf(run("x", link = "https://e.org")), listOf(run("y z"))), piped.rows.single())
    }

    @Test
    fun `a table needs no blank line before it, and what follows it is not part of it`() {
        val blocks = md("Resumen:\n| a | b |\n|---|---|\n| 1 | 2 |\n\nfin")
        assertEquals(listOf(p("Resumen:"), Table(listOf(listOf(run("a")), listOf(run("b"))), listOf(listOf(listOf(run("1")), listOf(run("2"))))), p("fin")), blocks)
        val listed = md("- uno\n\n| a | b |\n|---|---|\n| 1 | 2 |")
        assertTrue(listed.last() is Table)
        assertEquals(Code("| a | b |\n|---|---|"), one("```\n| a | b |\n|---|---|\n```"))
    }

    @Test
    fun `quotes hold their own blocks`() {
        assertEquals(Quote(listOf(p("a\nb"), Items(null, listOf(Items.Item(null, listOf(p("c"))))))), one("> a\n> b\n>\n> - c"))
    }

    @Test
    fun `lists keep numbers, checks and nesting`() {
        fun item(t: String, checked: Boolean? = null, vararg more: MdBlock) = Items.Item(checked, listOf(p(t)) + more)
        assertEquals(Items(3, listOf(item("c"), item("d"))), one("3. c\n4. d"))
        assertEquals(Items(null, listOf(item("a", null, Items(1, listOf(item("b")))), item("c\nd"))), one("- a\n  1. b\n- c\n  d"))
        assertEquals(Items(null, listOf(item("done", true), item("open", false))), one("- [x] done\n- [ ] open"))
    }

    @Test
    fun `emphasis becomes flags, nested`() {
        assertEquals(
            listOf(run("a "), run("bold ", bold = true), run("both", bold = true, italic = true), run(", "), run("soft", italic = true), run(" "), run("old", strike = true)),
            spans("a **bold _both_**, *soft* ~~old~~"),
        )
        assertEquals(listOf(run("2 * 3 ~ x_y_z")), spans("2 * 3 ~ x_y_z"))
        assertEquals(listOf(run("*not* [this]")), spans("\\*not\\* \\[this\\]"))
    }

    @Test
    fun `inline code is literal`() {
        assertEquals(listOf(run("run "), run("**x** [a](http://b)", code = true), run(" "), run("a`b", code = true)), spans("run `**x** [a](http://b)` `` a`b ``"))
        assertEquals(listOf(run("a b", code = true)), spans("`a\nb`"))
    }

    @Test
    fun `safe links of every written form`() {
        val u = "https://example.org/x"
        assertEquals(listOf(run("see "), run("the ", link = u), run("docs", bold = true, link = u)), spans("see [the **docs**]($u \"t\")"))
        assertEquals(listOf(run("go "), run(u, link = u), run(" now")), spans("go $u now"))
        assertEquals(listOf(run(u, link = u)), spans("<$u>"))
        assertEquals(listOf(run(u, link = u)), spans("[$u]($u)"))
        assertEquals(listOf(run("t", link = u), run(" "), run("Ref", link = u)), (md("[t][ref] [Ref]\n\n[ref]: $u").first() as Para).spans)
    }

    @Test
    fun `unsafe links stay as their source`() {
        for (t in listOf("[a](javascript:alert(1))", "[a](file:///x)", "[a](intent://x)", "[a](content://x)", "https://bank.com@evil.net", "<javascript:x>", "[a][none]", "[none]", "www.example.org"))
            assertEquals(t, listOf(run(t)), spans(t))
    }

    @Test
    fun `images are never fetched`() {
        val u = "https://example.org/i.png"
        assertEquals(listOf(run("chart", link = u)), spans("![chart]($u)"))
        assertEquals(listOf(run(u, link = u)), spans("![]($u)"))
        assertEquals(listOf(run("chart")), spans("![chart](out/a.png)"))
        assertEquals(listOf(run("a.png")), spans("![](out/a.png)"))
        assertEquals(listOf(run("![x](data:abc)")), spans("![x](data:abc)"))
    }

    private val sample = "# T\n\nU\n---\n**b** *i* ~~s~~ `c` [l](https://x.org) https://y.org ![g](h.png) <b>h</b>\n\n" +
        "> q\n> - n\n\n3. a\n   - [x] b\n\n```kt\ncode\n```\n\n    ind\n\n| h | i |\n|--|--|\n| 1 | 2 |\n\n***\n\n[r]: https://r.org\n[t][r] \$x\$ \$\$y\$\$ \\[z\\] \\(w\\) end…"

    @Test
    fun `no prefix of a reply throws or reads empty`() {
        for (i in 0..sample.length) {
            val cut = sample.substring(0, i)
            if (cut.isNotBlank()) assertTrue("cut at $i", md(cut).isNotEmpty())
            assertTrue("marked cut at $i", md("$cut…").isNotEmpty())
        }
    }

    @Test
    fun `unfinished constructs stay visible`() {
        for (t in listOf("**open", "[a](https://x.org", "`code", "$$ x + 1", "| a | b", "a\n**…"))
            assertTrue(t, md(t).toString().contains(t.takeLast(3).replace("\n", "")))
    }

    @Test
    fun `nothing visible or a failing parser shows the text itself`() {
        for (t in listOf("#", "**", "-", "> ", "```")) assertEquals(t, listOf(p(t)), md(t))
        assertEquals(emptyList<MdBlock>(), md("  \n "))
        assertEquals(listOf(p("a *b*")), parseReply("a *b*") { error("boom") })
        assertEquals(listOf(p("deep")), parseReply("deep") { throw StackOverflowError() })
    }

    @Test
    fun `deep nesting becomes text and never crashes`() {
        assertTrue(md(">".repeat(1000) + " bottom").toString().contains("bottom"))
        var block = one(">".repeat(20) + " x")
        var depth = 0
        while (block is Quote) { block = block.blocks.single(); depth++ }
        assertEquals(12, depth)
        assertTrue((block as Para).spans.single().text.endsWith("x"))
        assertTrue(md("*_".repeat(40) + "x" + "_*".repeat(40)).toString().contains("x"))
    }

    @Test(timeout = 20_000)
    fun `long runs of brackets and stars finish in time`() {
        for (c in listOf("[", "*", "`", "[a](", "**a ")) assertTrue(md(c.repeat(12_000 / c.length)).isNotEmpty())
    }

    @Test
    fun `the cache parses once and forgets the oldest`() {
        val cache = RichCache(2)
        val a = cache.get("a")
        val b = cache.get("b")
        assertSame(a, cache.get("a"))
        cache.get("c")
        assertSame(a, cache.get("a"))
        assertNotSame(b, cache.get("b"))
    }
}
