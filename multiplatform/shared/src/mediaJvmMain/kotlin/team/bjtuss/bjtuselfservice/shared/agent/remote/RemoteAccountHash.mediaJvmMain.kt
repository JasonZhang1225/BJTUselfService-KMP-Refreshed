package team.bjtuss.bjtuselfservice.shared.agent.remote

import java.security.MessageDigest

internal actual fun remoteSha256(bytes: ByteArray): ByteArray =
    MessageDigest.getInstance("SHA-256").digest(bytes)
