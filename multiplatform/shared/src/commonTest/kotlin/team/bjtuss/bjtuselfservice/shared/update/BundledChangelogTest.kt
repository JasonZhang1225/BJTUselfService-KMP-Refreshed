package team.bjtuss.bjtuselfservice.shared.update

import kotlin.test.*

class BundledChangelogTest {
    @Test fun versionsRemainDistinctIncludingTestAndDebugBuilds() {
        val entries = BundledChangelog.entries
        assertEquals(entries.size, entries.map { it.tag }.distinct().size)
        assertTrue(entries.any { it.tag == "v2.0.1-KMP" })
        assertTrue(entries.any { it.tag == "v2.0.0-KMP" })
        assertTrue(entries.any { it.tag == "v1.8.6-KMP" })
        assertTrue(entries.any { it.tag == "v1.8.5-EmergencyFix2" })
    }

    @Test fun everyVersionHasThreeReadableSections() {
        BundledChangelog.entries.forEach { release ->
            assertEquals(listOf("新增", "优化", "修复"), release.sections.map { it.title }, release.tag)
            assertTrue(release.sections.all { section -> section.items.isNotEmpty() && section.items.all { it.body.isNotBlank() } })
            val texts = release.sections.flatMap { it.items }.flatMap { listOfNotNull(it.title, it.body) }
            assertFalse(texts.any { "**" in it || "`" in it })
            assertTrue(texts.all { it.isNotBlank() })
        }
    }

    @Test fun boldLeadInBecomesItemTitle() {
        val release = BundledChangelog.entries.single { it.tag == "v2.0.2-fix" }
        val fix = release.sections.single { it.title == "修复" }.items.first()
        assertEquals("修复因学校缺失中间证书导致的无法登录与同步问题，以及2.0.1修复时引入的Bug。", fix.title)
        assertFalse(fix.body.startsWith("修复因学校缺失中间证书"))
    }
}
