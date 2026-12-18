package team.bjtuss.bjtuselfservice.shared.agent.remote

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import team.bjtuss.bjtuselfservice.shared.agent.AGENT_ATTACHMENT_ONLINE_LIMIT_BYTES
import team.bjtuss.bjtuselfservice.shared.agent.AgentAssignmentDetail
import team.bjtuss.bjtuselfservice.shared.agent.AgentAttachmentInfo
import team.bjtuss.bjtuselfservice.shared.agent.AgentDatasetPart
import team.bjtuss.bjtuselfservice.shared.agent.agentStableId
import team.bjtuss.bjtuselfservice.shared.agent.AgentQuery
import team.bjtuss.bjtuselfservice.shared.agent.AgentQueryCommand
import team.bjtuss.bjtuselfservice.shared.agent.AgentQueryException
import team.bjtuss.bjtuselfservice.shared.agent.parseAgentQuery
import team.bjtuss.bjtuselfservice.shared.sync.RefreshSource

/**
 * 即时查询（request_live_query）：参数就是对应 MCP 查询工具的参数，再加 `command` 与 `freshness`。
 * 电脑端用与 CLI 相同的引擎在本机缓存上执行，返回结构与 get_homework 等完全一致，只是 origin 不同。
 */
data class RemoteLiveQuery(val query: AgentQuery, val latest: Boolean)

/** 每个查询至少需要其中一个上云范围；calendar 用已授权的部分拼出日程。 */
fun remoteCommandScopes(command: String): Set<RemoteScope> = when (command) {
    AgentQueryCommand.CALENDAR -> setOf(RemoteScope.SCHEDULE, RemoteScope.EXAMS, RemoteScope.ASSIGNMENTS, RemoteScope.LIBRARY)
    AgentQueryCommand.HOMEWORK -> setOf(RemoteScope.ASSIGNMENTS)
    AgentQueryCommand.EXAMS -> setOf(RemoteScope.EXAMS)
    AgentQueryCommand.GRADES -> setOf(RemoteScope.GRADES)
    AgentQueryCommand.MAIL -> setOf(RemoteScope.MAIL)
    AgentQueryCommand.LIBRARY -> setOf(RemoteScope.LIBRARY)
    else -> RemoteScope.entries.toSet() - RemoteScope.PLAYBACK
}

fun remoteDatasetParts(scopes: Set<RemoteScope>): Set<AgentDatasetPart> = scopes.mapNotNull { scope ->
    when (scope) {
        RemoteScope.SCHEDULE -> AgentDatasetPart.SCHEDULE
        RemoteScope.EXAMS -> AgentDatasetPart.EXAMS
        RemoteScope.ASSIGNMENTS -> AgentDatasetPart.ASSIGNMENTS
        RemoteScope.GRADES -> AgentDatasetPart.GRADES
        RemoteScope.MAIL -> AgentDatasetPart.MAIL
        RemoteScope.LIBRARY -> AgentDatasetPart.LIBRARY
        RemoteScope.PLAYBACK -> null
    }
}.toSet()

/** freshness=latest 时只刷新这个查询用得到、且已授权的来源。 */
fun remoteRefreshSources(command: String, scopes: Set<RemoteScope>): Set<RefreshSource> =
    remoteCommandScopes(command).filter { it in scopes }.flatMap { REMOTE_SCOPE_SOURCES[it].orEmpty() }.toSet()

