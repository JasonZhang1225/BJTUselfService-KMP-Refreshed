package team.bjtuss.bjtuselfservice.shared.agent.remote

/** Site-specific digest prevents the pairing value from linking accounts across different Sites. */
internal fun remoteSchoolAccountHash(siteUrl: String, account: String): String =
    remoteSha256("bjtuss-school-account-v1\n$siteUrl\n${account.trim()}".encodeToByteArray()).toHexString()

internal expect fun remoteSha256(bytes: ByteArray): ByteArray
