package team.bjtuss.bjtuselfservice.shared.data.moodle

import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.nodes.Node
import com.fleeksoft.ksoup.nodes.TextNode

/**
 * 解析并整理 Moodle 最终提交页面的 `submissionstatement`。
 *
 * 老师可能用 `＝` 和 `|` 手绘单列 ASCII 边框，并配合 `<br>` / `<p>` 换行；Ksoup 的 `text()`
 * 会把所有换行压成空格。这里先保留块级标签、`<br>` 与 `<pre>` 的行结构，再识别并剥离
 * ASCII 装饰框，同时保证普通多段声明和表格中的合法 `|` 原样保留。
 */
internal fun extractMoodleSubmissionStatement(element: Element?): String {
    if (element == null) return ""
    return normalizeMoodleSubmissionStatement(extractStatementTextWithLineBreaks(element))
}

internal fun normalizeMoodleSubmissionStatement(raw: String): String {
    val text = raw.replace("\r\n", "\n").replace('\r', '\n')
    if (text.isBlank()) return ""
    return if (looksLikeAsciiFramedStatement(text)) cleanAsciiFramedStatement(text) else cleanPlainStatement(text)
}

private val statementIgnoredTags = setOf("head", "link", "meta", "noscript", "script", "style", "template", "title")
private val statementBlockTags = setOf(
    "address", "article", "aside", "blockquote", "dd", "div", "dl", "dt", "fieldset",
    "figcaption", "figure", "footer", "form", "h1", "h2", "h3", "h4", "h5", "h6",
    "header", "hr", "li", "main", "nav", "ol", "p", "pre", "section", "table", "tbody",
    "tfoot", "thead", "tr", "ul",
)
private val preformattedStyleRegex = Regex("""white-space\s*:\s*(?:pre|pre-wrap|break-spaces)""", RegexOption.IGNORE_CASE)
private val equalsRuleRegex = Regex("[＝=]{4,}")
private val multipleSpacesRegex = Regex(" {2,}")
private val numberItemRegex = Regex("""^\d+[\.、．)）\s]""")
private val bulletItemRegex = Regex("""^(?:[•·▪◦●\-*]|[（(]?\d+[)）])\s*""")
private val sentenceEndChars = setOf('。', '！', '？', '：', '；', '.', '!', '?', ':', ';')
private val continuationEndChars = setOf('，', '、', ',', '—', '…')
private val closingPunctuation = setOf('”', '’', '"', '\'', '」', '』', '）', ')', '】', '》')
private val asciiDecorationChars = setOf('=', '＝', '-', '─', '—', '_', '*', '+', '|', '｜')

private fun extractStatementTextWithLineBreaks(root: Element): String {
    val out = StringBuilder()
    val rootPreformatted = root.tagName().lowercase() == "pre" ||
        preformattedStyleRegex.containsMatchIn(root.attr("style"))

    fun appendBreak() {
        if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
    }

    fun appendText(rawText: String, preformatted: Boolean) {
        if (rawText.isEmpty()) return
        val text = rawText.replace("\r\n", "\n").replace('\r', '\n')
        if (preformatted) {
            out.append(text)
            return
        }
        var pendingSpace = false
        for (ch in text) {
            if (ch == ' ' || ch == '\t' || ch == '\n' || ch == '\u000C') {
                pendingSpace = true
            } else {
                if (pendingSpace && out.isNotEmpty() && out.last() != '\n' && !out.last().isBlankSpace()) {
                    out.append(' ')
                }
                pendingSpace = false
                out.append(ch)
            }
        }
        if (pendingSpace && out.isNotEmpty() && out.last() != '\n' && !out.last().isBlankSpace()) {
            out.append(' ')
        }
    }

    fun visit(node: Node, preformatted: Boolean) {
        when (node) {
            is TextNode -> appendText(node.getWholeText(), preformatted)
            is Element -> {
                val tag = node.tagName().lowercase()
                if (tag in statementIgnoredTags) return
                if (tag == "br") {
                    if (out.isNotEmpty()) out.append('\n')
                    return
                }
                val isBlock = tag in statementBlockTags
                val isPre = preformatted || tag == "pre" ||
                    preformattedStyleRegex.containsMatchIn(node.attr("style"))
                if (isBlock) appendBreak()
                node.childNodes().forEach { visit(it, isPre) }
                if (tag == "td" || tag == "th") out.append(' ')
                if (isBlock) appendBreak()
            }
            else -> node.childNodes().forEach { visit(it, preformatted) }
        }
    }

    root.childNodes().forEach { visit(it, rootPreformatted) }
    return out.toString()
}

