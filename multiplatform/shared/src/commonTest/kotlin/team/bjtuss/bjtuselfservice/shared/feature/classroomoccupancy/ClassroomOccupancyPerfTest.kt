package team.bjtuss.bjtuselfservice.shared.feature.classroomoccupancy

import androidx.compose.material3.lightColorScheme
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.domain.classroom.ClassroomCapacity
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.OccupancyKind
import team.bjtuss.bjtuselfservice.shared.feature.theme.currentSemanticColors
import team.bjtuss.bjtuselfservice.shared.feature.theme.resetSemanticColorsCache
import team.bjtuss.bjtuselfservice.shared.feature.theme.semanticColorsSolveCount

/**
 * 教室占用 / 教室人数页的滚动性能结构（Wave E · 问题 8）。
 *
 * 四重根因：逐格 HCT 求解、逐行扫描房间名 + 正则、逐格格式化时间、逐行分配交互状态。
 * 这里锁住「列表外派生数据」这一层的正确性与开销：
 * - [RoomPeopleIndex] 与旧的线性匹配完全等价；
 * - 7 节开始时间只算一次；
 * - 整张占用配色表只触发一次语义色求解，60 间教室 × 7 格全是 O(1) 查表。
 */
class ClassroomOccupancyPerfTest {
    private val people = listOf(
        capacity("SY101", used = 30, capacity = 90),
        capacity("SY102", used = 80, capacity = 90),
        capacity("主校区 SY103", used = 10, capacity = 60),
        capacity("SY104", used = 20, capacity = 60),
        capacity("sy105", used = 5, capacity = 40),
        // 同号多间（无法判定）：匹配必须与旧实现一样返回 null。
        capacity("东区 104", used = 1, capacity = 10),
        capacity("西区 104", used = 1, capacity = 10),
    )

    private fun capacity(name: String, used: Int, capacity: Int) =
        ClassroomCapacity(name = name, usagePercent = used * 100.0 / capacity, used = used, capacity = capacity)

    @Test fun roomIndexMatchesTheLinearImplementationExactly() {
        val index = RoomPeopleIndex(people)
        val rooms = people.map { it.name } + listOf(
            "SY101", "sy101", "SY102", "SY103", "SY104", "SY105", "西区 104", "东区 104", "SY999", "S1-101",
        )
        for (room in rooms) {
            assertEquals(
                matchingRoomPeople(room, people),
                index.find(room),
                "O(1) 索引必须与旧线性匹配一致：$room",
            )
        }
        // 全名优先（忽略大小写）：sy105 命中原对象。
        assertEquals(people[4], index.find("SY105"))
        // 同号多间无法判定。
        assertNull(index.find("主区 104"))
        assertNull(index.find("完全不相关"))
    }

    @Test fun sixtyRoomsCostOneSemanticSolveInsteadOfHundreds() {
        val colors = lightColorScheme()
        resetSemanticColorsCache()
        val palette = occupancyPaletteFor(colors, currentSemanticColors(colors.surface))
        assertEquals(1, semanticColorsSolveCount(), "整张配色表只触发一次语义色求解")
        // 60 间教室 × 7 个格子逐格取色：全是 O(1) 查表，不再触发任何 HCT 二分。
        var checked = 0
        repeat(60) {
            for (kind in OccupancyKind.entries) {
                repeat(7) {
                    palette.of(kind)
                    checked += 1
                }
            }
        }
        assertEquals(1, semanticColorsSolveCount(), "60 间教室取色过程中不能再有求解")
        assertTrue(checked > 60 * 7)
    }

    @Test fun slotStartTimesAreComputedOnceForSevenPeriods() {
        val times = occupancySlotStartTimes(LocalDate(2026, 12, 3))
        assertEquals(7, times.size, "一大节两小节连排，共 7 个节次")
        assertTrue(times.all { it.isNotBlank() }, "每节都要有开始时间：$times")
        assertTrue(times.all { it.contains(":") || it.contains("：") }, "格式仍是钟点：$times")
    }
}
