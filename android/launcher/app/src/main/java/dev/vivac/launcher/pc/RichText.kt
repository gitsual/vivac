package dev.vivac.launcher.pc

import org.intellij.markdown.MarkdownElementTypes as El
import org.intellij.markdown.MarkdownTokenTypes as Tok
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.parser.MarkdownParser

/** One drawable block of a reply. Pure data: the parser builds it, RichReply draws it. */
sealed interface MdBlock {
    data class Para(val spans: List<MdSpan.Run>) : MdBlock
    data class Heading(val level: Int, val spans: List<MdSpan.Run>) : MdBlock
    data class Code(val text: String) : MdBlock
    data class Quote(val blocks: List<MdBlock>) : MdBlock

    /** A list: numbered from [start], or bulleted when it is null. */
    data class Items(val start: Int?, val items: List<Item>) : MdBlock {
        data class Item(val checked: Boolean?, val blocks: List<MdBlock>)
    }

    /** A table: [head] and every row hold one cell (its runs) per column. */
    data class Table(val head: List<List<MdSpan.Run>>, val rows: List<List<List<MdSpan.Run>>>) : MdBlock

    data object Rule : MdBlock
}

/** Inline content, flat: nesting becomes flags. */
sealed interface MdSpan {
    data class Run(val text: String, val bold: Boolean, val italic: Boolean, val strike: Boolean, val code: Boolean, val link: String?) : MdSpan
}

/** Deeper nesting than this is shown as its source. */
private const val MAX_DEPTH = 12

private val ESCAPE = Regex("""\\([!-/:-@\[-`{-~])""")

private fun plain(text: String) = MdSpan.Run(text, bold = false, italic = false, strike = false, code = false, link = null)

/**
 * The blocks of a Claude reply. Total: it never throws, and a reply that is not blank never comes back empty
 * (malformed Markdown, or a failure, shows the text as it is).
 */
fun parseReply(text: String, parse: (String) -> List<MdBlock> = ::markdown): List<MdBlock> {
    if (text.isBlank()) return emptyList()
    val whole = listOf(MdBlock.Para(listOf(plain(text))))
    val blocks = try {
        parse(text)
    } catch (e: Exception) {
        return whole
    } catch (e: StackOverflowError) {
        return whole
    }
    return if (blocks.any { it.visible() }) blocks else whole
}

private fun MdBlock.visible(): Boolean = when (this) {
    is MdBlock.Para -> spans.any { it.text.isNotBlank() }
    is MdBlock.Heading -> spans.any { it.text.isNotBlank() }
    is MdBlock.Code -> text.isNotBlank()
    is MdBlock.Quote -> blocks.any { it.visible() }
    is MdBlock.Items -> items.any { item -> item.blocks.any { it.visible() } }
    is MdBlock.Table -> (rows + listOf(head)).any { row -> row.any { cell -> cell.any { it.text.isNotBlank() } } }
    MdBlock.Rule -> true
}

private fun markdown(text: String): List<MdBlock> =
    Walk(text, MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(text)).run()

private data class Style(val bold: Boolean = false, val italic: Boolean = false, val strike: Boolean = false, val link: String? = null)

/** One pass over the library's tree; everything it does not map is kept as source text. */
private class Walk(private val src: String, private val root: ASTNode) {
    /** Reference link destinations by label, for `[text][label]`. */
    private val definitions = HashMap<String, String>()

    fun run(): List<MdBlock> {
        define(root, 0)
        return blocks(root.children, 0)
    }

    private fun ASTNode.text() = src.substring(startOffset, endOffset)
    private fun ASTNode.child(type: Any) = children.firstOrNull { it.type == type }

    private fun define(node: ASTNode, depth: Int) {
        if (node.type == El.LINK_DEFINITION) {
            val label = node.child(El.LINK_LABEL)?.text() ?: return
            definitions[label.lowercase()] = node.child(El.LINK_DESTINATION)?.text()?.removeSurrounding("<", ">") ?: return
        } else if (depth <= MAX_DEPTH) node.children.forEach { define(it, depth + 1) }
    }

    private fun blocks(nodes: List<ASTNode>, depth: Int): List<MdBlock> = nodes.mapNotNull { block(it, depth) }

