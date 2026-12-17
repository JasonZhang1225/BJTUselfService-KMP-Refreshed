package team.bjtuss.bjtuselfservice.shared.feature.assignment

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.WindowClass
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeChangeDomain
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppSection
import team.bjtuss.bjtuselfservice.shared.feature.shell.AssignmentDetailRoute
import team.bjtuss.bjtuselfservice.shared.feature.shell.CitelDetailRoute
import team.bjtuss.bjtuselfservice.shared.feature.shell.HomeworkDetailRoute
import team.bjtuss.bjtuselfservice.shared.feature.shell.ManualAssignmentDetailRoute
import team.bjtuss.bjtuselfservice.shared.feature.shell.PhyVlabDetailRoute
import team.bjtuss.bjtuselfservice.shared.feature.shell.ShellNavigator
import team.bjtuss.bjtuselfservice.shared.feature.shell.applicationSections
import team.bjtuss.bjtuselfservice.shared.feature.shell.bottomNavSections
import team.bjtuss.bjtuselfservice.shared.feature.shell.toAppSection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 作业模块的路由归属与聚合开关切换：侧栏高亮、首页跳转与手动作业独立入口。 */
class AssignmentRoutingTest {
    private val ios = PlatformInfo(PlatformFamily.IOS, "fixture")

    @Test fun aggregatedDetailRoutesBelongToTheAssignmentSection() = runBlocking {
        val navigator = ShellNavigator(ios, this, null, {}, {}, {}, true, false, WindowClass.Expanded)
        navigator.aggregateAssignments = true
        assertEquals(AppSection.ASSIGNMENTS, navigator.sectionFor(AssignmentDetailRoute))
        assertEquals(AppSection.ASSIGNMENTS, navigator.sectionFor(HomeworkDetailRoute))
        assertEquals(AppSection.ASSIGNMENTS, navigator.sectionFor(PhyVlabDetailRoute))
        assertEquals(AppSection.ASSIGNMENTS, navigator.sectionFor(CitelDetailRoute))
        assertEquals(AppSection.ASSIGNMENTS, navigator.sectionFor(ManualAssignmentDetailRoute))

        navigator.aggregateAssignments = false
        // 聚合详情路由只服务聚合模式，仍归属「作业」；关闭后不再被推入。
        assertEquals(AppSection.ASSIGNMENTS, navigator.sectionFor(AssignmentDetailRoute))
        assertEquals(AppSection.HOMEWORK, navigator.sectionFor(HomeworkDetailRoute))
        assertEquals(AppSection.PHYVLAB, navigator.sectionFor(PhyVlabDetailRoute))
        assertEquals(AppSection.CITEL, navigator.sectionFor(CitelDetailRoute))
        assertEquals(AppSection.MANUAL_ASSIGNMENTS, navigator.sectionFor(ManualAssignmentDetailRoute))
    }

    @Test fun homeDomainsFollowTheAggregationSwitch() {
        assertEquals(AppSection.ASSIGNMENTS, HomeChangeDomain.HOMEWORK.toAppSection(true))
        assertEquals(AppSection.ASSIGNMENTS, HomeChangeDomain.MANUAL_ASSIGNMENT.toAppSection(true))
        assertEquals(AppSection.ASSIGNMENTS, HomeChangeDomain.PHYVLAB.toAppSection(true))
        assertEquals(AppSection.ASSIGNMENTS, HomeChangeDomain.CITEL.toAppSection(true))
        assertEquals(AppSection.HOMEWORK, HomeChangeDomain.HOMEWORK.toAppSection(false))
        assertEquals(AppSection.MANUAL_ASSIGNMENTS, HomeChangeDomain.MANUAL_ASSIGNMENT.toAppSection(false))
        assertEquals(AppSection.PHYVLAB, HomeChangeDomain.PHYVLAB.toAppSection(false))
        assertEquals(AppSection.CITEL, HomeChangeDomain.CITEL.toAppSection(false))
    }

    @Test fun manualEntryIsOnlyOfferedWhenAggregationIsOff() {
        val aggregated = AppPreferences(aggregateAssignments = true)
        val separated = AppPreferences(aggregateAssignments = false, citelEnabled = true)
        assertFalse(AppSection.MANUAL_ASSIGNMENTS in applicationSections(aggregated))
        assertTrue(AppSection.MANUAL_ASSIGNMENTS in applicationSections(separated))
        // 关闭聚合后「作业」聚合页不再存在，三个来源与手动作业各自独立。
        assertFalse(AppSection.ASSIGNMENTS in applicationSections(separated))
        assertTrue(AppSection.HOMEWORK in applicationSections(separated))
        assertTrue(AppSection.CITEL in applicationSections(separated))
        // 手动作业默认不进底栏，只作为「应用」目录里的同级入口。
        assertFalse(AppSection.MANUAL_ASSIGNMENTS in bottomNavSections(separated))
        assertEquals(
            listOf(AppSection.HOME, AppSection.HOMEWORK, AppSection.PHYVLAB, AppSection.MORE, AppSection.SETTINGS),
            bottomNavSections(separated.copy(bottomNavigationItems = listOf("HOMEWORK", "PHYVLAB", "CITEL"))),
        )
        assertEquals(
            listOf(AppSection.HOME, AppSection.HOMEWORK, AppSection.PHYVLAB, AppSection.CITEL, AppSection.MORE),
            bottomNavSections(separated.copy(bottomNavigationItems = listOf("HOMEWORK", "PHYVLAB", "CITEL"), pinSettingsInNavigation = false)),
        )
    }

    @Test fun switchingAggregationRealignsTheCurrentPage() = runBlocking {
        val navigator = ShellNavigator(ios, this, null, {}, {}, {}, false, false, WindowClass.Expanded)
        navigator.aggregateAssignments = true
        navigator.navigateToSection(
            AppSection.ASSIGNMENTS, AppPreferences(aggregateAssignments = true),
            bottomNavSections(AppPreferences(aggregateAssignments = true)),
        )
        repeat(3) { yield() }
        assertEquals(AppSection.ASSIGNMENTS, navigator.currentRoute)
        navigator.realignAfterAggregateChange(false)
        assertEquals(AppSection.HOMEWORK, navigator.currentRoute)
        navigator.realignAfterAggregateChange(true)
        assertEquals(AppSection.ASSIGNMENTS, navigator.currentRoute)

        navigator.realignAfterAggregateChange(false)
        navigator.navigateToSection(
            AppSection.MANUAL_ASSIGNMENTS, AppPreferences(aggregateAssignments = false),
            bottomNavSections(AppPreferences(aggregateAssignments = false)),
        )
        repeat(3) { yield() }
        assertEquals(AppSection.MANUAL_ASSIGNMENTS, navigator.currentRoute)
        // 手动作业独立页只在关闭聚合时存在；重新开启后回「作业」。
        navigator.realignAfterAggregateChange(true)
        assertEquals(AppSection.ASSIGNMENTS, navigator.currentRoute)
    }

    @Test fun nativeDetailRequestIsConsumedExactlyOnce() {
        val state = AssignmentNavigationState()
        assertNull(state.selectedKey)
        assertFalse(state.consumeNativeDetailRequest())
        state.select("manual:fixture-1")
        assertEquals("manual:fixture-1", state.selectedKey)
        state.requestNativeDetail()
        assertTrue(state.consumeNativeDetailRequest())
        assertFalse(state.consumeNativeDetailRequest())
        state.clear()
        assertNull(state.selectedKey)
    }
}
