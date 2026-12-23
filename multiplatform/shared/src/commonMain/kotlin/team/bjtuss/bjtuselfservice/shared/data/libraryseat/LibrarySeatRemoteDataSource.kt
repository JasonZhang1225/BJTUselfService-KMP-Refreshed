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
import kotlin.time.Instant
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

/** 自习室座位数据源；会话由外部 Cookie jar 维护，这里不做登录。 */
interface LibrarySeatRemoteDataSource {
    suspend fun fetchDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot

    suspend fun fetchRoomGrid(roomId: Long): LibrarySeatRoomGrid

    suspend fun fetchIndexSummary(): LibrarySeatIndexSummary = LibrarySeatIndexSummary()

    /**
     * 拉取违约与取消规则总览（规则配置、当前周期统计、倒序记录列表）。
     * 默认返回空基线，便于现有 fake 数据源无需修改即可编译。
     */
    suspend fun fetchRuleOverview(now: Instant): LibrarySeatRuleOverview =
        LibrarySeatRuleOverview.empty(now)

    suspend fun submitReservation(
        roomId: Long,
        date: LocalDate,
        startTime: String,
        endTime: String,
        seatNum: String,
    ): LibrarySeatActionResult = LibrarySeatActionResult(false, "当前环境暂不支持预约操作。")

    suspend fun cancelReservation(reserveId: Long): LibrarySeatActionResult =
        LibrarySeatActionResult(false, "当前环境暂不支持取消预约。")

    suspend fun leaveReservation(reserveId: Long): LibrarySeatActionResult =
        LibrarySeatActionResult(false, "当前环境暂不支持暂离操作。")

    suspend fun signBackReservation(reserveId: Long): LibrarySeatActionResult =
        LibrarySeatActionResult(false, "当前环境暂不支持退座操作。")

