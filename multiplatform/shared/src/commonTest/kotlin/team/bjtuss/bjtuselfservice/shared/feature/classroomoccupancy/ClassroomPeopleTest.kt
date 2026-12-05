package team.bjtuss.bjtuselfservice.shared.feature.classroomoccupancy

import kotlin.test.*
import team.bjtuss.bjtuselfservice.shared.domain.classroom.ClassroomCapacity

class ClassroomPeopleTest {
    @Test fun roomNumberFallbackMatchesOfficialRoomAndRejectsAmbiguousRows() {
        val people = ClassroomCapacity("思源楼101", 20.0, 18, 90)
        assertEquals(people, matchingRoomPeople("SY101", listOf(people)))
        assertNull(matchingRoomPeople("SY102", listOf(people)))
        assertNull(matchingRoomPeople("SY101", listOf(people, people.copy(name = "另一间101"))))
    }

    @Test fun indexKeepsFirstRecordPerFoldedName() {
        // 同名（忽略大小写）多行时保留首行，与旧版 putIfAbsent 的语义一致。
        val first = ClassroomCapacity("思源楼101", 20.0, 18, 90)
        val second = ClassroomCapacity("思源楼101", 30.0, 28, 95)
        val index = RoomPeopleIndex(listOf(first, second))
        assertEquals(first, index.find("思源楼101"))
        // 房号兜底遇同名多行时视为无法判定，返回 null（与 matchingRoomPeople 一致）。
        assertNull(index.find("思源楼 101"))
    }
}