    private fun block(node: ASTNode, depth: Int): MdBlock? {
        // Between blocks: newlines, indentation and the ">" of a quote's lines.
        if (node.type == Tok.EOL || node.type == Tok.WHITE_SPACE || (node.type == Tok.BLOCK_QUOTE && node.children.isEmpty())) return null
        heading(node)?.let { return it }
        return when (node.type) {
            El.PARAGRAPH -> MdBlock.Para(spans(node.children, Style()))
            El.CODE_FENCE -> fence(node)
            El.CODE_BLOCK -> MdBlock.Code(
                node.children.filter { it.type == Tok.CODE_LINE || it.type == Tok.EOL }
                    .joinToString("") { it.text().removePrefix("    ") }.trimEnd(),
            )
            Tok.HORIZONTAL_RULE -> MdBlock.Rule
            GFMElementTypes.TABLE -> table(node)
            El.BLOCK_QUOTE -> if (depth >= MAX_DEPTH) source(node) else MdBlock.Quote(blocks(node.children, depth + 1))
            El.ORDERED_LIST, El.UNORDERED_LIST -> if (depth >= MAX_DEPTH) source(node) else list(node, depth + 1)
            else -> source(node)
        }
    }

    /** Every row gets as many cells as the head: missing ones are empty, extra ones go. */
    private fun table(node: ASTNode): MdBlock {
        fun cells(row: ASTNode) = row.children.filter { it.type == GFMTokenTypes.CELL }.map { trimmed(spans(it.children, Style())) }
        val head = node.child(GFMElementTypes.HEADER)?.let(::cells).orEmpty()
        if (head.isEmpty()) return MdBlock.Code(node.text().trimEnd())
        val rows = node.children.filter { it.type == GFMElementTypes.ROW }.map { row ->
            cells(row).let { c -> List(head.size) { c.getOrElse(it) { emptyList() } } }
        }
        return MdBlock.Table(head, rows)
    }

    /** A cell's runs without the spaces that pad it. */
    private fun trimmed(runs: List<MdSpan.Run>): List<MdSpan.Run> {
        val out = runs.toMutableList()
        if (out.isNotEmpty()) out[0] = out[0].copy(text = out[0].text.trimStart())
        if (out.isNotEmpty()) out[out.lastIndex] = out.last().copy(text = out.last().text.trimEnd())
        return out.filter { it.text.isNotEmpty() }
    }

    private fun source(node: ASTNode) = MdBlock.Para(listOf(plain(node.text().trimEnd())))

    private fun heading(node: ASTNode): MdBlock.Heading? {
        val level = when (node.type) {
            El.ATX_1, El.SETEXT_1 -> 1
            El.ATX_2, El.SETEXT_2 -> 2
            El.ATX_3 -> 3
            El.ATX_4 -> 4
            El.ATX_5 -> 5
            El.ATX_6 -> 6
            else -> return null
        }
        val content = node.child(Tok.ATX_CONTENT) ?: node.child(Tok.SETEXT_CONTENT)
        val inner = content?.children.orEmpty().dropWhile { it.type == Tok.WHITE_SPACE }.dropLastWhile { it.type == Tok.WHITE_SPACE }
        return MdBlock.Heading(level, spans(inner, Style()))
    }

    /** Only the code's own lines: a fence that never closes keeps everything up to the end. */
    private fun fence(node: ASTNode): MdBlock.Code {
        val lines = node.children.dropWhile { it.type != Tok.EOL }.drop(1)
        return MdBlock.Code(lines.filter { it.type == Tok.CODE_FENCE_CONTENT || it.type == Tok.EOL }.joinToString("") { it.text() }.trimEnd('\n'))
    }

    private fun list(node: ASTNode, depth: Int): MdBlock.Items {
        val items = node.children.filter { it.type == El.LIST_ITEM }
        val start = if (node.type == El.ORDERED_LIST) items.first().child(Tok.LIST_NUMBER)?.text()?.takeWhile { it.isDigit() }?.toIntOrNull() else null
        return MdBlock.Items(
            start,
            items.map { item ->
                val check = item.child(GFMTokenTypes.CHECK_BOX)
                val body = item.children.filter { it.type != Tok.LIST_BULLET && it.type != Tok.LIST_NUMBER && it.type != GFMTokenTypes.CHECK_BOX }
                MdBlock.Items.Item(check?.let { 'x' in it.text().lowercase() }, blocks(body, depth))
            },
        )
    }