    suspend fun signInReservation(reservation: LibrarySeatReservation): LibrarySeatActionResult =
        LibrarySeatActionResult(false, "当前环境暂不支持签到操作。")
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

/** 单座属性（来自 `data/apps/seat/room/info` 的 `seatAttributes`）。 */
internal data class RawSeatAttribute(
    val seatNum: String,
    val reservable: Boolean,
    val labelIds: List<Int>,
)

/**
 * `wfw.bjtu.edu.cn` JSON/HTML 协议适配器。
 *
 * - 查询请求保持串行，不并发轰炸学校接口；
 * - **已结束时段**、**尚未到放座时刻（`beforeOpenTimeStamp`）**与**暂停/未开放时段**
 *   直接标记状态并跳过 `getusedseatnums`，既避免展示失真的假空座数，也显著缩短查询耗时；
 * - 所有 JSON/HTML 解析与会话过期判断在 [parseOffMain] 后台调度器执行；
 * - 预约提交严格按官方 `seat_select_third.js` + `submitVerify.min.js` 获取一次性页面 `token` 并计算 `enc`。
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
        val todayIso = clock.now().toLocalDateTime(SchoolTimeZone).date.toString()
        val attributes = runCatching {
            val infoUrl = "${LibrarySeatEndpoints.ROOM_INFO_API}?id=$roomId&toDay=$todayIso&fidEnc=${LibrarySeatEndpoints.FID_ENC}"
            val infoRoot = requestJson(
                url = infoUrl,
                referer = LibrarySeatEndpoints.browserRoomSelectUrl(roomId, todayIso),
            )
            parseOffMain { parseRoomSeatAttributes(infoRoot) }
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            if (error is LibrarySeatException && error.failure.kind == LibrarySeatFailureKind.SESSION_EXPIRED) throw error
            emptyMap()
        }
        return parseOffMain { parseRoomGrid(roomId, root, attributes) } ?: malformed()
    }

    override suspend fun fetchIndexSummary(): LibrarySeatIndexSummary {
        val url = "${LibrarySeatEndpoints.SEAT_INDEX_DATA_API}?fidEnc=${LibrarySeatEndpoints.FID_ENC}"
        val root = requestJson(
            url = url,
            referer = LibrarySeatEndpoints.SEAT_INDEX_URL,
        )
        return parseOffMain { parseIndexSummary(root) } ?: malformed()
    }

    /**
     * 拉取违约/取消规则总览（只读）：
     * 1. 优先复用/拉取一次 `seat/index` 的 `seatConfig`，失败时降级为官方默认配置；
     * 2. 分别按 `type=7`（已取消）与 `type=8`（违约）游标分页拉取记录；
     * 3. 违约记录尽量补拉 `violation` 详情（原因码与违约时间），失败时退回列表字段；
     * 4. 任一分页/详情失败只降级对应标记，会话过期仍向上抛出以触发一次重登重试。
     */
    override suspend fun fetchRuleOverview(now: Instant): LibrarySeatRuleOverview {
        var configDegraded = false
        val config = try {
            fetchIndexSummary().seatConfig ?: LibrarySeatConfig().also { configDegraded = true }
        } catch (error: CancellationException) {
            throw error
        } catch (error: LibrarySeatException) {
            if (error.failure.kind == LibrarySeatFailureKind.SESSION_EXPIRED) throw error
            configDegraded = true
            LibrarySeatConfig()
        } catch (_: Exception) {
            configDegraded = true
            LibrarySeatConfig()
        }

        val cancellationPage = fetchRuleRecords(type = RULE_RECORD_TYPE_CANCELLED)
        val violationPage = fetchRuleRecords(type = RULE_RECORD_TYPE_VIOLATION)

        var detailLookupPaused = false
        var detailRequestCount = 0
        val violationRecords = mutableListOf<LibrarySeatRuleRecord>()
        violationPage.records.forEach { raw ->
            var detail: RawViolationDetail? = null
            if (!detailLookupPaused && detailRequestCount < MAX_VIOLATION_DETAIL_REQUESTS) {
                detailRequestCount += 1
                detail = try {
                    val root = requestJson(
                        url = "${LibrarySeatEndpoints.VIOLATION_DETAIL_API}?reserveId=${raw.id}",
                        referer = LibrarySeatEndpoints.RESERVE_LIST_PAGE_URL,
                        allowBusinessFailure = true,
                    )
                    parseOffMain { parseViolationDetail(root) }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: LibrarySeatException) {
                    if (error.failure.kind == LibrarySeatFailureKind.SESSION_EXPIRED) throw error
                    detailLookupPaused = true
                    null
                } catch (_: Exception) {
                    detailLookupPaused = true
                    null
                }
            }
            violationRecords += raw.toRuleRecord(LibrarySeatRuleRecordKind.VIOLATION, detail)
        }

        val cancellationRecords = cancellationPage.records.map {
            it.toRuleRecord(LibrarySeatRuleRecordKind.CANCELLED)
        }
        val violationDetailsDegraded = violationRecords.any { !it.detailLoaded }
        return computeLibrarySeatRuleOverview(
            config = config,
            records = cancellationRecords + violationRecords,
            nowEpochMillis = now.toEpochMilliseconds(),
            configDegraded = configDegraded,
            cancellationsLoadFailed = cancellationPage.failed,
            violationsLoadFailed = violationPage.failed,
            cancellationsComplete = cancellationPage.complete,
            violationsComplete = violationPage.complete,
            violationDetailsDegraded = violationDetailsDegraded,
        )
    }

