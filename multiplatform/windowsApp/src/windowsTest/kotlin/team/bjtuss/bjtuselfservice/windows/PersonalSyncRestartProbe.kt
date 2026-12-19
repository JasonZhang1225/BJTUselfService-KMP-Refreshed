package team.bjtuss.bjtuselfservice.windows

import java.io.File
import java.security.MessageDigest
import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteCall
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedManualAssignmentSync
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedPersonalSyncClient
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedPersonalSyncEndpoint
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedRecordKey
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.KtorEncryptedPersonalRemoteStore
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.PersonalSyncCipher

/**
 * 重启恢复探针：由 WindowsPersonalSyncPrototypeTest 用独立 JVM 进程启动，
 * 只从 DPAPI 安全存储读取密钥与待提交记录，验证跨进程重启后能解密与恢复。
 * 输入只接受记录路由键与虚构作业字段的 SHA-256 摘要；输出只有布尔值、版本号与计数，
 * 不输出密钥、密文、绑定 ID 或明文作业内容。
 */
fun main(args: Array<String>) {
    val exitCode = runBlocking { runProbe(args) }
    if (exitCode != 0) exitProcess(exitCode)
}

private fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray())
        .joinToString("") { byte -> byte.toUByte().toString(16).padStart(2, '0') }

private suspend fun runProbe(args: Array<String>): Int {
    if (args.size != 7) {
        System.err.println("usage: <read|resume-pending> <endpoint> <keyNode> <pendingDir> <binding> <titleSha256> <projectSha256>")
        return 2
    }
    val mode = args[0]
    val endpoint = runCatching { EncryptedPersonalSyncEndpoint.parse(args[1]) }.getOrElse {
        println("{\"ok\":false,\"error\":\"bad_endpoint\"}")
        return 2
    }
    val keyStore = WindowsDpapiPersonalSyncKeyStore(args[2])
    val pendingStore = WindowsDpapiPersonalSyncPendingStore(File(args[3]))
    val recordKey = EncryptedRecordKey(args[4])
    val expectedTitleHash = args[5]
    val expectedProjectHash = args[6]
    val remote = KtorEncryptedPersonalRemoteStore(endpoint, maxAttempts = 1, retryDelayMillis = 0)
    try {
        val loaded = try {
            keyStore.load()
        } catch (_: Exception) {
            println("{\"ok\":false,\"error\":\"key_store_failed\"}")
            return 1
        }
        if (loaded == null) {
            println("{\"ok\":false,\"error\":\"missing_key\"}")
            return 1
        }
        loaded.copyRawKey().fill(0)
        val client = EncryptedPersonalSyncClient(PersonalSyncCipher(keyStore), remote, recordKey, pendingStore)
        return when (mode) {
            "read" -> {
                val snapshot = when (val downloaded = client.download(minimumVersion = 1)) {
                    is RemoteCall.Failure -> {
                        println("{\"ok\":false,\"error\":\"${downloaded.code}\"}")
                        return 1
                    }
                    is RemoteCall.Ok -> downloaded.value
                }
                if (snapshot == null) {
                    println("{\"ok\":false,\"error\":\"missing_record\"}")
                    return 1
                }
                val items = snapshot.payload.manualAssignments.items
                val titleMatches = items.size == 1 && sha256Hex(items.single().title) == expectedTitleHash
                val projectMatches = items.size == 1 && sha256Hex(items.single().project) == expectedProjectHash
                println(
                    "{\"ok\":true,\"mode\":\"read\",\"decrypted\":true,\"version\":${snapshot.version}," +
                        "\"itemCount\":${items.size},\"titleMatches\":$titleMatches,\"projectMatches\":$projectMatches}",
                )
                if (titleMatches && projectMatches) 0 else 1
            }
            "resume-pending" -> {
                val sync = EncryptedManualAssignmentSync(client)
                val snapshot = when (val resumed = sync.resumePending()) {
                    is RemoteCall.Failure -> {
                        println("{\"ok\":false,\"error\":\"${resumed.code}\"}")
                        return 1
                    }
                    is RemoteCall.Ok -> resumed.value ?: run {
                        println("{\"ok\":false,\"error\":\"no_pending\"}")
                        return 1
                    }
                }
                val items = snapshot.items
                val titleMatches = items.size == 1 && sha256Hex(items.single().title) == expectedTitleHash
                val projectMatches = items.size == 1 && sha256Hex(items.single().project) == expectedProjectHash
                val pendingCleared = pendingStore.load(recordKey) == null
                println(
                    "{\"ok\":true,\"mode\":\"resume-pending\",\"resumed\":true,\"recordVersion\":${snapshot.recordVersion}," +
                        "\"itemCount\":${items.size},\"titleMatches\":$titleMatches,\"projectMatches\":$projectMatches," +
                        "\"pendingCleared\":$pendingCleared}",
                )
                if (titleMatches && projectMatches && pendingCleared) 0 else 1
            }
            else -> {
                println("{\"ok\":false,\"error\":\"bad_mode\"}")
                2
            }
        }
    } finally {
        remote.close()
    }
}
