package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import io.ktor.http.Url
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.time.Clock
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpMethod
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpResponse
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.looksLikeSessionExpired
import team.bjtuss.bjtuselfservice.shared.network.parseOffMain

private val seatJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

/** 图书馆座位只读数据源；会话由外部 Cookie jar 维护，这里不做登录。 */
interface LibrarySeatRemoteDataSource {
    suspend fun fetchDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot

    suspend fun fetchRoomGrid(roomId: Long): LibrarySeatRoomGrid
}

/** 暂停预约区间（北京时间毫秒）。 */
internal data class SeatPauseWindow(
    val startEpochMillis: Long,
    val endEpochMillis: Long,
)

/** 房间原始定义（来自 `data/apps/seat/room/list`）。 */
internal data class RawSeatRoom(
    val id: Long,
    val name: String,
    val capacity: Int,
    val curUsedCount: Int,
    val startSeatNum: Int,
    val reserveBeforeDay: Int,
    val beforeOpenEpochMillis: Long?,
    val isClosedToday: Boolean,
    val pauseWindows: List<SeatPauseWindow>,
    val slots: List<LibrarySeatTimeSlot>,
)

/**
 * `wfw.bjtu.edu.cn` 只读 JSON 适配器。
 *
 * - 网络请求保持串行，不并发轰炸学校接口；
 * - **已结束时段**、**尚未到放座时刻（`beforeOpenTimeStamp`）**与**暂停/未开放时段**
 *   直接标记状态并跳过 `getusedseatnums`，既避免展示失真的假空座数，也显著缩短查询耗时；
 * - 所有 JSON 解析与会话过期判断在 [parseOffMain] 后台调度器执行。
 */