private fun Char.isBlankSpace(): Boolean = this == ' ' || this == '\u00A0' || this == '\u3000'

private fun isDecorationLine(line: String): Boolean {
    val trimmed = line.trim()
    if (trimmed.isEmpty()) return false
    var visible = 0
    for (ch in trimmed) {
        when {
            ch in asciiDecorationChars -> visible++
            ch.isWhitespace() || ch == '\u00A0' || ch == '\u3000' -> Unit
            else -> return false
        }
    }
    return visible >= 4
}

private fun isOnlyWhitespace(text: String): Boolean = text.all { it.isWhitespace() || it == '\u00A0' || it == '\u3000' }

private fun isDecorationFragment(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return true
    return trimmed.lines().all { line -> line.isBlank() || isOnlyWhitespace(line) || isDecorationLine(line) }
}

private fun String.isPipeOnlyLine(): Boolean {
    val normalized = replace('\u00A0', ' ').replace('\u3000', ' ').trim()
    if (normalized.isEmpty()) return false
    var hasPipe = false
    for (ch in normalized) {
        when (ch) {
            '|', '｜' -> hasPipe = true
            ' ', '\t' -> Unit
            else -> return false
        }
    }
    return hasPipe
}

private fun String.isFramedLine(): Boolean {
    val s = trim()
    if (s.length < 2) return false
    val first = s.first()
    val last = s.last()
    if ((first != '|' && first != '｜') || (last != '|' && last != '｜')) return false
    return s.count { it == '|' || it == '｜' } == 2
}

private fun reconstructFlattenedCells(text: String): List<String>? {
    val pipePositions = text.indices.filter { text[it] == '|' || text[it] == '｜' }
    if (pipePositions.size < 4 || pipePositions.size % 2 != 0) return null
    if (!isDecorationFragment(text.substring(0, pipePositions.first()))) return null
    if (!isDecorationFragment(text.substring(pipePositions.last() + 1))) return null
    val cells = mutableListOf<String>()
    var index = 0
    while (index < pipePositions.size) {
        val left = pipePositions[index]
        val right = pipePositions[index + 1]
        if (index > 0) {
            val gap = text.substring(pipePositions[index - 1] + 1, left)
            if (!isOnlyWhitespace(gap)) return null
        }
        cells += text.substring(left + 1, right)
        index += 2
    }
    return cells
}

private fun looksLikeAsciiFramedStatement(text: String): Boolean {
    val trimmedWhole = text.trim()
    if (trimmedWhole.isEmpty()) return false
    val nonEmptyLines = trimmedWhole.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (nonEmptyLines.isEmpty()) return false
    val pipeCount = trimmedWhole.count { it == '|' || it == '｜' }
    if (pipeCount < 2) return false
    if (nonEmptyLines.size == 1) {
        if (!equalsRuleRegex.containsMatchIn(trimmedWhole)) return false
        return reconstructFlattenedCells(trimmedWhole) != null
    }
    // 多列表格 / Markdown 表格的一行通常出现 3 个以上竖线：完全按普通文本兜底，不碰表格。
    if (nonEmptyLines.any { line -> line.count { it == '|' || it == '｜' } > 2 }) return false
    val framedLines = nonEmptyLines.filter { it.isFramedLine() }
    val hasEmptyBorderLine = nonEmptyLines.any { it.isPipeOnlyLine() }
    val hasHorizontalRule = nonEmptyLines.any(::isDecorationLine) || equalsRuleRegex.containsMatchIn(trimmedWhole)
    if (framedLines.size >= 2) return true
    if (hasEmptyBorderLine && framedLines.isNotEmpty()) return true
    if (hasHorizontalRule && (framedLines.isNotEmpty() || hasEmptyBorderLine)) return true
    return false
}

