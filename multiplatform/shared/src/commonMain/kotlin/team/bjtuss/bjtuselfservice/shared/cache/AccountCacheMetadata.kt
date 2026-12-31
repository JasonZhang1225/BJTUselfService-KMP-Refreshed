package team.bjtuss.bjtuselfservice.shared.cache

/**
 * Metadata owned by the account's refetchable offline cache.
 *
 * Clearing that cache must preserve local selections, ignored assignments, filters,
 * change history and service configuration. Unclassified keys are retained: storing
 * something in metadata does not make it a disposable cache entry.
 *
 * The namespaces below contain only synchronization timestamps and cached CITEL
 * problem statements. New cache writers must register their key or namespace here.
 */
internal fun isRefetchableAccountMetadata(key: String): Boolean =
    key in refetchableAccountMetadataKeys || refetchableAccountMetadataPrefixes.any(key::startsWith)

internal fun isAssignmentDetailCacheMetadata(key: String): Boolean =
    key.startsWith("agent.assignment_details.")

private val refetchableAccountMetadataKeys = setOf(
    "profile_name",
    "profile_identity",
    "profile_department",
    "course_current_week",
    "course.selection_schedule.v1",
    PLAYBACK_SYNC_METADATA_KEY,
    "academic_weeks_v1",
    "home_status_v1",
    "courseware_tree_v1",
    "phyvlab_snapshot_v1",
    "physicslab.results",
    "phydemo.results",
    "phydemo.lastSync",
    "citel.tasks",
    "citel.lastSync",
    "agent.mail.inbox",
    "agent.assignment_details.v1",
    "agent.assignment_details.retry_after.v1",
)

private val refetchableAccountMetadataPrefixes = listOf(
    PLAYBACK_RESUME_METADATA_PREFIX,
    "synced_at_v1.",
    "refresh_synced_at_v1.",
    "citel.problem.",
)

internal const val PLAYBACK_RESUME_METADATA_PREFIX = "playback.resume."
internal const val PLAYBACK_SYNC_METADATA_KEY = "playback.progress.v1"

// 退出后只保留明确归属当前账号的本机编辑记录。未知键可能含服务身份或会话，默认清除。
internal fun retainOnSignOut(key: String): Boolean = key in localRecordKeys

private val localRecordKeys = setOf(
    "assignment.manualCompletion.v1", "assignment.completionSync.v1", "assignment.aggregate.filters",
    "manual_sync_site_v1", "manual_sync_upload_v1", "home_change_feed_v1",
    "citel.filters", "phyvlab.filters", "physicslab.twoWeekOverrides",
    "homework_filter_courses", "homework_filter_hide_expired", "homework_filter_hide_submitted",
    "homework_filter_sort", "homework_filter_until_date", "homework_filter_until_epoch",
)