class SchoolLibrarySeatRemoteDataSource(
    private val transport: SchoolHttpTransport,
    private val clock: Clock = Clock.System,
) : LibrarySeatRemoteDataSource {

    override suspend fun fetchDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot {
        val dayIso = date.toString()
        val roomListUrl = "${LibrarySeatEndpoints.ROOM_LIST_API}?cpage=1&pageSize=100&day=$dayIso&deptIdEnc="
        val roomRoot = requestJson(
            url = roomListUrl,
            referer = LibrarySeatEndpoints.SEAT_LIST_PAGE_URL,
        )
        val rawRooms = parseOffMain { parseRoomList(roomRoot, date.dayOfWeek.isoDayNumber) }
            ?: malformed()

        val nowInstant = clock.now()
        val nowEpochMillis = nowInstant.toEpochMilliseconds()
        val nowSchool = nowInstant.toLocalDateTime(SchoolTimeZone)

        val allSlots = collectOrderedSlots(rawRooms)
        val rooms = rawRooms.map { room ->
            val roomSlots = if (room.isClosedToday) allSlots else room.slots.ifEmpty { allSlots }
            val stats = roomSlots.map { slot ->
                val availability = resolveSlotAvailability(
                    date = date,
                    slot = slot,
                    room = room,
                    nowSchool = nowSchool,
                    nowEpochMillis = nowEpochMillis,
                )
                if (availability != LibrarySeatSlotAvailability.OPEN) {
                    LibrarySeatSlotStats(
                        slot = slot,
                        capacity = room.capacity,
                        availability = availability,
                    )
                } else {
                    val usedUrl = "${LibrarySeatEndpoints.USED_SEAT_NUMS_API}" +
                        "?roomId=${room.id}" +
                        "&startTime=${slot.startTime.encodeURLParameter()}" +
                        "&endTime=${slot.endTime.encodeURLParameter()}" +
                        "&day=$dayIso"
                    val usedRoot = requestJson(
                        url = usedUrl,
                        referer = LibrarySeatEndpoints.browserRoomSelectUrl(room.id, dayIso),
                    )
                    parseOffMain { parseSlotStats(usedRoot, slot, room.capacity) } ?: malformed()
                }
            }
            LibrarySeatRoomOverview(
                id = room.id,
                name = room.name,
                capacity = room.capacity,
                curUsedCount = room.curUsedCount,
                startSeatNum = room.startSeatNum,
                reserveBeforeDay = room.reserveBeforeDay,
                beforeOpenEpochMillis = room.beforeOpenEpochMillis,
                isClosedToday = room.isClosedToday,
                slotStats = stats,
            )
        }
        val maxAdvanceDays = rawRooms.maxOfOrNull { it.reserveBeforeDay } ?: 1
        val earliestOpenAt = rawRooms
            .mapNotNull { it.beforeOpenEpochMillis }
            .filter { it > nowEpochMillis }
            .minOrNull()
        return LibrarySeatDaySnapshot(
            date = date,
            slots = allSlots,
            rooms = rooms,
            maxAdvanceDays = maxAdvanceDays.coerceAtLeast(0),
            fetchedAtEpochSeconds = nowInstant.epochSeconds,
            openAtEpochMillis = earliestOpenAt,
        )
    }

    override suspend fun fetchRoomGrid(roomId: Long): LibrarySeatRoomGrid {
        val url = "${LibrarySeatEndpoints.SEAT_GRID_API}?roomId=$roomId"
        val root = requestJson(
            url = url,
            referer = LibrarySeatEndpoints.SEAT_LIST_PAGE_URL,
        )
        val seatNums = parseOffMain { parseRoomGridSeatNums(root) } ?: malformed()
        return LibrarySeatRoomGrid(roomId = roomId, seatNums = seatNums)
    }

    private suspend fun requestJson(url: String, referer: String): JsonObject {
        val response = executeWithoutRedirects(
            SchoolHttpRequest(
                method = SchoolHttpMethod.GET,
                url = url,
                headers = mapOf(
                    "Referer" to referer,
                    "X-Requested-With" to "XMLHttpRequest",
                    "Accept" to "application/json, text/javascript, */*; q=0.01",
                ),
            ),
        )
        if (response.statusCode == 401 || response.statusCode == 403) sessionExpired()
        if (response.statusCode in 300..399) {
            val location = response.header("Location").orEmpty()
            if (isAuthRedirectLocation(location)) sessionExpired()
            throw LibrarySeatException(LibrarySeatFailure(LibrarySeatFailureKind.NETWORK))
        }
        if (response.statusCode !in 200..299) {
            throw LibrarySeatException(LibrarySeatFailure(LibrarySeatFailureKind.NETWORK))
        }
        val (expired, parsed) = parseOffMain {
            val body = response.bodyText()
            val looksExpired = response.looksLikeSessionExpired() || looksLikeSeatAuthHtml(body)
            val element = if (looksExpired) {
                null
            } else {
                runCatching { seatJson.parseToJsonElement(body) }.getOrNull()
            }
            looksExpired to element
        }
        if (expired) sessionExpired()
        val root = parsed as? JsonObject ?: malformed()
        val success = root.booleanOrNull("success")
        if (success == false) {
            val msg = root.stringOrNull("msg").orEmpty().ifBlank { root.stringOrNull("message").orEmpty() }
            if (msg.contains("登录") || msg.contains("会话") || msg.contains("超时") || msg.contains("未授权")) {
                sessionExpired()
            }
            throw LibrarySeatException(LibrarySeatFailure(LibrarySeatFailureKind.SERVER, msg.takeIf { it.isNotBlank() }))
        }
        return root
    }

    private suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse = try {
        transport.executeWithoutRedirects(request)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        throw LibrarySeatException(LibrarySeatFailure(LibrarySeatFailureKind.NETWORK), error)
    }

    private fun malformed(): Nothing =
        throw LibrarySeatException(LibrarySeatFailure(LibrarySeatFailureKind.MALFORMED_RESPONSE))

    private fun sessionExpired(): Nothing =
        throw LibrarySeatException(LibrarySeatFailure(LibrarySeatFailureKind.SESSION_EXPIRED))
}

