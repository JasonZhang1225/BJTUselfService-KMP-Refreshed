package team.bjtuss.bjtuselfservice.shared.util

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.nodes.Node
import com.fleeksoft.ksoup.nodes.TextNode

sealed interface SchoolRichTextBlock {
    data class Paragraph(val text: String) : SchoolRichTextBlock
    data class Table(val rows: List<List<String>>) : SchoolRichTextBlock
}

/**
 * 把学校侧可能是 HTML 或纯文本的「长说明」整理成适合 Compose Text 的多行纯文本。
 *
 * - HTML：`<br>` / 块级结束标签 → 换行，再去标签；样式/脚本内容不进入正文
 * - 纯文本：在「1. / 2、 / 1）」等条目序号前断行（老师常写成一整段）
 */
fun schoolRichTextToPlainMultiline(source: String?): String {
    return schoolRichTextToBlocks(source).joinToString("\n") { block ->
        when (block) {
            is SchoolRichTextBlock.Paragraph -> block.text
            is SchoolRichTextBlock.Table -> block.rows.joinToString("\n") { row ->
                row.joinToString("\t")
            }
        }
    }
}

fun schoolRichTextToBlocks(source: String?): List<SchoolRichTextBlock> {
    if (source.isNullOrBlank()) return emptyList()
    val trimmed = source.trim()
    return if (trimmed.contains('<') && trimmed.contains('>')) {
        htmlFragmentToBlocks(trimmed)
    } else {
        normalizeSchoolRichText(trimmed)
            .takeIf(String::isNotBlank)
            ?.let { listOf(SchoolRichTextBlock.Paragraph(it)) }
            .orEmpty()
    }
}

private val blockTags = setOf(
    "address", "article", "aside", "blockquote", "div", "dl", "fieldset", "figcaption",
    "figure", "footer", "form", "h1", "h2", "h3", "h4", "h5", "h6", "header", "hr",
    "li", "main", "nav", "ol", "p", "pre", "section", "ul",
)

private val ignoredTags = setOf("head", "link", "meta", "noscript", "script", "style", "template", "title")

// 以显式栈代替递归。enter 返回 false 表示整个子树已处理或应忽略。
private fun walkSchoolHtml(root: Node, enter: (Node) -> Boolean, leave: (Element) -> Unit) {
    val stack = ArrayDeque<Pair<Node, Boolean>>()
    stack.addLast(root to false)
    while (stack.isNotEmpty()) {
        val (node, closing) = stack.removeLast()
        if (closing) {
            leave(node as Element)
        } else if (enter(node)) {
            if (node is Element) stack.addLast(node to true)
            val children = node.childNodes()
            for (index in children.indices.reversed()) stack.addLast(children[index] to false)
        }
    }
}

private fun htmlFragmentToBlocks(html: String): List<SchoolRichTextBlock> {
    val root = Ksoup.parse(html).body()
    val blocks = mutableListOf<SchoolRichTextBlock>()
    val pendingText = StringBuilder()

    fun flushText() {
        normalizeSchoolRichText(pendingText.toString())
            .takeIf(String::isNotBlank)
            ?.let { blocks += SchoolRichTextBlock.Paragraph(it) }
        pendingText.clear()
    }

    fun appendBreak() {
        if (pendingText.isNotEmpty() && pendingText.last() != '\n') pendingText.append('\n')
    }

    walkSchoolHtml(root, enter = { node ->
        val tag = (node as? Element)?.tagName()?.lowercase()
        when {
            node is TextNode -> { pendingText.append(node.text()); false }
            tag in ignoredTags -> false
            tag == "table" -> {
                flushText()
                parseRichTextTable(node)?.let { blocks += SchoolRichTextBlock.Table(it) }
                    ?: pendingText.append(node.text())
                appendBreak()
                false
            }
            tag == "br" -> { appendBreak(); false }
            else -> true
        }
    }, leave = { element ->
        if (element.tagName().lowercase() in blockTags) appendBreak()
    })
    flushText()
    return blocks
}

private fun parseRichTextTable(table: Element): List<List<String>>? {
    val rows = table.select("tr").mapNotNull { row ->
        val cells = row.children().filter { cell ->
            val tag = cell.tagName().lowercase()
            tag == "td" || tag == "th"
        }
        if (cells.isEmpty()) {
            null
        } else {
            cells.map { cell ->
                normalizeSchoolRichText(cell.text())
            }
        }
    }.filter { row -> row.any(String::isNotBlank) }
    return rows.takeIf { it.isNotEmpty() }
}

