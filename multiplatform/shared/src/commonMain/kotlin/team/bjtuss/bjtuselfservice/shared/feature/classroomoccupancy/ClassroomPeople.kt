package team.bjtuss.bjtuselfservice.shared.feature.classroomoccupancy

import team.bjtuss.bjtuselfservice.shared.domain.classroom.ClassroomCapacity

/**
 * 教室名 → 第三方人数估计的 O(1) 索引。
 *
 * 上一版每行在 `LazyColumn` 构建期线性扫描整份 `people`，还要为每个名字跑一次正则：
 * 60+ 间教室就是 60 次全表扫描 + 上百次正则匹配，滚动时和列表组合抢同一帧。
 *
 * 匹配语义与 [matchingRoomPeople] 完全一致：先按忽略大小写的全名命中，
 * 再退回「末位房号唯一」的兜底（同号多间视为无法判定，返回 null）。
 * 索引在数据变化时建一次，之后每行 O(1)。
 */
internal class RoomPeopleIndex(people: List<ClassroomCapacity>) {
    private val byName: Map<String, ClassroomCapacity>
    private val byNumber: Map<String, List<ClassroomCapacity>>

    init {
        val names = HashMap<String, ClassroomCapacity>(people.size * 2)
        val numbers = HashMap<String, MutableList<ClassroomCapacity>>(people.size * 2)
        for (person in people) {
            // 首个同名记录优先；`putIfAbsent` 是 Java 8 的 Map 默认方法，
            // Kotlin/Native 与 commonMain 元数据里都没有（iOS 编译会报 Unresolved reference）。
            val folded = person.name.lowercase()
            if (folded !in names) names[folded] = person
            val number = roomNumberOf(person.name) ?: continue
            numbers.getOrPut(number) { mutableListOf() }.add(person)
        }
        byName = names
        byNumber = numbers
    }

    fun find(roomName: String): ClassroomCapacity? {
        byName[roomName.lowercase()]?.let { return it }
        val number = roomNumberOf(roomName) ?: return null
        return byNumber[number]?.singleOrNull()
    }
}

/** 与 [matchingRoomPeople] 共用同一条房号规则：末尾的数字 + 可选一个字母。 */
internal fun roomNumberOf(value: String): String? =
    Regex("[0-9]+[A-Za-z]?$").find(value.trim())?.value?.lowercase()

/** Supplement official rows only; never create rooms from the third-party response. */
internal fun matchingRoomPeople(roomName: String, people: List<ClassroomCapacity>): ClassroomCapacity? {
    people.firstOrNull { it.name.equals(roomName, ignoreCase = true) }?.let { return it }
    val number = roomNumberOf(roomName) ?: return null
    return people.filter { roomNumberOf(it.name) == number }.singleOrNull()
}