/**
 * 判断某个房间在某个日期的某个时段当前是否处于开放可查态。
 *
 * 判定顺序与学校官方前端 `seat_select_third.js` 保持一致：
 * 1. 当日整馆/该房间关闭或命中暂停区间 → [LibrarySeatSlotAvailability.CLOSED]
 * 2. 尚未到达预约放座时间戳（`beforeOpenTimeStamp`，如前一日 20:00）→ [LibrarySeatSlotAvailability.NOT_OPEN_YET]
 * 3. 已超过该时段结束时间 `endTime`（北交大允许预约已开始的当前时段，过了 `endTime` 才过期）→ [LibrarySeatSlotAvailability.ENDED]
 * 4. 其余 → [LibrarySeatSlotAvailability.OPEN]
 */
internal fun resolveSlotAvailability(
    date: LocalDate,
    slot: LibrarySeatTimeSlot,
    room: RawSeatRoom,
    nowSchool: LocalDateTime,
    nowEpochMillis: Long,
): LibrarySeatSlotAvailability {
    if (room.isClosedToday) return LibrarySeatSlotAvailability.CLOSED
    if (room.slots.isNotEmpty() && room.slots.none { it.key == slot.key }) {
        return LibrarySeatSlotAvailability.CLOSED
    }
    if (isSlotPaused(date, slot, room.pauseWindows)) {
        return LibrarySeatSlotAvailability.CLOSED
    }
    val openAt = room.beforeOpenEpochMillis
    if (openAt != null && openAt > 0L && nowEpochMillis < openAt) {
        return LibrarySeatSlotAvailability.NOT_OPEN_YET
    }
    if (date < nowSchool.date) {
        return LibrarySeatSlotAvailability.ENDED
    }
    if (date == nowSchool.date) {
        val nowMinutes = nowSchool.hour * 60 + nowSchool.minute
        val endMinutes = slot.endMinutes
        if (endMinutes != null && nowMinutes >= endMinutes) {
            return LibrarySeatSlotAvailability.ENDED
        }
    }
    return LibrarySeatSlotAvailability.OPEN
}

private fun isSlotPaused(
    date: LocalDate,
    slot: LibrarySeatTimeSlot,
    pauseWindows: List<SeatPauseWindow>,
): Boolean {
    if (pauseWindows.isEmpty()) return false
    val startMin = slot.startMinutes ?: return false
    val endMin = slot.endMinutes ?: return false
    val slotStartMs = LocalDateTime(date, kotlinx.datetime.LocalTime(startMin / 60, startMin % 60))
        .toInstant(SchoolTimeZone).toEpochMilliseconds()
    val slotEndMs = LocalDateTime(date, kotlinx.datetime.LocalTime(endMin / 60, endMin % 60))
        .toInstant(SchoolTimeZone).toEpochMilliseconds()
    return pauseWindows.any { pause ->
        !(slotEndMs <= pause.startEpochMillis || slotStartMs >= pause.endEpochMillis)
    }
}

internal fun isAuthRedirectLocation(location: String): Boolean {
    if (location.isBlank()) return false
    val lower = location.lowercase()
    if ("opac.bjtu.edu.cn/oauth2" in lower || "sso.bjtu.edu.cn" in lower || "/cas/init" in lower || "/login" in lower) {
        return true
    }
    val host = runCatching { Url(location).host.lowercase() }.getOrNull()
    return host == "opac.bjtu.edu.cn" || host == "sso.bjtu.edu.cn"
}

internal fun looksLikeSeatAuthHtml(body: String): Boolean {
    val trimmed = body.trimStart()
    if (!trimmed.startsWith("<")) return false
    return trimmed.contains("OAuth2/bjtu/cas", ignoreCase = true) ||
        trimmed.contains("sso.bjtu.edu.cn", ignoreCase = true) ||
        trimmed.contains("loginForm", ignoreCase = true)
}

