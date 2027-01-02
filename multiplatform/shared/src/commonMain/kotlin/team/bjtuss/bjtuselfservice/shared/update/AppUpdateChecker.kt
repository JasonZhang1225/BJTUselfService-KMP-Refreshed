package team.bjtuss.bjtuselfservice.shared.update

import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import kotlin.concurrent.Volatile
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpMethod
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport

enum class UpdateSource(val label: String) {
    AUTO("自动选择"), GITHUB("GitHub"), GITEE("Gitee");

    companion object {
        fun fromSetting(value: String?): UpdateSource = entries.firstOrNull { it.name == value } ?: AUTO
    }
}

/** 公开更新接口独立于学校会话；自动模式先请求 GitHub，失败时再请求完整 Gitee 镜像。 */
object AppUpdateChecker {

    const val REPO = "JasonZhang1225/BJTUselfService-KMP-Refreshed"

    /** 当前构建版本。与 androidApp versionName / 设置页展示一致。 */
    const val CURRENT_VERSION = "2.0.5-Beta"

    /** 当前构建号。与 androidApp versionCode、iOS CFBundleVersion、桌面 packageBuildVersion 一致。 */
    const val CURRENT_BUILD = 50

    /**
     * 运行期实际生效的构建号提供者。Windows 热更引导在启动时注入 active slot 的签名
     * manifest build；未注入时（其他平台、测试）回退编译期 [CURRENT_BUILD]。
     */
    @Volatile
    private var runtimeBuildProvider: (() -> Int)? = null

    /** 运行期实际生效的 build；Windows 热更激活后高于编译期 [CURRENT_BUILD]。 */
    fun currentRunningBuild(): Int = runtimeBuildProvider?.invoke() ?: CURRENT_BUILD

    /** 平台宿主注入运行期 build 来源；传 null 恢复编译期默认（其它平台与单元测试行为不变）。 */
    fun installRuntimeBuildProvider(provider: (() -> Int)?) {
        runtimeBuildProvider = provider
    }

    const val GITEE_REPO = "zjg1225/BJTUselfService-KMP-Refreshed"
    const val MIRROR_READY = "<!-- bjtu-mirror-ready:v1 -->"
    const val MIRROR_TEST = "<!-- bjtu-mirror-test:v1 -->"

    /** Immutable metadata only. A queued patch must never replace the running version. */
    data class AndroidPatch(val baseId: String, val tag: String, val reserved: Long, val notes: String?) {
        val version: String get() = tag.removePrefix("v")

        internal fun nextAction(release: Release, platform: PlatformInfo): AndroidHotfixAsset? {
            if (release.tagName != tag) return null
            val url = installerDownloadUrl(release, platform) ?: return null
            return release.androidHotfixAsset(baseId, url.substringBeforeLast('/') + "/", reserved)
        }
    }

    @Volatile
    var runningAndroidPatch: AndroidPatch? = null
        private set

    fun installRunningAndroidPatch(patch: AndroidPatch?) {
        runningAndroidPatch = patch
    }

    private val HOTFIX_VERSION = Regex("""([0-9]+[.][0-9]+[.][0-9]+)-?Hotfix([0-9]+)""", RegexOption.IGNORE_CASE)
    private val SAFE_TAG = Regex("[A-Za-z0-9._-]+")
    private val SAFE_ASSET_NAME = Regex("[A-Za-z0-9._-]+")
    private val WIN_HOTPATCH_ASSET_NAME = Regex("""[A-Za-z0-9._-]+-win-patch\.zip""")
    private val WIN_HOTPATCH_COMMENT = Regex("""<!--\s*bjtu-win-hotpatch:v1(?=\s|-->)([\s\S]*?)-->""")
    private val WIN_HOTPATCH_BUILD = Regex("[1-9][0-9]*")
    private val WIN_HOTPATCH_RUNTIME = Regex("[0-9a-fA-F]{64}")
    private val EQUALS_SPACING = Regex("""\s*=\s*""")
    private val WHITESPACE = Regex("""\s+""")

    private const val RELEASES_URL = "https://api.github.com/repos/$REPO/releases"

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    data class Release(
        @SerialName("tag_name") val tagName: String,
        val name: String? = null,
        val body: String? = null,
        @SerialName("html_url") val htmlUrl: String,
        @SerialName("published_at") val publishedAt: String? = null,
        val prerelease: Boolean = false,
        val draft: Boolean = false,
        @Transient val source: UpdateSource = UpdateSource.GITHUB,
        @Transient val disposableTest: Boolean = false,
        val assets: List<ReleaseAsset> = emptyList(),
        @Transient val winHotpatchBuild: Int? = null,
        @Transient val winHotpatchRuntime: String? = null,
        // Keep the original signed tag separate from the newer full installer and its notes.
        @Transient val androidWithdrawal: Release? = null,
    )