private fun normalizeSchoolRichText(value: String): String = breakNumberedItems(value)
    .replace("\r\n", "\n")
    .replace('\r', '\n')
    .replace('\u00a0', ' ')
    .lines()
    .map { it.replace(Regex("[ \\t]+"), " ").trim() }
    .filter { it.isNotEmpty() }
    .joinToString("\n")

/**
 * 在「数字 + . / 、 / )」类条目序号前插入换行。
 * 仅当序号前已有非空白字符时插入，避免行首重复空行。
 * 同时覆盖「。3. 实验」这种中文句号后紧跟序号的情况。
 */
private fun breakNumberedItems(text: String): String {
    if (text.isBlank()) return text
    // 中文句号/分号后接序号：优先断行
    var result = text.replace(
        Regex("""([。；;!?？])\s*(?=(\d{1,2})([.、．)]|）))"""),
        "$1\n",
    )
    // 空白后接「1. / 2、 / 3）」且不在行首
    result = result.replace(
        Regex("""(?<=\S)[ \t]+(?=(\d{1,2})([.、．)]|）)\s*\S)"""),
        "\n",
    )
    return result
}

/** Only retain text and presentation tags; never retain remote URLs, attributes or active content. */
fun schoolRichTextSafeFragment(source: String): String {
    fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    val allowed = blockTags + setOf("b", "strong", "i", "em", "u", "s", "del", "table", "tr", "td", "th")
    return buildString {
        walkSchoolHtml(Ksoup.parse(source).body(), enter = { node ->
            val tag = (node as? Element)?.tagName()?.lowercase()
            when {
                node is TextNode -> { append(escape(node.getWholeText())); false }
                tag in hiddenHtmlTags -> false
                tag == "br" -> { append("<br>"); false }
                else -> {
                    if (tag in allowed) append("<$tag>")
                    true
                }
            }
        }, leave = { element ->
            val tag = element.tagName().lowercase()
            if (tag in allowed) append("</$tag>")
        })
    }
}

private val hiddenHtmlTags = ignoredTags + setOf("iframe", "object", "embed")
private val htmlWhitespace = Regex("[\\t\\r\\n ]+")
private val inlineStyles = mapOf(
    "b" to androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
    "i" to androidx.compose.ui.text.SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
    "u" to androidx.compose.ui.text.SpanStyle(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
    "s" to androidx.compose.ui.text.SpanStyle(textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough),
)

private fun htmlStyle(tag: String?) = inlineStyles[when (tag) {
    "strong", "th" -> "b"
    "em" -> "i"
    "del" -> "s"
    else -> tag
}]

/** Render a limited, non-interactive subset of school HTML as accessible Compose text. */
fun schoolRichTextToAnnotated(source: String?): androidx.compose.ui.text.AnnotatedString {
    if (source.isNullOrBlank()) return androidx.compose.ui.text.AnnotatedString("")
    if (!source.contains('<') || !source.contains('>')) return androidx.compose.ui.text.AnnotatedString(schoolRichTextToPlainMultiline(source))
    val builder = androidx.compose.ui.text.AnnotatedString.Builder()
    var atLineStart = true
    fun lineBreak() {
        if (!atLineStart) builder.append("\n")
        atLineStart = true
    }
    walkSchoolHtml(Ksoup.parse(source).body(), enter = { node ->
        val tag = (node as? Element)?.tagName()?.lowercase()
        when {
            node is TextNode -> {
                val text = node.getWholeText().replace(htmlWhitespace, " ").replace('\u00a0', ' ')
                if (text.isNotEmpty()) {
                    builder.append(text)
                    atLineStart = false
                }
                false
            }
            tag in hiddenHtmlTags -> false
            tag == "br" -> { lineBreak(); false }
            else -> {
                if (tag in blockTags || tag == "tr") lineBreak()
                htmlStyle(tag)?.let { builder.pushStyle(it) }
                true
            }
        }
    }, leave = { element ->
        val tag = element.tagName().lowercase()
        if (htmlStyle(tag) != null) builder.pop()
        if (tag == "td" || tag == "th") {
            builder.append("  ")
            atLineStart = false
        }
        if (tag in blockTags || tag == "tr") lineBreak()
    })
    val result = builder.toAnnotatedString()
    val start = result.text.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
    val end = result.text.indexOfLast { !it.isWhitespace() } + 1
    return if (end <= start) androidx.compose.ui.text.AnnotatedString("") else androidx.compose.ui.text.AnnotatedString.Builder().apply { append(result, start, end) }.toAnnotatedString()
}
