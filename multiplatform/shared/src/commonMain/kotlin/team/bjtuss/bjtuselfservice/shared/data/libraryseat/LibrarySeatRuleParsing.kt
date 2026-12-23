package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** `data/apps/seat/reservelist` 单条原始记录（字段名与学校接口一致）。 */
internal data class RawReserveRecord(
    val id: Long,
    val roomId: Long,
    val roomName: String,
    val seatNum: String,
    val today: String,
    val startTime: Long,
    val endTime: Long,
    val expireTime: Long,
    val insertTime: Long,
    val updateTime: Long,
    val sortTime: Long,
    val status: Int?,
    val type: Int?,
)

/** 单页预约记录及官方游标分页信息。 */
internal data class RawReserveListPage(
    val records: List<RawReserveRecord>,
    val exitNextPage: Boolean,
    val showQrCode: Int?,
)

/**
 * `data/apps/seat/violation` 的违约详情。
 *
 * - [violationType]：`viLog.type`（0/1/3/5）；
 * - [occurredAtEpochMillis]：`viLog.inserttime`，实测为违约生成时间，页面同时显示为
 *   「应签到 / 应退座 / 应返回 / 应落座时间」；
 * - [supervisionStartEpochMillis]：`reLog.inserttime`，仅暂离/被监督类违约有值。
 */
internal data class RawViolationDetail(
    val violationType: Int?,
    val occurredAtEpochMillis: Long?,
    val supervisionStartEpochMillis: Long?,
)

/**
 * 解析预约记录列表响应。缺少 `data` 或 `reserveList` 视为结构异常（返回 null）；
 * 单条记录缺少 `id` 或座位号为空时跳过，其余未知/缺失字段尽量按 0 / null 容错。
 */
internal fun parseReserveListPage(root: JsonObject): RawReserveListPage? {
    val data = root["data"] as? JsonObject ?: return null
    val list = data["reserveList"] as? JsonArray ?: return null
    val records = list.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val id = obj.longOrNull("id") ?: return@mapNotNull null
        val seatNum = obj.string("seatNum").trim()
        if (seatNum.isBlank()) return@mapNotNull null
        val roomId = obj.longOrNull("roomId") ?: 0L
        val roomName = listOf(
            obj.string("firstLevelName"),
            obj.string("secondLevelName"),
            obj.string("thirdLevelName"),
        ).map(String::trim).filter(String::isNotBlank).joinToString("-")
            .ifBlank { "自习室 #$roomId" }
        RawReserveRecord(
            id = id,
            roomId = roomId,
            roomName = roomName,
            seatNum = seatNum,
            today = obj.string("today").trim(),
            startTime = obj.longOrNull("startTime") ?: 0L,
            endTime = obj.longOrNull("endTime") ?: 0L,
            expireTime = obj.longOrNull("expireTime") ?: 0L,
            insertTime = obj.longOrNull("inserttime") ?: 0L,
            updateTime = obj.longOrNull("updatetime") ?: 0L,
            sortTime = obj.longOrNull("sortTime") ?: 0L,
            status = obj.intOrNull("status"),
            type = obj.intOrNull("type"),
        )
    }
    return RawReserveListPage(
        records = records,
        exitNextPage = data.booleanOrNull("exitNextPage") ?: false,
        showQrCode = data.intOrNull("showQrCode"),
    )
}

/** 解析违约详情；`success=false` / 缺少 `data.viLog` 时返回 null（调用方按降级处理）。 */
internal fun parseViolationDetail(root: JsonObject): RawViolationDetail? {
    if (root.booleanOrNull("success") == false) return null
    val data = root["data"] as? JsonObject ?: return null
    val viLog = data["viLog"] as? JsonObject ?: return null
    val reLog = data["reLog"] as? JsonObject
    return RawViolationDetail(
        violationType = viLog.intOrNull("type"),
        occurredAtEpochMillis = viLog.longOrNull("inserttime")?.takeIf { it > 0L },
        supervisionStartEpochMillis = reLog?.longOrNull("inserttime")?.takeIf { it > 0L },
    )
}

/**
 * 将列表原始记录转换为规则记录。
 *
 * - 已取消记录的事件时间取 `updatetime`（官方在取消时更新，实测与 `sortTime` 相同），
 *   退回 `sortTime`、`inserttime`；
 * - 违约记录优先使用详情 `viLog.inserttime`，详情不可用时退回归一化排序时间 `sortTime`。
 */
internal fun RawReserveRecord.toRuleRecord(
    kind: LibrarySeatRuleRecordKind,
    detail: RawViolationDetail? = null,
): LibrarySeatRuleRecord {
    val reservationDate = today.takeIf(String::isNotBlank)
        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val occurredAt = when (kind) {
        LibrarySeatRuleRecordKind.CANCELLED -> updateTime.takeIf { it > 0L }
            ?: sortTime.takeIf { it > 0L }
            ?: insertTime
        LibrarySeatRuleRecordKind.VIOLATION -> detail?.occurredAtEpochMillis?.takeIf { it > 0L }
            ?: sortTime.takeIf { it > 0L }
            ?: updateTime.takeIf { it > 0L }
            ?: insertTime
    }
    val violationType = if (kind == LibrarySeatRuleRecordKind.VIOLATION) {
        LibrarySeatViolationType.fromCodeOrUnknown(detail?.violationType ?: type)
    } else {
        null
    }
    val violationDeadline = if (kind == LibrarySeatRuleRecordKind.VIOLATION) {
        detail?.occurredAtEpochMillis?.takeIf { it > 0L } ?: sortTime.takeIf { it > 0L }
    } else {
        null
    }
    return LibrarySeatRuleRecord(
        id = id,
        kind = kind,
        roomId = roomId,
        roomName = roomName,
        seatNum = seatNum,
        reservationDate = reservationDate,
        startTimeEpochMillis = startTime,
        endTimeEpochMillis = endTime,
        createdAtEpochMillis = insertTime,
        updatedAtEpochMillis = updateTime,
        occurredAtEpochMillis = occurredAt,
        originalStatus = status,
        violationType = violationType,
        violationDeadlineEpochMillis = violationDeadline,
        supervisionStartEpochMillis = detail?.supervisionStartEpochMillis,
        detailLoaded = kind == LibrarySeatRuleRecordKind.VIOLATION && detail != null,
    )
}

private fun JsonObject.stringOrNull(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.string(key: String): String = stringOrNull(key).orEmpty()

private fun JsonObject.intOrNull(key: String): Int? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

private fun JsonObject.longOrNull(key: String): Long? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

private fun JsonObject.booleanOrNull(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase()?.toBooleanStrictOrNull()