    sealed interface Result {
        /** 成功获取到最新 Release（无论是否更新）。 */
        data class Success(val release: Release) : Result

        /** 网络失败或响应不可解析。 */
        data object Unavailable : Result
    }

    @Serializable
    data class ReleaseAsset(
        val name: String,
        @SerialName("browser_download_url") val downloadUrl: String,
        val size: Long? = null,
        val digest: String? = null,
    )

    @Serializable
    private data class GiteeRelease(
        @SerialName("tag_name") val tagName: String,
        val name: String? = null,
        val body: String? = null,
        @SerialName("created_at") val createdAt: String? = null,
        val prerelease: Boolean = false,
        val assets: List<ReleaseAsset> = emptyList(),
    )

    private data class WinHotpatchMetadata(val build: Int, val runtime: String)

    private fun parseWinHotpatchComment(content: String): WinHotpatchMetadata? {
        val normalized = content.trim()
            .replace(EQUALS_SPACING, "=")
            .replace(WHITESPACE, " ")
        if (normalized.isEmpty()) return null
        val fields = mutableMapOf<String, String>()
        for (token in normalized.split(' ')) {
            val separator = token.indexOf('=')
            if (separator <= 0) return null
            val key = token.substring(0, separator)
            val value = token.substring(separator + 1)
            if ((key != "build" && key != "runtime") || fields.containsKey(key)) return null
            fields[key] = value
        }
        val rawBuild = fields["build"] ?: return null
        val rawRuntime = fields["runtime"] ?: return null
        if (!WIN_HOTPATCH_BUILD.matches(rawBuild)) return null
        val build = rawBuild.toIntOrNull() ?: return null
        if (build <= 0 || !WIN_HOTPATCH_RUNTIME.matches(rawRuntime)) return null
        return WinHotpatchMetadata(build, rawRuntime.lowercase())
    }

    /**
     * 从 Release 正文提取 Windows 热更新元数据并从展示正文中移除所有 v1 元数据注释。
     * 元数据畸形时仅忽略字段，不把机器注释泄漏给用户。
     */
    private fun Release.withWinHotpatchMetadata(): Release {
        val rawBody = body ?: return this
        val comments = WIN_HOTPATCH_COMMENT.findAll(rawBody).toList()
        if (comments.isEmpty()) return this
        val metadata = comments.firstNotNullOfOrNull { match ->
            parseWinHotpatchComment(match.groupValues[1])
        }
        return copy(
            body = WIN_HOTPATCH_COMMENT.replace(rawBody, "").trim(),
            winHotpatchBuild = metadata?.build,
            winHotpatchRuntime = metadata?.runtime,
        )
    }

    suspend fun fetchLatest(
        transport: SchoolHttpTransport,
        source: UpdateSource = UpdateSource.AUTO,
        platform: PlatformInfo = currentPlatform(),
    ): Result = withContext(Dispatchers.Default) {
        val releases = when (source) {
            UpdateSource.AUTO -> fetchFrom(transport, UpdateSource.GITHUB).ifEmpty {
                fetchFrom(transport, UpdateSource.GITEE)
            }
            else -> fetchFrom(transport, source)
        }
        // GitHub preserves first published / emergency pre-release order. Gitee may reorder mirrors.
        val latest = when (releases.firstOrNull()?.source) {
            UpdateSource.GITHUB -> releases.first()
            UpdateSource.GITEE -> releases.maxWith { a, b -> compareVersions(a.tagName, b.tagName) }
            else -> return@withContext Result.Unavailable
        }
        val patch = runningAndroidPatch?.takeIf { platform.family == PlatformFamily.Android }
        if (patch == null || latest.tagName == patch.tag) return@withContext Result.Success(latest)

        // The running tag may have fallen off the first page. A failed lookup must not hide an APK.
        val original = releases.firstOrNull { it.tagName == patch.tag }
            ?: fetchTaggedRelease(transport, latest.source, patch.tag)
        if (original == null || patch.nextAction(original, platform)?.revoke != true) {
            return@withContext Result.Success(latest)
        }
        if (compareVersions(latest.tagName, patch.version) <= 0 || installerDownloadUrl(latest, platform) == null) {
            return@withContext Result.Success(original)
        }
        Result.Success(latest.copy(androidWithdrawal = original))
    }