    private suspend fun fetchRuleRecords(type: Int): RuleRecordPageResult {
        val collected = mutableListOf<RawReserveRecord>()
        val seenIds = mutableSetOf<Long>()
        var indexId = 0L
        var pages = 0
        while (pages < MAX_RULE_RECORD_PAGES) {
            val url = "${LibrarySeatEndpoints.RESERVE_LIST_API}" +
                "?indexId=$indexId" +
                "&pageSize=$RULE_RECORD_PAGE_SIZE" +
                "&type=$type" +
                "&fidEnc=${LibrarySeatEndpoints.FID_ENC}" +
                "&showQrCode=0"
            val root = try {
                requestJson(
                    url = url,
                    referer = LibrarySeatEndpoints.RESERVE_LIST_PAGE_URL,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: LibrarySeatException) {
                if (error.failure.kind == LibrarySeatFailureKind.SESSION_EXPIRED) throw error
                return RuleRecordPageResult(collected.toList(), complete = false, failed = true)
            } catch (_: Exception) {
                return RuleRecordPageResult(collected.toList(), complete = false, failed = true)
            }
            val page = parseOffMain { parseReserveListPage(root) }
                ?: return RuleRecordPageResult(collected.toList(), complete = false, failed = true)
            page.records.forEach { record -> if (seenIds.add(record.id)) collected += record }
            pages += 1
            if (!page.exitNextPage || page.records.isEmpty()) {
                return RuleRecordPageResult(collected.toList(), complete = true, failed = false)
            }
            val nextIndexId = page.records.last().id
            if (nextIndexId <= 0L || nextIndexId == indexId) {
                // 游标未前进，停止翻页但保留已取得的数据。
                return RuleRecordPageResult(collected.toList(), complete = false, failed = false)
            }
            indexId = nextIndexId
        }
        return RuleRecordPageResult(collected.toList(), complete = false, failed = false)
    }

    override suspend fun submitReservation(
        roomId: Long,
        date: LocalDate,
        startTime: String,
        endTime: String,
        seatNum: String,
    ): LibrarySeatActionResult {
        val dayIso = date.toString()
        val selectUrl = LibrarySeatEndpoints.browserRoomSelectUrl(roomId, dayIso)
        val selectHtml = requestHtml(url = selectUrl, referer = LibrarySeatEndpoints.SEAT_LIST_PAGE_URL)
        val token = parseOffMain { LibrarySeatVerify.extractSelectToken(selectHtml) }
            ?: throw LibrarySeatException(
                LibrarySeatFailure(LibrarySeatFailureKind.MALFORMED_RESPONSE, "未能从选座页获取预约令牌，请稍后重试。"),
            )
        val enc = LibrarySeatVerify.computeSubmitEnc(
            deptIdEnc = LibrarySeatEndpoints.FID_ENC,
            roomId = roomId,
            day = dayIso,
            startTime = startTime,
            endTime = endTime,
            seatNum = seatNum,
            captcha = "",
            token = token,
        )
        val submitUrl = "${LibrarySeatEndpoints.SEAT_SUBMIT_API}" +
            "?deptIdEnc=${LibrarySeatEndpoints.FID_ENC.encodeURLParameter()}" +
            "&roomId=$roomId" +
            "&startTime=${startTime.encodeURLParameter()}" +
            "&endTime=${endTime.encodeURLParameter()}" +
            "&day=${dayIso.encodeURLParameter()}" +
            "&seatNum=${seatNum.encodeURLParameter()}" +
            "&captcha=" +
            "&token=${token.encodeURLParameter()}" +
            "&enc=${enc.encodeURLParameter()}"
        val root = requestJson(
            url = submitUrl,
            referer = selectUrl,
            allowBusinessFailure = true,
            retryable = false,
        )
        return parseActionResult(root, defaultSuccess = "已成功预约 ${seatNum} 号座位。", defaultFailure = "预约未成功，请稍后重试。")
    }

    override suspend fun cancelReservation(reserveId: Long): LibrarySeatActionResult {
        val url = "${LibrarySeatEndpoints.SEAT_CANCEL_API}?id=$reserveId"
        val root = requestJson(
            url = url,
            referer = LibrarySeatEndpoints.SEAT_INDEX_URL,
            allowBusinessFailure = true,
            retryable = false,
        )
        return parseActionResult(root, defaultSuccess = "已取消预约。", defaultFailure = "取消预约失败，请稍后重试。")
    }

    override suspend fun leaveReservation(reserveId: Long): LibrarySeatActionResult {
        val url = "${LibrarySeatEndpoints.SEAT_LEAVE_API}?id=$reserveId"
        val root = requestJson(
            url = url,
            referer = LibrarySeatEndpoints.SEAT_INDEX_URL,
            allowBusinessFailure = true,
            retryable = false,
        )
        return parseActionResult(root, defaultSuccess = "已操作暂离，请在规定时间内返回落座。", defaultFailure = "暂离操作失败，请稍后重试。")
    }

    override suspend fun signBackReservation(reserveId: Long): LibrarySeatActionResult {
        val url = "${LibrarySeatEndpoints.SEAT_SIGN_BACK_API}?id=$reserveId"
        val root = requestJson(
            url = url,
            referer = LibrarySeatEndpoints.SEAT_INDEX_URL,
            allowBusinessFailure = true,
            retryable = false,
        )
        return parseActionResult(root, defaultSuccess = "已成功退座。", defaultFailure = "退座失败，请稍后重试。")
    }

    override suspend fun signInReservation(reservation: LibrarySeatReservation): LibrarySeatActionResult {
        val checkUrl = "${LibrarySeatEndpoints.SEAT_CHECK_EXIST_API}" +
            "?seatNum=${reservation.seatNum.encodeURLParameter()}&roomId=${reservation.roomId}"
        val checkRoot = requestJson(
            url = checkUrl,
            referer = LibrarySeatEndpoints.SEAT_INDEX_URL,
            allowBusinessFailure = true,
        )
        if (checkRoot.booleanOrNull("success") == false) {
            return parseActionResult(checkRoot, defaultSuccess = "", defaultFailure = "当前无法签到。")
        }
        val existCount = (checkRoot["data"] as? JsonObject)?.intOrNull("existCount") ?: 0
        if (existCount > 0) {
            return LibrarySeatActionResult(false, "您存在未签退座位，不可再次签到。")
        }

        if (reservation.isPosition == 8 && reservation.deptId == LibrarySeatEndpoints.BJTU_DEPT_ID && reservation.uid > 0L) {
            val inRoomRoot = requestJson(
                url = LibrarySeatEndpoints.SEAT_IN_ROOM_API,
                referer = LibrarySeatEndpoints.SEAT_INDEX_URL,
                method = SchoolHttpMethod.POST,
                formFields = mapOf(
                    "deptId" to reservation.deptId.toString(),
                    "uid" to reservation.uid.toString(),
                ),
                allowBusinessFailure = true,
                retryable = false,
            )
            if (inRoomRoot.booleanOrNull("success") == false) {
                return parseActionResult(
                    inRoomRoot,
                    defaultSuccess = "",
                    defaultFailure = "当前未检测到入馆记录，请先刷门禁入馆后再签到。",
                )
            }
        }

        val signUrl = "${LibrarySeatEndpoints.SEAT_SIGN_API}?id=${reservation.id}"
        val signRoot = requestJson(
            url = signUrl,
            referer = LibrarySeatEndpoints.SEAT_INDEX_URL,
            allowBusinessFailure = true,
            retryable = false,
        )
        return parseActionResult(signRoot, defaultSuccess = "签到成功。", defaultFailure = "签到失败，请稍后重试。")
    }

    private suspend fun requestHtml(url: String, referer: String): String {
        val response = executeWithoutRedirects(
            SchoolHttpRequest(
                method = SchoolHttpMethod.GET,
                url = url,
                headers = mapOf(
                    "Referer" to referer,
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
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
        val (expired, body) = parseOffMain {
            val text = response.bodyText()
            val looksExpired = response.looksLikeSessionExpired() || looksLikeSeatAuthHtml(text)
            looksExpired to text
        }
        if (expired) sessionExpired()
        return body
    }

    private suspend fun requestJson(
        url: String,
        referer: String,
        method: SchoolHttpMethod = SchoolHttpMethod.GET,
        formFields: Map<String, String> = emptyMap(),
        allowBusinessFailure: Boolean = false,
        retryable: Boolean = true,
    ): JsonObject {
        val response = executeWithoutRedirects(
            SchoolHttpRequest(
                method = method,
                url = url,
                headers = mapOf(
                    "Referer" to referer,
                    "X-Requested-With" to "XMLHttpRequest",
                    "Accept" to "application/json, text/javascript, */*; q=0.01",
                ),
                formFields = formFields,
                retryable = retryable,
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
            if (isSessionExpiredBusinessMessage(msg)) {
                sessionExpired()
            }
            if (!allowBusinessFailure) {
                throw LibrarySeatException(LibrarySeatFailure(LibrarySeatFailureKind.SERVER, msg.takeIf { it.isNotBlank() }))
            }
        }
        return root
    }

    private fun parseActionResult(
        root: JsonObject,
        defaultSuccess: String,
        defaultFailure: String,
    ): LibrarySeatActionResult {
        val success = root.booleanOrNull("success") == true
        val msg = root.stringOrNull("msg").orEmpty()
            .ifBlank { root.stringOrNull("message").orEmpty() }
            .trim()
        return if (success) {
            LibrarySeatActionResult(true, msg.ifBlank { defaultSuccess })
        } else {
            LibrarySeatActionResult(false, msg.ifBlank { defaultFailure })
        }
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

/** `reservelist` 的 `type` 过滤值：已取消 / 违约。 */
private const val RULE_RECORD_TYPE_CANCELLED = 7
private const val RULE_RECORD_TYPE_VIOLATION = 8

/** 官方默认 `pageSize=10`，实测 50/100 均可；取 50 平衡请求次数与单页体积。 */
private const val RULE_RECORD_PAGE_SIZE = 50

/** 分页保护：最多 40 页（约 2000 条），避免异常游标导致无限请求。 */
private const val MAX_RULE_RECORD_PAGES = 40

/** 违约详情补拉保护：最多 50 条，超出时其余记录使用列表字段兜底并标记详情降级。 */
private const val MAX_VIOLATION_DETAIL_REQUESTS = 50

private data class RuleRecordPageResult(
    val records: List<RawReserveRecord>,
    val complete: Boolean,
    val failed: Boolean,
)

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

/**
 * `success=false` 的业务文案是否明确指向会话失效。
 *
 * 「操作超时，请重试」这类普通业务失败不能当成登录过期：否则会触发 ensureSession 并让
 * retryOnSessionExpired 重放整个写操作（预约/取消额度会被重复消耗）。只认明确的
 * 登录/会话失效措辞（状态码 401/403 与登录页跳转仍由上面的分支负责）。
 */
internal fun isSessionExpiredBusinessMessage(message: String): Boolean {
    val text = message.trim()
    if (text.isEmpty()) return false
    return listOf(
        "请重新登录",
        "请登录",
        "未登录",
        "登录失效",
        "登录过期",
        "登录超时",
        "会话失效",
        "会话结束",
        "会话过期",
        "未授权",
        "session expired",
        "session timeout",
        "not logged in",
    ).any { text.contains(it, ignoreCase = true) }
}

internal fun looksLikeSeatAuthHtml(body: String): Boolean {
    val trimmed = body.trimStart()
    if (!trimmed.startsWith("<")) return false
    // 正常选座页的内联脚本会声明 `passportLoginUrl = 'https://opac.bjtu.edu.cn/OAuth2/bjtu/cas/init...'`
    // 作为登录入口配置，不能仅凭出现认证域名就判为登录页；能提取到一次性选座 token 说明已是已登录座位页。
    if (LibrarySeatVerify.extractSelectToken(body) != null) return false
    return trimmed.contains("OAuth2/bjtu/cas", ignoreCase = true) ||
        trimmed.contains("sso.bjtu.edu.cn", ignoreCase = true) ||
        trimmed.contains("loginForm", ignoreCase = true)
}

internal fun parseIndexSummary(root: JsonObject): LibrarySeatIndexSummary? {
    val data = root["data"] as? JsonObject ?: return null
    val configObj = data["seatConfig"] as? JsonObject
    val config = configObj?.let { cfg ->
        LibrarySeatConfig(
            deptId = cfg.longOrNull("deptId") ?: LibrarySeatEndpoints.BJTU_DEPT_ID,
            isPosition = cfg.intOrNull("isPosition") ?: 8,
            signDurationMinutes = cfg.intOrNull("signDuration") ?: 20,
            leaveDurationMinutes = cfg.intOrNull("leaveDuration") ?: 30,
            mealLeaveDurationMinutes = cfg.intOrNull("mealLeaveDuration") ?: 120,
            maxCancelPerDay = cfg.intOrNull("maxCancelPerDay") ?: 3,
            maxCancelPerWeek = cfg.intOrNull("maxCancelPerWeek") ?: 10,
            securityVerifyEnabled = cfg.intOrNull("securityVerify") == 1,
            renewalEnabled = cfg.intOrNull("renewal") != 0,
            reserveBeforeDay = cfg.intOrNull("reserveBeforeDay") ?: 1,
            reserveBeforeTime = cfg.string("reserveBeforeTime").ifBlank { "20:00" },
            violationType = cfg.intOrNull("violationType") ?: 1,
            violateTimes = cfg.intOrNull("violateTimes") ?: 3,
            violationLimitDay = cfg.intOrNull("violationLimitDay") ?: 14,
            violationLimitDuration = cfg.intOrNull("violationLimitDuration") ?: 7,
            openAutoRemoveBlackList = cfg.intOrNull("openAutoRemoveBlackList") == 1,
        )
    }
    val reservesArray = data["curReserves"] as? JsonArray ?: JsonArray(emptyList())
    val reserves = reservesArray.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val id = obj.longOrNull("id") ?: return@mapNotNull null
        val roomId = obj.longOrNull("roomId") ?: 0L
        val seatNum = obj.string("seatNum").trim()
        if (seatNum.isBlank()) return@mapNotNull null
        val roomName = listOf(
            obj.string("firstLevelName"),
            obj.string("secondLevelName"),
            obj.string("thirdLevelName"),
        ).map(String::trim).filter(String::isNotBlank).joinToString("-")
            .ifBlank { "自习室 #$roomId" }
        val status = when (obj.intOrNull("status")) {
            0 -> LibrarySeatReservationStatus.WAIT_CHECK_IN
            1 -> LibrarySeatReservationStatus.IN_USE
            3 -> LibrarySeatReservationStatus.AWAY
            5 -> LibrarySeatReservationStatus.SUPERVISED
            else -> LibrarySeatReservationStatus.OTHER
        }
        LibrarySeatReservation(
            id = id,
            roomId = roomId,
            roomName = roomName,
            seatNum = seatNum,
            today = obj.string("today").trim(),
            startTimeEpochMillis = obj.longOrNull("startTime") ?: 0L,
            endTimeEpochMillis = obj.longOrNull("endTime") ?: 0L,
            expireTimeEpochMillis = obj.longOrNull("expireTime") ?: 0L,
            durationHours = obj.string("duration").trim(),
            status = status,
            isPosition = obj.intOrNull("isPosition") ?: (config?.isPosition ?: 8),
            uid = obj.longOrNull("uid") ?: 0L,
            deptId = obj.longOrNull("deptId") ?: (config?.deptId ?: LibrarySeatEndpoints.BJTU_DEPT_ID),
            signDurationMinutes = obj.intOrNull("signDuration") ?: (config?.signDurationMinutes ?: 20),
            reserveMode = obj.intOrNull("reserveMode") ?: 0,
        )
    }.sortedBy { it.startTimeEpochMillis }
    return LibrarySeatIndexSummary(
        currentReservations = reserves,
        seatConfig = config,
    )
}

internal fun parseRoomSeatAttributes(root: JsonObject): Map<String, RawSeatAttribute> {
    val data = root["data"] as? JsonObject ?: return emptyMap()
    val attrs = data["seatAttributes"] as? JsonArray ?: return emptyMap()
    val result = linkedMapOf<String, RawSeatAttribute>()
    attrs.forEach { item ->
        val obj = item as? JsonObject ?: return@forEach
        val seatNum = obj.string("seatNum").trim()
        if (seatNum.isBlank()) return@forEach
        val reservable = obj.intOrNull("isReserve") != 0
        val labels = (obj["labelIds"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.toIntOrNull() }
            .orEmpty()
        result[seatNum] = RawSeatAttribute(seatNum = seatNum, reservable = reservable, labelIds = labels)
    }
    return result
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
        room.slots.forEach { slot -> merged.getOrPut(slot.key) { slot } }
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
        seatStatusByNum = statusBySeat.toMap(),
    )
}

internal fun parseRoomGridSeatNums(root: JsonObject): List<String>? =
    parseRoomGrid(roomId = 0L, root = root)?.seatNums

internal fun parseRoomGrid(
    roomId: Long,
    root: JsonObject,
    attributes: Map<String, RawSeatAttribute> = emptyMap(),
): LibrarySeatRoomGrid? {
    val data = root["data"] as? JsonObject ?: return null
    val seatDatas = data["seatDatas"] as? JsonArray ?: return LibrarySeatRoomGrid(roomId, emptyList())
    val points = seatDatas.mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val seatNum = obj.string("seatNum").trim()
        if (seatNum.isBlank()) return@mapNotNull null
        val attr = attributes[seatNum]
        val reservable = obj.intOrNull("isReserve") != 0 && (attr?.reservable != false)
        val x = obj.intOrNull("x") ?: 0
        val y = obj.intOrNull("y") ?: 0
        LibrarySeatGridPoint(
            seatNum = seatNum,
            x = x,
            y = y,
            reservable = reservable,
            labelIds = attr?.labelIds.orEmpty(),
        )
    }.distinctBy { it.seatNum }
        .sortedWith(compareBy<LibrarySeatGridPoint>({ it.seatNum.toIntOrNull() ?: Int.MAX_VALUE }, { it.seatNum }))

    val otherDatas = data["otherDatas"] as? JsonObject
    val rawElements = otherDatas?.stringOrNull("config")
        ?.takeIf { it.isNotBlank() }
        ?.let { cfg -> runCatching { seatJson.parseToJsonElement(cfg) as? JsonArray }.getOrNull() }
    val elements = rawElements?.mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val x = obj.intOrNull("x") ?: return@mapNotNull null
        val y = obj.intOrNull("y") ?: return@mapNotNull null
        val type = when (obj.intOrNull("type")) {
            5 -> LibrarySeatMapElementType.DESK
            6 -> LibrarySeatMapElementType.DOOR
            7 -> LibrarySeatMapElementType.COLUMN
            8 -> LibrarySeatMapElementType.WINDOW
            9 -> LibrarySeatMapElementType.SHELF
            10 -> LibrarySeatMapElementType.ELEVATOR
            11 -> LibrarySeatMapElementType.TOILET
            else -> LibrarySeatMapElementType.OTHER
        }
        LibrarySeatMapElement(
            x = x,
            y = y,
            type = type,
            label = obj.string("label").trim(),
        )
    }.orEmpty()

    val maxSeatX = points.maxOfOrNull { it.x } ?: 0
    val maxSeatY = points.maxOfOrNull { it.y } ?: 0
    val gridWidth = (otherDatas?.intOrNull("x") ?: maxSeatX).coerceAtLeast(maxSeatX)
    val gridHeight = (otherDatas?.intOrNull("y") ?: maxSeatY).coerceAtLeast(maxSeatY)
    val reservableNums = points.filter { it.reservable }.map { it.seatNum }

    return LibrarySeatRoomGrid(
        roomId = roomId,
        seatNums = reservableNums,
        gridWidth = gridWidth,
        gridHeight = gridHeight,
        seats = points,
        elements = elements,
    )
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
