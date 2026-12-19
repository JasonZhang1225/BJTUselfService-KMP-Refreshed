package team.bjtuss.bjtuselfservice.shared.feature.publicdata

/**
 * 正式公有后端（「交大自由行公有后端」flower-quotes-worker）的有序 HTTPS 域名列表。
 *
 * - 排在前面的自定义域名优先尝试（国内移动网络可直连）；
 * - 末尾始终保留 Cloudflare `workers.dev` 地址作为长期兜底（自定义域名到期不续费后自动降级）；
 * - 后续新增绑定到同一个 Worker 的备用域名时，只需把新 `https://<host>` 插在
 *   [PUBLIC_BACKEND_WORKERS_DEV_ORIGIN] 之前即可，所有公开接口会自动同步生效；
 * - 严禁写入测试 Worker（`bjtu-public-data-test` / `public-data-worker`）或明文 `http://` 地址。
 */
internal const val PUBLIC_BACKEND_CUSTOM_ORIGIN = "https://flower.myaiworkplatformzjg.xyz"
internal const val PUBLIC_BACKEND_WORKERS_DEV_ORIGIN = "https://flower-quotes-worker.zjgworkpsn.workers.dev"

internal val PUBLIC_BACKEND_ORIGINS: List<String> = listOf(
    PUBLIC_BACKEND_CUSTOM_ORIGIN,
    // 预留：后续增加绑在同一 Worker 上的新域名时，按优先级填在 workers.dev 兜底之前。
    PUBLIC_BACKEND_WORKERS_DEV_ORIGIN,
)

/** 将公有后端有序域名列表与指定接口路径拼成按顺序降级请求的完整 URL 列表。 */
internal fun publicBackendUrls(path: String): List<String> {
    val normalizedPath = if (path.startsWith("/")) path else "/$path"
    return PUBLIC_BACKEND_ORIGINS
        .map { it.trim().trimEnd('/') }
        .filter { it.isNotBlank() }
        .distinct()
        .map { origin -> "$origin$normalizedPath" }
}
