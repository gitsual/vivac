package dev.vivac.launcher.pc

import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the parser API and node names that RichText.kt maps. */
class MarkdownSpikeTest {
    private val sample = """
        # Title
        Sub
        ---
        a **b** *c* ~~d~~ `e` [f](https://x.org) https://y.org <https://z.org> ![g](h.png) <b>raw</b>
        line  
        > q

        3. one
        - [x] done

        ```kt
        code
        ```

            indented

        | h | i |
        |:--|--:|
        | 1 | 2 |

        ***

        [ref]: https://r.org
        [ref] [t][ref]
    """.trimIndent()

    private fun dump(n: ASTNode, depth: Int, out: StringBuilder) {
        out.append("  ".repeat(depth)).append(n.type.toString()).append(' ')
            .append(sample.substring(n.startOffset, n.endOffset).replace("\n", "\\n").take(40)).append('\n')
        n.children.forEach { dump(it, depth + 1, out) }
    }

    @Test
    fun `the GFM parser yields the nodes the design maps`() {
        val out = StringBuilder()
        dump(MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(sample), 0, out)
        println(out)
        for (name in listOf(
            "ATX_1", "SETEXT_2", "PARAGRAPH", "STRONG", "EMPH", "STRIKETHROUGH", "CODE_SPAN", "INLINE_LINK", "GFM_AUTOLINK",
            "AUTOLINK", "IMAGE", "BLOCK_QUOTE", "ORDERED_LIST", "UNORDERED_LIST", "CHECK_BOX", "CODE_FENCE", "CODE_BLOCK",
            "TABLE", "HORIZONTAL_RULE", "LINK_DEFINITION",
        )) assertTrue(name, out.contains(name))
    }
}