    private suspend fun fetchFrom(transport: SchoolHttpTransport, source: UpdateSource): List<Release> {
        val url = if (source == UpdateSource.GITHUB) RELEASES_URL else
            "https://gitee.com/api/v5/repos/$GITEE_REPO/releases?per_page=100"
        return fetchPublic(transport, source, url) { body ->
            if (source == UpdateSource.GITHUB) {
                json.decodeFromString<List<Release>>(body).filterNot { it.draft }.map { it.withWinHotpatchMetadata() }
            } else {
                json.decodeFromString<List<GiteeRelease>>(body).filter { it.isComplete() }.map { it.toRelease() }
            }
        }.orEmpty()
    }

    internal fun taggedReleaseUrl(source: UpdateSource, tag: String): String? {
        if (!isSafeTag(tag)) return null
        return when (source) {
            UpdateSource.GITHUB -> "$RELEASES_URL/tags/$tag"
            UpdateSource.GITEE -> "https://gitee.com/api/v5/repos/$GITEE_REPO/releases/tags/$tag"
            UpdateSource.AUTO -> null
        }
    }

    private suspend fun fetchTaggedRelease(transport: SchoolHttpTransport, source: UpdateSource, tag: String): Release? {
        val url = taggedReleaseUrl(source, tag) ?: return null
        return fetchPublic(transport, source, url) { decodeTaggedRelease(source, tag, it) }
    }

