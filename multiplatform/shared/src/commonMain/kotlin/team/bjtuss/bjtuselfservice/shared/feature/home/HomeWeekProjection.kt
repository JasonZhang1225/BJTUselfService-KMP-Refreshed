package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlinx.datetime.LocalDate
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeAgenda

/**
 * 首页周投影缓存：按「数据代际 + `weekStartDate`」缓存 [team.bjtuss.bjtuselfservice.shared.domain.home.buildHomeAgenda]
 * 加课程合并后的结果。
 *
 * 数据代际由 `remember` 的输入 key 决定——任一周历输入（作业、考试、物理在线、手动作业、
 * 当前时间或周次）变化就换一个新的缓存实例，旧结果不会跨代际复用。
 * 容量只保留当前周与邻周（[HOME_WEEK_PROJECTION_CAPACITY]），
 * 这样 `HorizontalPager` 滑动和常规重组不会反复对全部课程/作业/实验/考试做过滤排序，
 * 也不会因为缓存无限增长占住内存。
 */
internal const val HOME_WEEK_PROJECTION_CAPACITY = 3

internal class HomeWeekProjection(
    private val capacity: Int = HOME_WEEK_PROJECTION_CAPACITY,
    private val build: (LocalDate) -> HomeAgenda,
) {
    // 纯 Kotlin 插入序 LinkedHashMap：命中时移至尾部实现 LRU，避免使用 JVM-only 的三参构造器，确保 iOS Native 可编译。
    private val cache = LinkedHashMap<LocalDate, HomeAgenda>()

    /** 已实际构建过的周数；测试用它断言同一周不会二次计算。 */
    var builds: Int = 0
        private set

    /** 当前缓存的周数；测试用它断言容量封顶。 */
    val size: Int get() = cache.size

    fun agendaFor(weekStartDate: LocalDate): HomeAgenda {
        cache.remove(weekStartDate)?.let { cached ->
            cache[weekStartDate] = cached
            return cached
        }
        val agenda = build(weekStartDate)
        builds += 1
        cache[weekStartDate] = agenda
        while (cache.size > capacity) {
            val eldest = cache.keys.firstOrNull() ?: break
            cache.remove(eldest)
        }
        return agenda
    }
}