internal fun parseRoomList(root: JsonObject, isoDayOfWeek: Int): List<RawSeatRoom>? {
    val data = root["data"] as? JsonObject ?: return null
    val list = data["seatRoomList"] as? JsonArray ?: return null
    return list.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val id = obj.longOrNull("id") ?: return@mapNotNull null
        val name = listOf(
            obj.string("firstLevelName"),
            obj.string("secondLevelName"),
            obj.string("thirdLevelName"),
        ).map(String::trim).filter(String::isNotBlank).joinToString("-")
            .ifBlank { "自习室 #$id" }
        val capacity = obj.int("capacity").coerceAtLeast(0)
        val curUsed = obj.int("curUsedCount").coerceAtLeast(0)
        val startSeatNum = obj.intOrNull("startSeatNum") ?: 1
        val reserveBeforeDay = obj.intOrNull("reserveBeforeDay") ?: 1
        val beforeOpen = obj.longOrNull("beforeOpenTimeStamp")?.takeIf { it > 0L }
        // 超星座位系统中 isOpen == 1 代表「当日未开放」。
        val explicitClosed = obj.intOrNull("isOpen") == 1
        val intervalMap = obj["intervalMap"] as? JsonObject
        val slots = parseIntervalMapForDay(intervalMap, isoDayOfWeek)
        val pauseWindows = parsePauseWindows(obj["seatPauseDate"] as? JsonObject)
        val isClosed = explicitClosed || (intervalMap != null && intervalMap.isNotEmpty() && slots.isEmpty())
        RawSeatRoom(
            id = id,
            name = name,
            capacity = capacity,
            curUsedCount = curUsed,
            startSeatNum = startSeatNum,
            reserveBeforeDay = reserveBeforeDay,
            beforeOpenEpochMillis = beforeOpen,
            isClosedToday = isClosed,
            pauseWindows = pauseWindows,
            slots = slots,
        )
    }
}

internal fun parseIntervalMapForDay(intervalMap: JsonObject?, isoDayOfWeek: Int): List<LibrarySeatTimeSlot> {
    if (intervalMap == null) return emptyList()
    val dayKey = isoDayOfWeek.toString()
    val rawSlots = intervalMap[dayKey] as? JsonArray ?: return emptyList()
    return rawSlots.mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val start = obj.string("startTime").trim()
        val end = obj.string("endTime").trim()
        if (start.isBlank() || end.isBlank()) null else LibrarySeatTimeSlot(startTime = start, endTime = end)
    }.distinctBy { it.key }.sortedBy { it.startMinutes ?: Int.MAX_VALUE }
}

private fun parsePauseWindows(seatPauseDate: JsonObject?): List<SeatPauseWindow> {
    val dateJson = seatPauseDate?.stringOrNull("dateJson")?.takeIf { it.isNotBlank() } ?: return emptyList()
    val arr = runCatching { seatJson.parseToJsonElement(dateJson) as? JsonArray }.getOrNull() ?: return emptyList()
    return arr.mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val start = parsePauseDateMillis(obj.string("startDate")) ?: return@mapNotNull null
        val end = parsePauseDateMillis(obj.string("endDate")) ?: return@mapNotNull null
        SeatPauseWindow(start, end)
    }
}

private fun parsePauseDateMillis(raw: String): Long? {
    val clean = raw.trim()
    if (clean.isEmpty()) return null
    clean.toLongOrNull()?.let { return it }
    val iso = clean.replace(' ', 'T')
    return runCatching {
        LocalDateTime.parse(iso).toInstant(SchoolTimeZone).toEpochMilliseconds()
    }.getOrNull()
}