    private suspend fun <T> fetchPublic(
        transport: SchoolHttpTransport,
        source: UpdateSource,
        url: String,
        decode: (String) -> T,
    ): T? {
        return try {
            // Bound each source separately so an unreachable GitHub cannot block fallback indefinitely.
            withTimeoutOrNull(if (source == UpdateSource.GITHUB) 5_000L else 8_000L) {
                val response = transport.executePublic(SchoolHttpRequest(
                    method = SchoolHttpMethod.GET,
                    url = url,
                    headers = mapOf("Accept" to if (source == UpdateSource.GITHUB) "application/vnd.github+json" else "application/json"),
                ))
                if (response.statusCode in 200..299) decode(response.bodyText()) else null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun GiteeRelease.isComplete(): Boolean =
        body?.contains(MIRROR_READY) == true &&
            tagName.matches(Regex("v[0-9]+\\.[0-9]+\\.[0-9]+[A-Za-z0-9._-]*")) &&
            listOf(".apk", ".ipa", ".dmg", "-Setup.exe").all { extension ->
                assets.any { asset ->
                    asset.name.matches(Regex("[A-Za-z0-9._-]+")) && asset.name.endsWith(extension) &&
                        asset.downloadUrl == "https://gitee.com/$GITEE_REPO/releases/download/$tagName/${asset.name}"
                }
            }

    private fun GiteeRelease.toRelease(): Release {
        val cleanedBody = body?.replace(MIRROR_READY, "")?.replace(MIRROR_TEST, "")?.trim()
        return Release(
            tagName, name, cleanedBody,
            "https://gitee.com/$GITEE_REPO/releases/tag/$tagName", createdAt, prerelease,
            source = UpdateSource.GITEE,
            disposableTest = prerelease && body?.contains(MIRROR_TEST) == true,
            assets = assets,
        ).withWinHotpatchMetadata()
    }

    internal fun decodeTaggedRelease(source: UpdateSource, tag: String, body: String): Release? = when (source) {
        UpdateSource.GITHUB -> json.decodeFromString<Release>(body).withWinHotpatchMetadata()
            .takeIf { it.tagName == tag && !it.draft }
        UpdateSource.GITEE -> json.decodeFromString<GiteeRelease>(body)
            .takeIf { it.tagName == tag && it.isComplete() }?.toRelease()
        UpdateSource.AUTO -> null
    }

    /** Stable installer URLs only; never persist an expiring CDN URL or open an arbitrary asset host. */
    fun installerDownloadUrl(release: Release, platform: PlatformInfo): String? =
        installerDownloadAsset(release, platform)?.downloadUrl

    internal fun installerDownloadAsset(release: Release, platform: PlatformInfo, assetName: String? = null): ReleaseAsset? {
        val extension = when {
            platform.isWindows -> "-Setup.exe"
            platform.family == PlatformFamily.Android -> ".apk"
            platform.family == PlatformFamily.IOS -> ".ipa"
            else -> ".dmg"
        }
        return release.assets.firstOrNull { asset ->
            (assetName == null || asset.name == assetName) && asset.name.endsWith(extension) &&
                isStableReleaseAsset(release, asset)
        }
    }

    /**
     * Windows 增量热更新补丁资产：只接受当前源稳定下载地址下、与 tag 完全一致且名称规范为
     * `[A-Za-z0-9._-]+-win-patch\.zip`（大小写严格）的资产。
     */
    fun winHotpatchAsset(release: Release): ReleaseAsset? {
        if (!isSafeTag(release.tagName)) return null
        if (release.source != UpdateSource.GITHUB && release.source != UpdateSource.GITEE) return null
        return release.assets.firstOrNull { asset ->
            WIN_HOTPATCH_ASSET_NAME.matches(asset.name) && isStableReleaseAsset(release, asset)
        }
    }

    private fun isSafeTag(tag: String): Boolean =
        tag != "." && tag != ".." && SAFE_TAG.matches(tag)

    /** 校验资产名安全且下载地址严格等于当前来源、当前 tag 的稳定地址，禁止任意 URL。 */
    internal fun isStableReleaseAsset(release: Release, asset: ReleaseAsset): Boolean {
        if (!isSafeTag(release.tagName)) return false
        val base = when (release.source) {
            UpdateSource.GITHUB -> "https://github.com/$REPO"
            UpdateSource.GITEE -> "https://gitee.com/$GITEE_REPO"
            UpdateSource.AUTO -> return false
        }
        if (!SAFE_ASSET_NAME.matches(asset.name) || asset.name == "." || asset.name == "..") return false
        return asset.downloadUrl == "$base/releases/download/${release.tagName}/${asset.name}"
    }

    /**
     * 是否有更新：远端 tag 高于 [current]；相同版本仅在 Windows 平台且 Release 带
     * 正数 [Release.winHotpatchBuild] 高于 [currentBuild] 时才提示。其他平台（Android、
     * iOS、macOS）绝不能因 Windows 热更元数据显示同版本更新；较低版本永不因 build 更大而提示。
     */
    fun isNewer(
        release: Release,
        current: String = CURRENT_VERSION,
        currentBuild: Int = currentRunningBuild(),
        platform: PlatformInfo = currentPlatform(),
    ): Boolean {
        val versionOrder = compareVersions(release.tagName, current)
        if (versionOrder != 0) return versionOrder > 0
        if (!platform.isWindows) return false
        val build = release.winHotpatchBuild ?: return false
        return build > 0 && build > currentBuild
    }

    /** 平台隔离的同版本热更判定入口，供协调器与设置页显式传入平台。 */
    fun isNewerForPlatform(
        release: Release,
        platform: PlatformInfo,
        current: String = CURRENT_VERSION,
        currentBuild: Int = currentRunningBuild(),
    ): Boolean {
        val patch = runningAndroidPatch?.takeIf {
            platform.family == PlatformFamily.Android && compareVersions(current, CURRENT_VERSION) == 0
        }
        if (patch == null) return isNewer(release, current, currentBuild, platform)
        // A higher signed sequence (including a withdrawal) can arrive under the same tag.
        return compareVersions(release.tagName, patch.version) > 0 || patch.nextAction(release, platform) != null
    }

    /**
     * 语义化版本比较：忽略 `v` 前缀，逐段比较点号数字；数字段相同则按后缀
     *（如 `-KMP`）做字典序。与原版 `String.compareTo` 相比能正确处理
     * `1.7.10` vs `1.7.9` 这类数字大小。
     *
     * @return 负数 a 旧于 b；0 相等；正数 a 新于 b。
     */
    fun compareVersions(a: String, b: String): Int {
        fun parts(v: String): Pair<List<Int>, String> {
            val noV = v.removePrefix("v")
            HOTFIX_VERSION.matchEntire(noV)?.let { match ->
                val number = match.groupValues[2].trimStart('0').ifEmpty { "0" }
                // Preserve the spelling for display, but compare Hotfix10 after Hotfix2.
                return match.groupValues[1].split('.').map { it.toIntOrNull() ?: 0 } to
                    ("Hotfix" + number.length.toString().padStart(10, '0') + number)
            }
            val core = noV.substringBefore('-')
            val suffix = noV.substringAfter('-', "")
            val nums = core.split('.').map { it.toIntOrNull() ?: 0 }
            return nums to suffix
        }
        val (numsA, suffixA) = parts(a)
        val (numsB, suffixB) = parts(b)
        val len = min(numsA.size, numsB.size)
        for (i in 0 until len) {
            if (numsA[i] != numsB[i]) return numsA[i].compareTo(numsB[i])
        }
        if (numsA.size != numsB.size) return numsA.size.compareTo(numsB.size)
        return suffixA.compareTo(suffixB)
    }
}