/** 抛出 IllegalArgumentException：message 为 bad_request 或 scope_denied。 */
fun parseRemoteLiveQuery(arguments: JsonObject, scopes: Set<RemoteScope>): RemoteLiveQuery {
    val command = (arguments["command"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?.takeIf { it in AgentQueryCommand.ALL } ?: throw IllegalArgumentException("bad_request")
    val freshness = (arguments["freshness"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "local"
    if (freshness !in setOf("local", "latest")) throw IllegalArgumentException("bad_request")
    if (remoteCommandScopes(command).none { it in scopes }) throw IllegalArgumentException("scope_denied")
    val query = try {
        parseAgentQuery(command, JsonObject(arguments - "command" - "freshness"))
    } catch (_: AgentQueryException) {
        throw IllegalArgumentException("bad_request")
    }
    return RemoteLiveQuery(query, freshness == "latest")
}

/** 读取单封邮件正文的参数：Coremail 邮件 ID。 */
fun parseRemoteMailMessage(arguments: JsonObject, scopes: Set<RemoteScope>): String {
    if (RemoteScope.MAIL !in scopes) throw IllegalArgumentException("scope_denied")
    if (arguments.keys.any { it != "messageId" }) throw IllegalArgumentException("bad_request")
    return (arguments["messageId"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?.takeIf { Regex("^[A-Za-z0-9:._-]{1,128}$").matches(it) } ?: throw IllegalArgumentException("bad_request")
}

/** 任务在当前授权下是否还允许执行（领取时与提交前各查一次）。 */
fun remoteTaskAllowed(operation: String, arguments: JsonObject, scopes: Set<RemoteScope>): Boolean = when (operation) {
    RemoteOperation.QUERY -> runCatching { parseRemoteLiveQuery(arguments, scopes) }.isSuccess
    RemoteOperation.CITEL_PROBLEM, RemoteOperation.ASSIGNMENT_DETAIL -> RemoteScope.ASSIGNMENTS in scopes
    RemoteOperation.MAIL_MESSAGE -> runCatching { parseRemoteMailMessage(arguments, scopes) }.isSuccess
    else -> true
}

private val ASSIGNMENT_ID = Regex("^(course_platform|phyvlab|citel):[1-9][0-9]{0,8}$")

/** 按需读取详情的参数：作业列表里的 id。 */
fun parseRemoteAssignmentId(arguments: JsonObject): String {
    if (arguments.keys.any { it != "assignmentId" }) throw IllegalArgumentException("bad_request")
    return (arguments["assignmentId"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?.takeIf(ASSIGNMENT_ID::matches) ?: throw IllegalArgumentException("bad_request")
}

data class RemoteQueryOutcome(
    val status: String,
    val result: JsonObject,
    val error: RemoteError? = null,
    /** 任务完成后要传到 Site 的附件。 */
    val uploads: List<RemoteAttachmentRef> = emptyList(),
)

/** 要同步的一个附件；[key] 在同一设备内稳定，已上传过就跳过。 */
data class RemoteAttachmentRef(
    val key: String,
    val assignmentId: String,
    val attachmentId: String,
    val sizeBytes: Long?,
)

/** [upload]：这轮要确保在 Site 上的附件；[keep]：作业还在，不能删的附件。 */
data class RemoteAttachmentPlan(val upload: List<RemoteAttachmentRef>, val keep: Set<String>)

fun remoteAttachmentRef(assignmentId: String, attachment: AgentAttachmentInfo) = RemoteAttachmentRef(
    "att_" + agentStableId("$assignmentId|${attachment.id}"), assignmentId, attachment.id, attachment.sizeBytes,
)

/** 只上传未交作业的小附件；已知超过上限的跳过，大小未知的下载后再判断。 */
fun buildRemoteAttachmentPlan(
    details: Map<String, AgentAssignmentDetail>,
    assignmentIds: Set<String>,
    pendingIds: Set<String>,
): RemoteAttachmentPlan {
    val refs = details.filterKeys { it in assignmentIds }.flatMap { (id, detail) -> detail.attachments.map { remoteAttachmentRef(id, it) } }
    return RemoteAttachmentPlan(
        upload = refs.filter { it.assignmentId in pendingIds && (it.sizeBytes ?: 0L) <= AGENT_ATTACHMENT_ONLINE_LIMIT_BYTES },
        keep = refs.map { it.key }.toSet(),
    )
}
