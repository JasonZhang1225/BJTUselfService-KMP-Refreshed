package team.bjtuss.bjtuselfservice.shared.agent.remote

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.reinterpret
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH

@OptIn(ExperimentalForeignApi::class)
internal actual fun remoteSha256(bytes: ByteArray): ByteArray =
    ByteArray(CC_SHA256_DIGEST_LENGTH).also { digest ->
        bytes.usePinned { input ->
            digest.usePinned { output ->
                CC_SHA256(input.addressOf(0), bytes.size.toUInt(), output.addressOf(0).reinterpret())
            }
        }
    }
