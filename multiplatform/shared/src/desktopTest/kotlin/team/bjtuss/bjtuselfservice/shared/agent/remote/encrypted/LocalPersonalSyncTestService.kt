package team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import team.bjtuss.bjtuselfservice.shared.agent.remote.remoteJson

/**
 * 测试辅助：启动独立的 Node 本地测试服务进程（只监听 127.0.0.1、独立临时数据目录），
 * 每个测试拿到全新实例；测试结束关闭进程并清理临时目录。
 */
internal class LocalPersonalSyncTestService private constructor(
    private val process: Process,
    val dataDir: Path,
    val endpoint: EncryptedPersonalSyncEndpoint,
) : AutoCloseable {
    private val stores = mutableListOf<KtorEncryptedPersonalRemoteStore>()
    private val adminHttp = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(5))
        .build()

    val baseUrl: String get() = endpoint.baseUrl
    val dataFile: Path get() = dataDir.resolve("records.json")

    fun store(
        maxAttempts: Int = KtorEncryptedPersonalRemoteStore.DEFAULT_MAX_ATTEMPTS,
        retryDelayMillis: Long = 20,
    ): KtorEncryptedPersonalRemoteStore =
        KtorEncryptedPersonalRemoteStore(endpoint, maxAttempts = maxAttempts, retryDelayMillis = retryDelayMillis).also {
            stores += it
        }

    fun http(method: String, path: String, body: String? = null): Pair<Int, String> {
        val builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
            .timeout(Duration.ofSeconds(10))
            .header("Accept", "application/json")
        if (body != null) {
            builder.header("Content-Type", "application/json")
            builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody())
        }
        val response = adminHttp.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        return response.statusCode() to response.body()
    }

    fun observedJson(): String {
        val (status, body) = http("GET", "/__test__/observed")
        check(status == 200) { "读取本地测试服务观察记录失败: $status $body" }
        return body
    }

    fun observedObject(): JsonObject = remoteJson.parseToJsonElement(observedJson()).jsonObject

    fun summary(): JsonObject {
        val (status, body) = http("GET", "/__test__/summary")
        check(status == 200) { "读取本地测试服务摘要失败: $status $body" }
        return remoteJson.parseToJsonElement(body).jsonObject
    }

    fun fault(json: String) {
        val (status, body) = http("POST", "/__test__/fault", json)
        check(status == 200) { "设置本地测试服务故障失败: $status $body" }
    }

    fun rawPut(binding: String, resource: String, body: String): Pair<Int, String> =
        http("PUT", "/v1/encrypted-records/$binding/$resource", body)

    fun rawGet(binding: String, resource: String): Pair<Int, String> =
        http("GET", "/v1/encrypted-records/$binding/$resource")

    fun persistedJson(): String = Files.readString(dataFile, StandardCharsets.UTF_8)

    override fun close() {
        stores.forEach { runCatching { it.close() } }
        stores.clear()
        runCatching {
            process.destroy()
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                process.waitFor(5, TimeUnit.SECONDS)
            }
        }
        // Windows 上进程刚退出时文件句柄可能短暂未释放；清理失败不影响测试结论。
        repeat(5) {
            try {
                if (Files.exists(dataDir)) {
                    Files.walk(dataDir).use { stream ->
                        stream.sorted(Comparator.reverseOrder()).forEach { path ->
                            runCatching { Files.deleteIfExists(path) }
                        }
                    }
                }
                return
            } catch (_: Exception) {
                Thread.sleep(50)
            }
        }
    }

    companion object {
        private val readyLine = Regex("^READY (\\{.*})$")

        fun start(): LocalPersonalSyncTestService {
            val script = System.getProperty("personalSyncTestServiceScript")
                ?: error("缺少 personalSyncTestServiceScript 测试属性；请通过 Gradle :shared:desktopTest 运行")
            check(Files.isRegularFile(Path.of(script))) { "找不到本地测试服务脚本: $script" }
            val dataDir = Files.createTempDirectory("bjtu-personal-sync-test-")
            val node = System.getenv("NODE")?.takeIf { it.isNotBlank() } ?: "node"
            val process = try {
                ProcessBuilder(
                    node,
                    script,
                    "--data-dir", dataDir.toAbsolutePath().toString(),
                    "--port", "0",
                ).redirectErrorStream(true).start()
            } catch (failure: Exception) {
                runCatching { Files.deleteIfExists(dataDir) }
                throw IllegalStateException("无法启动本地测试服务（需要 PATH 中的 Node ≥22.5；可用 NODE 环境变量指定路径）", failure)
            }

            val lines = mutableListOf<String>()
            val ready = CompletableFuture<String>()
            val reader = BufferedReader(InputStreamReader(process.inputStream, StandardCharsets.UTF_8))
            Thread {
                try {
                    while (true) {
                        val line = reader.readLine() ?: break
                        synchronized(lines) { lines += line }
                        val match = readyLine.matchEntire(line)
                        if (match != null && !ready.isDone) ready.complete(match.groupValues[1])
                    }
                    if (!ready.isDone) {
                        val tail = synchronized(lines) { lines.takeLast(12).joinToString("\n") }
                        ready.completeExceptionally(IllegalStateException("本地测试服务提前退出: $tail"))
                    }
                } catch (failure: Exception) {
                    if (!ready.isDone) ready.completeExceptionally(failure)
                }
            }.apply {
                isDaemon = true
                name = "personal-sync-test-service-drain"
                start()
            }

            val readyJson = try {
                ready.get(15, TimeUnit.SECONDS)
            } catch (failure: Exception) {
                process.destroyForcibly()
                val reason = if (failure is TimeoutException) "启动超时" else failure.message
                val tail = synchronized(lines) { lines.takeLast(12).joinToString("\n") }
                throw IllegalStateException("本地测试服务启动失败: $reason\n$tail", failure)
            }
            val parsed = remoteJson.parseToJsonElement(readyJson).jsonObject
            val url = parsed.getValue("url").jsonPrimitive.content
            val endpoint = EncryptedPersonalSyncEndpoint.parse(url)
            return LocalPersonalSyncTestService(process, dataDir, endpoint)
        }
    }
}
