package team.bjtuss.bjtuselfservice.shared.data.moodle

import com.fleeksoft.ksoup.Ksoup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class MoodleSubmissionStatementTest {
    @Test
    fun physicsStatementWithHtmlLineBreaksKeepsAllClausesWithoutBorders() {
        val alignedHtmlLines = physicsFramedStatementLines.map { it.replace("  ", "&nbsp;&nbsp;") }
        val brHtml = alignedHtmlLines.joinToString("<br>")
        val paragraphHtml = alignedHtmlLines.joinToString("") { "<p>$it</p>" }
        listOf(brHtml, paragraphHtml).forEach { innerHtml ->
            val cleaned = extractFromHtml(innerHtml)
            assertEquals(physicsStatementExpected, cleaned)
            assertCleanDeclaration(cleaned)
        }
    }

    @Test
    fun flattenedPhysicsStatementIsSplitBackIntoCleanClauses() {
        val cleaned = normalizeMoodleSubmissionStatement(physicsStatementFlattened)
        assertEquals(physicsStatementExpected, cleaned)
        assertCleanDeclaration(cleaned)
    }

    @Test
    fun plainMultiParagraphStatementKeepsParagraphStructureAndLegitimatePipes() {
        val html = "<p>第一段：请独立完成本次作业。</p>" +
            "<p>第二段：评分标准 A | B | C 仅作示例。</p>" +
            "<p>第三段：提交后不可修改。</p>"
        val expected = listOf(
            "第一段：请独立完成本次作业。",
            "第二段：评分标准 A | B | C 仅作示例。",
            "第三段：提交后不可修改。",
        ).joinToString("\n")
        assertEquals(expected, extractFromHtml(html))
    }

    @Test
    fun plainStatementWithBlankLineParagraphsIsPreserved() {
        val plain = "第一段：请独立完成本次作业。\n\n第二段：提交后不可修改。"
        assertEquals(plain, normalizeMoodleSubmissionStatement(plain))
        assertEquals(plain, extractFromHtml(plain.replace("\n", "<br>")))
    }

    @Test
    fun pipeTableIsNotMistakenForAsciiFrame() {
        val table = "| 项目 | 要求 |\n| --- | --- |\n| 格式 | PDF |"
        assertEquals(table, normalizeMoodleSubmissionStatement(table))
        assertEquals(table, extractFromHtml(table.replace("\n", "<br>")))
    }

    private fun assertCleanDeclaration(cleaned: String) {
        for (border in listOf('＝', '|', '｜')) {
            assertFalse(cleaned.contains(border), "声明仍残留边框字符 $border")
        }
        assertFalse(Regex("[ \\t\\u00A0\\u3000]{2,}").containsMatchIn(cleaned), "声明仍残留连续空白")
        assertFalse(cleaned.contains('\u00A0'))
    }

    private fun extractFromHtml(innerHtml: String): String {
        val html = """<div id="statement"><input type="checkbox" name="submissionstatement" value="1">$innerHtml</div>"""
        val doc = Ksoup.parse(html)
        val checkbox = doc.selectFirst("input[name=submissionstatement]")!!
        return extractMoodleSubmissionStatement(checkbox.parent())
    }
}