    private fun spans(nodes: List<ASTNode>, style: Style, depth: Int = 0): List<MdSpan.Run> {
        val out = ArrayList<MdSpan.Run>()
        fun add(text: String, s: Style, code: Boolean = false) {
            if (text.isEmpty()) return
            val run = MdSpan.Run(text, s.bold, s.italic, s.strike, code, s.link)
            val last = out.lastOrNull()
            if (last != null && last.copy(text = text) == run) out[out.lastIndex] = last.copy(text = last.text + text) else out += run
        }
        var lineStart = true
        fun walk(node: ASTNode, s: Style, depth: Int) {
            val type = node.type
            // A continuation line's indentation and quote marks are not part of the text.
            if (type == Tok.BLOCK_QUOTE || (lineStart && type == Tok.WHITE_SPACE)) return
            lineStart = type == Tok.EOL
            fun inside(inner: List<ASTNode>, with: Style) = inner.forEach { walk(it, with, depth + 1) }
            when {
                type == Tok.EOL -> {
                    // Trailing spaces (a hard break) go.
                    out.lastOrNull()?.takeIf { !it.code }?.let { out[out.lastIndex] = it.copy(text = it.text.trimEnd(' ')) }
                    add("\n", s)
                }
                type == Tok.HARD_LINE_BREAK -> Unit
                type == GFMTokenTypes.GFM_AUTOLINK -> add(node.text(), safeLink(node.text())?.let { s.copy(link = it) } ?: s)
                node.children.isEmpty() -> add(ESCAPE.replace(node.text(), "$1"), s)
                depth >= MAX_DEPTH -> add(node.text(), s)
                type == El.EMPH -> inside(node.children.drop(1).dropLast(1), s.copy(italic = true))
                type == El.STRONG -> inside(node.children.drop(2).dropLast(2), s.copy(bold = true))
                type == GFMElementTypes.STRIKETHROUGH ->
                    inside(node.children.dropWhile { it.type == GFMTokenTypes.TILDE }.dropLastWhile { it.type == GFMTokenTypes.TILDE }, s.copy(strike = true))
                type == El.CODE_SPAN -> add(code(node), s, code = true)
                type == El.INLINE_LINK || type == El.FULL_REFERENCE_LINK || type == El.SHORT_REFERENCE_LINK -> {
                    val url = destination(node)?.let(::safeLink)
                    if (url == null) add(node.text(), s)
                    else inside(label(node), s.copy(link = url))
                }
                type == El.AUTOLINK -> {
                    val url = safeLink(node.text().removeSurrounding("<", ">"))
                    if (url == null) add(node.text(), s) else add(url, s.copy(link = url))
                }
                type == El.IMAGE -> image(node, s).let { (text, style) -> add(text, style) }
                else -> inside(node.children, s)
            }
        }
        nodes.forEach { walk(it, style, depth) }
        return out
    }

    private fun code(node: ASTNode): String {
        val text = src.substring(node.children.first().endOffset, node.children.last().startOffset).replace('\n', ' ')
        return if (text.length > 1 && text.first() == ' ' && text.last() == ' ' && text.isNotBlank()) text.substring(1, text.length - 1) else text
    }

    private fun destination(link: ASTNode): String? =
        if (link.type == El.INLINE_LINK) link.child(El.LINK_DESTINATION)?.text()?.removeSurrounding("<", ">")
        else link.child(El.LINK_LABEL)?.let { definitions[it.text().lowercase()] }

    /** The nodes between the label's brackets. */
    private fun label(link: ASTNode): List<ASTNode> =
        (link.child(El.LINK_TEXT) ?: link.child(El.LINK_LABEL))?.children.orEmpty().drop(1).dropLast(1)

    /** A remote image is a link to it; a local one is its alternative text or file name. Nothing is fetched. */
    private fun image(node: ASTNode, s: Style): Pair<String, Style> {
        val link = node.children.firstOrNull { it.children.isNotEmpty() }
        val dest = link?.let(::destination) ?: return node.text() to s
        val alt = label(link).joinToString("") { it.text() }
        val url = safeLink(dest)
        return when {
            url != null -> alt.ifBlank { url } to s.copy(link = url)
            ':' !in dest -> alt.ifBlank { dest.substringAfterLast('/') } to s
            else -> node.text() to s
        }
    }
}

/** Parsed replies, the latest [size] used; filled off the main thread and read while composing. */
class RichCache(private val size: Int = 100) {
    private val replies = object : LinkedHashMap<String, List<MdBlock>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MdBlock>>) = size > this@RichCache.size
    }

    fun get(text: String): List<MdBlock> {
        synchronized(replies) { replies[text] }?.let { return it }
        val blocks = parseReply(text)
        return synchronized(replies) { replies.getOrPut(text) { blocks } }
    }
}