private fun extractFramedContentLines(raw: String): List<String> {
    val trimmed = raw.trim()
    val nonEmptyLines = trimmed.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val rawCells: List<String> = if (nonEmptyLines.size == 1) {
        reconstructFlattenedCells(trimmed).orEmpty()
    } else {
        val cells = mutableListOf<String>()
        for (line in nonEmptyLines) {
            val logical = line.replace('\u00A0', ' ').replace('\u3000', ' ').trim()
            if (logical.isEmpty() || isDecorationLine(logical) || logical.isPipeOnlyLine()) continue
            var content = logical
            if (content.first() == '|' || content.first() == '｜') content = content.drop(1)
            if (content.isNotEmpty() && (content.last() == '|' || content.last() == '｜')) content = content.dropLast(1)
            cells += content
        }
        cells
    }
    return rawCells.map(::collapseFramedSpaces)
        .filter { it.isNotEmpty() && !isDecorationLine(it) }
}

private fun collapseFramedSpaces(value: String): String {
    val unified = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '\u00A0', '\u3000', '\t', '\n', '\r' -> append(' ')
                else -> append(ch)
            }
        }
    }
    return multipleSpacesRegex.replace(unified, " ").trim()
}

private fun cleanPlainStatement(raw: String): String {
    val unified = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '\u00A0', '\u3000' -> append(' ')
                else -> append(ch)
            }
        }
    }
    val lines = unified.lines().map { it.trimEnd() }
        .dropWhile { it.isBlank() }
        .dropLastWhile { it.isBlank() }
    if (lines.isEmpty()) return ""
    val out = mutableListOf<String>()
    var pendingBlank = false
    for (line in lines) {
        if (line.isBlank()) {
            pendingBlank = out.isNotEmpty()
        } else {
            if (pendingBlank && out.isNotEmpty()) out += ""
            pendingBlank = false
            out += line
        }
    }
    return out.joinToString("\n")
}

private fun isShortListLike(line: String): Boolean {
    val core = line.trim().trimEnd { it in closingPunctuation }.trim()
    if (core.isEmpty() || core.length > 16) return false
    if (core.last() in sentenceEndChars || core.last() in continuationEndChars) return false
    val hasListSeparator = core.any { it == '，' || it == '、' || it == ',' }
    val hasNoSentencePunctuation = core.none { it in "。！？：；.!?:;" }
    return hasListSeparator || (core.length <= 8 && hasNoSentencePunctuation)
}

private fun shouldMergeFramedLine(previous: String, next: String): Boolean {
    if (numberItemRegex.containsMatchIn(next) || bulletItemRegex.containsMatchIn(next)) return false
    val previousCore = previous.trimEnd().trimEnd { it in closingPunctuation }.trimEnd()
    val previousLast = previousCore.lastOrNull() ?: return false
    if (previousLast in sentenceEndChars) return false
    if (previousLast in continuationEndChars) return true
    if (isShortListLike(previousCore) || isShortListLike(next)) return false
    return true
}

private fun joinContinuation(previous: String, next: String): String {
    if (previous.isEmpty()) return next
    if (next.isEmpty()) return previous
    val last = previous.last()
    val first = next.first()
    val needsSpace = last.code < 128 && last.isLetterOrDigit() && first.code < 128 && first.isLetterOrDigit()
    return if (needsSpace) "$previous $next" else previous + next
}

private fun cleanAsciiFramedStatement(raw: String): String {
    val lines = extractFramedContentLines(raw)
    if (lines.isEmpty()) return cleanPlainStatement(raw)
    val output = mutableListOf<String>()
    for (line in lines) {
        if (numberItemRegex.containsMatchIn(line)) {
            if (output.isNotEmpty() && output.last().isNotEmpty()) output += ""
            output += line
            continue
        }
        if (output.isEmpty() || output.last().isEmpty()) {
            output += line
            continue
        }
        val previous = output.last()
        if (shouldMergeFramedLine(previous, line)) {
            output[output.lastIndex] = joinContinuation(previous, line)
        } else {
            output += line
        }
    }
    return output.joinToString("\n").trim()
}