internal fun collectOrderedSlots(rooms: List<RawSeatRoom>): List<LibrarySeatTimeSlot> {
    val merged = linkedMapOf<String, LibrarySeatTimeSlot>()
    rooms.forEach { room ->
        room.slots.forEach { slot -> merged.putIfAbsent(slot.key, slot) }
    }
    if (merged.isEmpty()) {
        return DEFAULT_BJTU_SEAT_SLOTS
    }
    return merged.values.sortedBy { it.startMinutes ?: Int.MAX_VALUE }
}

/**
 * 解析 `data/apps/seat/getusedseatnums` 并按座位号去重统计。
 *
 * 同一座位若在跨时段衔接时返回多条记录，按占用强度保留最高状态：
 * `使用中(1) / 暂离(3) / 监督(5) > 其他占用 > 待签到(0)`，保证各状态计数与容量严格自洽。
 */
internal fun parseSlotStats(
    root: JsonObject,
    slot: LibrarySeatTimeSlot,
    capacity: Int,
): LibrarySeatSlotStats? {
    val data = root["data"] as? JsonObject ?: return null
    val reserves = data["seatReserves"] as? JsonArray ?: JsonArray(emptyList())
    val statusBySeat = linkedMapOf<String, Int>()
    reserves.forEach { item ->
        val obj = item as? JsonObject ?: return@forEach
        val seatNum = obj.string("seatNum").trim()
        if (seatNum.isBlank()) return@forEach
        val status = obj.intOrNull("status") ?: -1
        val existing = statusBySeat[seatNum]
        if (existing == null || seatStatusPriority(status) > seatStatusPriority(existing)) {
            statusBySeat[seatNum] = status
        }
    }

    var waitCheckIn = 0
    var checkedIn = 0
    var away = 0
    var supervised = 0
    var other = 0
    val waitCheckInNums = linkedSetOf<String>()

    statusBySeat.forEach { (seatNum, status) ->
        when (status) {
            0 -> {
                waitCheckIn += 1
                waitCheckInNums.add(seatNum)
            }
            1 -> checkedIn += 1
            3 -> away += 1
            5 -> supervised += 1
            else -> other += 1
        }
    }
    val safeCapacity = capacity.coerceAtLeast(0)
    val available = (safeCapacity - statusBySeat.size).coerceAtLeast(0)
    return LibrarySeatSlotStats(
        slot = slot,
        capacity = safeCapacity,
        availability = LibrarySeatSlotAvailability.OPEN,
        availableCount = available,
        waitCheckInCount = waitCheckIn,
        checkedInCount = checkedIn,
        awayCount = away,
        supervisedCount = supervised,
        otherOccupiedCount = other,
        occupiedSeatNums = statusBySeat.keys.toSet(),
        waitCheckInSeatNums = waitCheckInNums,
    )
}

internal fun parseRoomGridSeatNums(root: JsonObject): List<String>? {
    val data = root["data"] as? JsonObject ?: return null
    val seatDatas = data["seatDatas"] as? JsonArray ?: return emptyList()
    return seatDatas.mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        if (obj.intOrNull("isReserve") == 0) return@mapNotNull null
        obj.string("seatNum").trim().takeIf { it.isNotBlank() }
    }.distinct().sortedWith(compareBy<String>({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it }))
}

private fun seatStatusPriority(status: Int): Int = when (status) {
    1 -> 5
    3 -> 4
    5 -> 3
    0 -> 1
    else -> 2
}

internal val DEFAULT_BJTU_SEAT_SLOTS = listOf(
    LibrarySeatTimeSlot("08:00", "14:00"),
    LibrarySeatTimeSlot("14:00", "18:00"),
    LibrarySeatTimeSlot("18:00", "23:55"),
)

private fun JsonObject.stringOrNull(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.string(key: String): String = stringOrNull(key).orEmpty()

private fun JsonObject.intOrNull(key: String): Int? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

private fun JsonObject.int(key: String): Int = intOrNull(key) ?: 0

private fun JsonObject.longOrNull(key: String): Long? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

private fun JsonObject.booleanOrNull(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase()?.toBooleanStrictOrNull()
