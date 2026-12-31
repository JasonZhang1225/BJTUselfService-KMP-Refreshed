package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.cleanup.CleanupPlatform
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRepository
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeStatus
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSchedulePresentation
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.home.LocalHomeSchedule
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetVariant
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.feature.theme.resolvePaletteScheme
import team.bjtuss.bjtuselfservice.shared.runtime.AppRuntime
import kotlin.time.Instant

/**
 * 新版客户端端到端实测（本地隔离 Worker 真实 HTTP）：
 * 未登录 MIS 启动直接拉取 V3 公开数据 → 圣诞/长津湖主题切换与 Compose 渲染 →
 * 管理员发布坏配置被拒且保留上次有效内容 → 非法 JSON/未知主题/缺时区/网络失败回退 →
 * 关闭主题、活动到期或管理员关闭活动后恢复原外观，且已保存的外观偏好未被覆盖。
 *
 * 需要本地 wrangler dev 实例；通过环境变量提供：
 * - BJTU_PUBLIC_DATA_LIVE_TEST=1（显式启用，默认由 JUnit 标记跳过）
 * - BJTU_PUBLIC_DATA_LIVE_BASE（如 http://127.0.0.1:8791）
 * - BJTU_PUBLIC_DATA_LIVE_ADMIN_TOKEN（默认 local-test-admin-token）
 * - BJTU_PUBLIC_DATA_V3_ARTIFACT_DIR（日志与渲染图输出目录）
 */
class PublicDataV3LiveE2ETest {
    private val cleanup = object : CleanupPlatform {
        override suspend fun clearPresentation(allLocalData: Boolean): Boolean = true
        override suspend fun clearManagedTemporaryFiles(): Boolean = true
        override suspend fun clearDeviceSettings(removeAgent: Boolean): Boolean = true
    }

    @Test
    fun liveEndToEndV3WorksWithoutLoginSwitchesThemesRecoversAndRestores() = runBlocking<Unit> {
        assumeTrue("设置 BJTU_PUBLIC_DATA_LIVE_TEST=1 后运行", System.getenv("BJTU_PUBLIC_DATA_LIVE_TEST") == "1")
        val base = System.getenv("BJTU_PUBLIC_DATA_LIVE_BASE")?.trim().orEmpty()
        require(base.isNotEmpty()) { "请配置隔离 Worker 的 BJTU_PUBLIC_DATA_LIVE_BASE" }
        val token = System.getenv("BJTU_PUBLIC_DATA_LIVE_ADMIN_TOKEN")?.trim()?.takeIf(String::isNotEmpty)
            ?: "local-test-admin-token"
        val artifactDir = File(
            System.getenv("BJTU_PUBLIC_DATA_V3_ARTIFACT_DIR")?.trim()?.takeIf(String::isNotEmpty)
                ?: "build/reports/public-data-v3-e2e",
        ).also { it.mkdirs() }

        val admin = LiveAdmin(base, token)
        val fixture = Json.parseToJsonElement(
            File(repoRoot(), "cloudflare/public-data-worker/config/public-data.v1.json").readText(),
        ).jsonObject
        val fixturePayload = buildJsonObject {
            put("origin", fixture.getValue("origin"))
            put("announcements", fixture.getValue("announcements"))
            put("holidays", fixture.getValue("holidays"))
            put("activities", fixture.getValue("activities"))
        }
        val switchedActivities = JsonArray(
            fixture.getValue("activities").jsonArray.map { element ->
                val obj = element.jsonObject
                val id = obj.getValue("id").jsonPrimitive.content
                JsonObject(
                    obj + ("priority" to JsonPrimitive(if (id.startsWith("christmas")) 10 else 20)),
                )
            },
        )
        val switchedPayload = buildJsonObject {
            put("origin", fixture.getValue("origin"))
            put("announcements", fixture.getValue("announcements"))
            put("holidays", fixture.getValue("holidays"))
            put("activities", switchedActivities)
        }
        val activitiesDisabledPayload = buildJsonObject {
            put("origin", fixture.getValue("origin"))
            put("announcements", fixture.getValue("announcements"))
            put("holidays", fixture.getValue("holidays"))
            put("activities", JsonArray(emptyList()))
        }

        val steps = mutableListOf<JsonObject>()
        fun step(name: String, details: JsonObject) {
            steps += buildJsonObject {
                put("step", name)
                put("details", details)
            }
            println("E2E STEP " + name + " -> " + details)
        }

        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { CacheDatabaseSql.Schema.create(it) }
        val cache = CacheStore(driver)
        val runtime = AppRuntime(Dispatchers.Unconfined, cleanup) { error("MIS transport must not be created") }
        val fetcher = LivePublicDataFetcher(base)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val platformScheme = lightColorScheme()
        val savedPreferences = AppPreferences(
            theme = "Light",
            dynamicColor = false,
            paletteId = "parliament",
            paletteVariant = MonetVariant.STANDARD,
            pureBlack = false,
        )

        try {
            cache.savePreferences(savedPreferences)
            assertEquals(savedPreferences, cache.preferences(), "测试起点应保存用户外观偏好")

            // 1) 未登录 MIS：不创建账号会话/传输层也能直接拉取 V3 公开数据。
            admin.putPublicData(fixturePayload)
            runtime.bindPublicDataSource(cache, fetcher)
            val repository = assertNotNull(runtime.publicDataSourceRepository)
            assertNull(runtime.session.value, "未登录时不应有账号会话")
            assertNull(runtime.currentAccount)
            val dueJob = assertNotNull(repository.refreshIfDue(scope), "启动即应刷新公开数据")
            dueJob.join()
            var state = repository.state.value
            val initialPayload = assertNotNull(state.payload, "未登录启动应成功拉取公开数据")
            assertEquals(2, state.announcements.size)
            assertEquals(4, state.holidays.size)
            assertEquals(2, state.activities.size)
            assertNull(state.failureReason)
            assertEquals(PublicDataOrigin.COMMUNITY, state.origin)
            assertNull(runtime.session.value, "拉取公开数据后仍不应创建账号会话")
            fun nowInside(): Instant = parseExplicitPublicDataTime("2026-12-18T16:00:00+08:00")!!
            fun atExpiry(): Instant = parseExplicitPublicDataTime("2026-12-28T00:00:00+08:00")!!
            step(
                "offline-unauthenticated-startup",
                buildJsonObject {
                    put("baseUrl", base)
                    put("sessionPresent", runtime.session.value != null)
                    put("revision", initialPayload.effectiveRevision())
                    put("announcements", initialPayload.announcements.size)
                    put("holidays", initialPayload.holidays.size)
                    put("activities", initialPayload.activities.size)
                    put("origin", initialPayload.origin)
                    put("usedLiveHttp", fetcher.liveFetchCount.get())
                },
            )

            // 2) 圣诞主题渲染（真实公开数据 + 已保存的用户色卡 parliament）
            val christmasView = publicDataActivityViewAt(state, nowInside())
            assertEquals("christmas-2026-test", christmasView.activity?.id)
            assertEquals(PublicDataActivityTheme.CHRISTMAS, christmasView.theme)
            assertTrue(christmasView.themeApplied)
            val christmasTexts = renderHomeAndCapture(artifactDir, "e2e-home-christmas-light.png", christmasView, false, "parliament")
            assertTrue(christmasTexts.contains(christmasView.activity!!.announcement), "圣诞活动公告应渲染；实际：$christmasTexts")
            assertTrue(christmasTexts.any { it.contains("圣诞") }, "圣诞主题胶囊应渲染；实际：$christmasTexts")
            assertTrue("关闭活动主题" in christmasTexts)
            val baseScheme = resolvePaletteScheme(platformScheme, "parliament", false, false, false)
            val christmasScheme = resolvePaletteScheme(
                platformScheme, "parliament", false, false, false,
                activityTheme = PublicDataActivityTheme.CHRISTMAS,
            )
            assertEquals(baseScheme.background, christmasScheme.background, "活动主题不得改壁纸/页面底色")
            assertEquals(baseScheme.surface, christmasScheme.surface, "活动主题不得改表面色")
            assertNotEquals(baseScheme.primary, christmasScheme.primary, "活动主题只应临时覆盖强调色")
            renderHomeAndCapture(artifactDir, "e2e-home-christmas-dark.png", christmasView, true, "parliament")
            step(
                "christmas-theme-render",
                buildJsonObject {
                    put("activityId", christmasView.activity!!.id)
                    put("theme", christmasView.theme!!.wireId)
                    put("decoration", christmasView.activity!!.decorationId)
                    put("screenshot", "e2e-home-christmas-light.png")
                    put("darkScreenshot", "e2e-home-christmas-dark.png")
                    put("savedPaletteBackgroundPreserved", baseScheme.background == christmasScheme.background)
                    put("accentChanged", baseScheme.primary != christmasScheme.primary)
                },
            )

            // 3) 管理员切换优先级 → 仓库刷新切换为长津湖主题并渲染
            val switchedResponse = admin.putPublicData(switchedPayload)
            val switchedRevision = switchedResponse.getValue("payload").jsonObject.getValue("revision").jsonPrimitive.content
            assertIs<PublicDataRefreshResult>(repository.refresh())
            state = repository.state.value
            assertNotEquals(initialPayload.effectiveRevision(), state.payload!!.effectiveRevision())
            assertEquals(switchedRevision, state.payload!!.effectiveRevision())
            val changjinhuView = publicDataActivityViewAt(state, nowInside())
            assertEquals("changjinhu-2026-test", changjinhuView.activity?.id)
            assertEquals(PublicDataActivityTheme.CHANGJINHU, changjinhuView.theme)
            assertTrue(changjinhuView.themeApplied)
            val changjinhuTexts = renderHomeAndCapture(artifactDir, "e2e-home-changjinhu-light.png", changjinhuView, false, "parliament")
            assertTrue(changjinhuTexts.contains(changjinhuView.activity!!.announcement), "长津湖活动公告应渲染；实际：$changjinhuTexts")
            assertTrue(changjinhuTexts.any { it.contains("长津湖纪念") }, "长津湖主题胶囊应渲染；实际：$changjinhuTexts")
            assertTrue("关闭活动主题" in changjinhuTexts)
            val changjinhuScheme = resolvePaletteScheme(
                platformScheme, "parliament", false, false, false,
                activityTheme = PublicDataActivityTheme.CHANGJINHU,
            )
            assertNotEquals(christmasScheme.primary, changjinhuScheme.primary, "两套活动主题应切换不同强调色")
            assertEquals(baseScheme.background, changjinhuScheme.background)
            renderHomeAndCapture(artifactDir, "e2e-home-changjinhu-dark.png", changjinhuView, true, "parliament")
            step(
                "switch-changjinhu-theme-render",
                buildJsonObject {
                    put("activityId", changjinhuView.activity!!.id)
                    put("theme", changjinhuView.theme!!.wireId)
                    put("decoration", changjinhuView.activity!!.decorationId)
                    put("revision", state.payload!!.effectiveRevision())
                    put("screenshot", "e2e-home-changjinhu-light.png")
                    put("darkScreenshot", "e2e-home-changjinhu-dark.png")
                    put("accentChangedFromChristmas", christmasScheme.primary != changjinhuScheme.primary)
                },
            )

            // 4) 真实 Worker 拒绝坏配置（非法 JSON / 未知主题 / 缺时区 / 未知字段 / 装饰不匹配），
            //    客户端刷新仍拿到上次有效内容；随后模拟绕过服务端的坏响应或网络失败也会回退。
            val revisionBeforeBad = state.payload!!.effectiveRevision()
            val badResults = buildJsonArray {
                val malformed = admin.call("PUT", "/admin/api/public-data", "{not-json")
                assertEquals(400, malformed.status)
                add(buildJsonObject { put("case", "malformed-json"); put("status", malformed.status); put("message", errorMessage(malformed.body)) })

                val unknownTheme = admin.call(
                    "PUT",
                    "/admin/api/public-data",
                    publicPayloadWithFirstActivity(switchedPayload, "themeId", "halloween").toString(),
                )
                assertEquals(400, unknownTheme.status)
                assertTrue(unknownTheme.body.contains("activities[0].themeId"), unknownTheme.body)
                add(buildJsonObject { put("case", "unknown-theme-id"); put("status", unknownTheme.status); put("message", errorMessage(unknownTheme.body)) })

                val missingZone = admin.call(
                    "PUT",
                    "/admin/api/public-data",
                    publicPayloadWithFirstActivity(switchedPayload, "startsAt", "2026-12-18T00:00:00").toString(),
                )
                assertEquals(400, missingZone.status)
                assertTrue(missingZone.body.contains("activities[0].startsAt"), missingZone.body)
                add(buildJsonObject { put("case", "missing-timezone"); put("status", missingZone.status); put("message", errorMessage(missingZone.body)) })

                val mismatched = admin.call(
                    "PUT",
                    "/admin/api/public-data",
                    publicPayloadWithFirstActivity(switchedPayload, "decorationId", "snow_mountain").toString(),
                )
                assertEquals(400, mismatched.status)
                assertTrue(mismatched.body.contains("activities[0].decorationId"), mismatched.body)
                add(buildJsonObject { put("case", "mismatched-decoration"); put("status", mismatched.status); put("message", errorMessage(mismatched.body)) })

                val extraField = admin.call(
                    "PUT",
                    "/admin/api/public-data",
                    publicPayloadWithFirstActivity(switchedPayload, "css", "body{}").toString(),
                )
                assertEquals(400, extraField.status)
                assertTrue(extraField.body.contains("activities[0].css"), extraField.body)
                add(buildJsonObject { put("case", "unknown-extra-field"); put("status", extraField.status); put("message", errorMessage(extraField.body)) })
            }
            assertIs<PublicDataRefreshResult>(repository.refresh())
            assertEquals(revisionBeforeBad, repository.state.value.payload!!.effectiveRevision(), "坏配置被拒后客户端仍保留上次有效内容")
            assertEquals(PublicDataActivityTheme.CHANGJINHU, publicDataActivityViewAt(repository.state.value, nowInside()).theme)
            step(
                "server-rejects-bad-config-and-keeps-last-valid",
                buildJsonObject {
                    put("cases", badResults)
                    put("revisionRetained", revisionBeforeBad)
                    put("liveFetchCount", fetcher.liveFetchCount.get())
                },
            )

            // 模拟绕过 Worker 的坏响应 / 网络失败：独立仓库保留上次有效内容，坏活动被丢弃不应用未知主题。
            val rogueDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { CacheDatabaseSql.Schema.create(it) }
            val rogueCache = CacheStore(rogueDriver)
            val rogueFetcher = LivePublicDataFetcher(base)
            val rogueRepository = PublicDataSourceRepository(rogueCache, rogueFetcher)
            try {
                assertIs<PublicDataRefreshResult.Updated>(rogueRepository.refresh())
                val rogueValid = assertNotNull(rogueRepository.state.value.payload)
                assertEquals(PublicDataActivityTheme.CHANGJINHU, publicDataActivityViewAt(rogueRepository.state.value, nowInside()).theme)
                val liveBody = rogueFetcher.lastBody!!

                // 非法 JSON：整份拒收，保留旧内容与主题。
                rogueFetcher.mode = "rogue"
                rogueFetcher.rogueBody = liveBody.replaceFirst("{", "{broken")
                rogueFetcher.rogueEtag = "\"rogue-bad-json\""
                val badJson = assertIs<PublicDataRefreshResult.Failure>(rogueRepository.refresh())
                assertTrue("JSON" in badJson.reason, badJson.reason)
                assertEquals(rogueValid, rogueRepository.state.value.payload)
                assertEquals(PublicDataActivityTheme.CHANGJINHU, publicDataActivityViewAt(rogueRepository.state.value, nowInside()).theme)

                // 未知主题 ID：非法活动被丢弃，不应用未知主题，可渲染的有效主题回退到较低优先级/原外观。
                rogueFetcher.rogueBody = liveBody
                    .replaceFirst("\"themeId\":\"changjinhu\"", "\"themeId\":\"halloween\"")
                rogueFetcher.rogueEtag = "\"rogue-unknown-theme\""
                val unknownThemeResult = rogueRepository.refresh()
                assertIs<PublicDataRefreshResult>(unknownThemeResult)
                val afterUnknown = assertNotNull(rogueRepository.state.value.payload)
                assertTrue(afterUnknown.activities.none { it.themeId == "halloween" }, "未知主题活动必须被丢弃")
                val unknownView = publicDataActivityViewAt(rogueRepository.state.value, nowInside())
                assertEquals("christmas-2026-test", unknownView.activity?.id)
                assertEquals(PublicDataActivityTheme.CHRISTMAS, unknownView.theme)

                // 缺时区：删掉 +08:00 的活动被丢弃，不生效，回退到有效活动。
                rogueFetcher.rogueBody = liveBody
                    .replaceFirst("\"startsAt\":\"2026-12-18T00:00:00+08:00\"", "\"startsAt\":\"2026-12-18T00:00:00\"")
                rogueFetcher.rogueEtag = "\"rogue-missing-zone\""
                assertIs<PublicDataRefreshResult>(rogueRepository.refresh())
                val afterMissingZone = assertNotNull(rogueRepository.state.value.payload)
                assertTrue(
                    afterMissingZone.activities.none { it.startsAt == "2026-12-18T00:00:00" },
                    "缺少明确时区的活动必须被丢弃",
                )
                val missingZoneView = publicDataActivityViewAt(rogueRepository.state.value, nowInside())
                assertEquals(PublicDataActivityTheme.CHANGJINHU, missingZoneView.theme)

                // 网络失败：连接被拒（127.0.0.1:1），保留当前有效内容。
                val beforeNetworkFailure = assertNotNull(rogueRepository.state.value.payload)
                rogueFetcher.mode = "network-failure"
                val networkFailure = assertIs<PublicDataRefreshResult.Failure>(rogueRepository.refresh())
                assertEquals("网络错误", networkFailure.reason)
                assertEquals(beforeNetworkFailure, rogueRepository.state.value.payload)
                assertEquals(PublicDataActivityTheme.CHANGJINHU, publicDataActivityViewAt(rogueRepository.state.value, nowInside()).theme)

                step(
                    "client-defensive-fallback",
                    buildJsonObject {
                        put("invalidJsonFailure", badJson.reason)
                        put("unknownThemeDropped", afterUnknown.activities.none { it.themeId == "halloween" })
                        put("unknownThemeFallback", unknownView.theme?.wireId ?: "none")
                        put("missingZoneDropped", afterMissingZone.activities.none { it.startsAt == "2026-12-18T00:00:00" })
                        put("missingZoneFallback", missingZoneView.theme?.wireId ?: "none")
                        put("networkFailureRetained", beforeNetworkFailure == rogueRepository.state.value.payload)
                        put("networkFailureReason", networkFailure.reason)
                    },
                )
            } finally {
                rogueCache.close()
                runCatching { rogueDriver.close() }
            }

            // 5) 用户关闭活动主题：恢复原外观但公告保留、可恢复；保存的外观偏好未改。
            state = repository.state.value
            val activeId = "changjinhu-2026-test"
            repository.dismissActivityTheme(activeId)
            val dismissedView = publicDataActivityViewAt(repository.state.value, nowInside())
            assertEquals(activeId, dismissedView.activity?.id)
            assertFalse(dismissedView.themeApplied)
            assertNull(dismissedView.theme)
            assertFalse(repository.state.value.dismissedActivityThemeIds.isEmpty())
            val dismissedTexts = renderHomeAndCapture(artifactDir, "e2e-home-dismissed-light.png", dismissedView, false, "parliament")
            assertTrue(dismissedTexts.contains(dismissedView.activity!!.announcement), "关闭主题后活动公告仍保留；实际：$dismissedTexts")
            assertEquals(
                baseScheme,
                resolvePaletteScheme(platformScheme, "parliament", false, false, false, activityTheme = dismissedView.theme),
                "关闭活动主题后外观必须完全恢复为用户已保存色卡",
            )
            step(
                "dismiss-theme-restores-appearance",
                buildJsonObject {
                    put("activityId", activeId)
                    put("themeApplied", dismissedView.themeApplied)
                    put("theme", dismissedView.theme?.wireId ?: "none")
                    put("announcementPreserved", dismissedTexts.contains(dismissedView.activity!!.announcement))
                    put("screenshot", "e2e-home-dismissed-light.png")
                    put("preferencesUnchanged", cache.preferences() == savedPreferences)
                },
            )
            repository.restoreActivityTheme(activeId)
            assertEquals(PublicDataActivityTheme.CHANGJINHU, publicDataActivityViewAt(repository.state.value, nowInside()).theme)

            // 6) 活动到期：按活动明确时区在 endsAt 边界立即结束，无需网络刷新。
            val expiredView = publicDataActivityViewAt(repository.state.value, atExpiry())
            assertNull(expiredView.activity)
            assertNull(expiredView.theme)
            assertFalse(expiredView.themeApplied)
            val expiredTexts = renderHomeAndCapture(artifactDir, "e2e-home-expired-light.png", expiredView, false, "parliament")
            assertFalse(expiredTexts.any { it.contains("关闭活动主题") || it.contains("活动主题") })
            assertFalse(expiredTexts.any { it.contains("长津湖") || it.contains("圣诞") })
            assertEquals(
                baseScheme,
                resolvePaletteScheme(platformScheme, "parliament", false, false, false, activityTheme = expiredView.theme),
            )
            step(
                "activity-expiry-restores-appearance",
                buildJsonObject {
                    put("now", "2026-12-28T00:00:00+08:00")
                    put("activityPresent", expiredView.activity != null)
                    put("theme", expiredView.theme?.wireId ?: "none")
                    put("screenshot", "e2e-home-expired-light.png")
                    put("preferencesUnchanged", cache.preferences() == savedPreferences)
                },
            )

            // 7) 管理员关闭全部活动：刷新后主题恢复原外观，公告照常展示，偏好未被覆盖。
            admin.putPublicData(activitiesDisabledPayload)
            assertIs<PublicDataRefreshResult>(repository.refresh())
            val disabledView = publicDataActivityViewAt(repository.state.value, nowInside())
            assertNull(disabledView.activity)
            assertNull(disabledView.theme)
            assertEquals(2, repository.state.value.announcements.size, "关闭活动后公告仍保留")
            val disabledTexts = renderHomeAndCapture(artifactDir, "e2e-home-activities-disabled-light.png", disabledView, false, "parliament")
            assertFalse(disabledTexts.any { it.contains("关闭活动主题") })
            assertEquals(cache.preferences(), savedPreferences, "所有活动主题流程结束后已保存外观偏好必须原样保留")
            assertEquals(savedPreferences.theme, cache.preferences().theme)
            assertEquals(savedPreferences.paletteId, cache.preferences().paletteId)
            assertEquals(savedPreferences.dynamicColor, cache.preferences().dynamicColor)
            assertEquals(savedPreferences.pureBlack, cache.preferences().pureBlack)
            step(
                "admin-disables-activities-restores-appearance",
                buildJsonObject {
                    put("activities", repository.state.value.activities.size)
                    put("announcementsPreserved", repository.state.value.announcements.size)
                    put("theme", disabledView.theme?.wireId ?: "none")
                    put("screenshot", "e2e-home-activities-disabled-light.png")
                    put("preferencesUnchanged", cache.preferences() == savedPreferences)
                    put("savedPaletteId", cache.preferences().paletteId)
                    put("savedTheme", cache.preferences().theme)
                },
            )
        } finally {
            // 恢复本地 Worker 初始公开数据；不触碰 V1/V2 台词池 key。
            runCatching { admin.putPublicData(fixturePayload) }
            val report = buildJsonObject {
                put("base", base)
                put("live", true)
                put("finishedAt", Instant.fromEpochMilliseconds(System.currentTimeMillis()).toString())
                put("steps", JsonArray(steps))
            }
            File(artifactDir, "live-client-e2e-report.json").writeText(Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), report))
            scope.cancel()
            runtime.close()
            cache.close()
            runCatching { driver.close() }
        }
    }

    private fun publicPayloadWithFirstActivity(
        payload: JsonObject,
        field: String,
        value: String,
    ): JsonObject = buildJsonObject {
        for ((key, element) in payload) {
            if (key != "activities") {
                put(key, element)
                continue
            }
            val activities = element.jsonArray
            val first = JsonObject(activities.first().jsonObject + (field to JsonPrimitive(value)))
            put(key, JsonArray(listOf(first) + activities.drop(1)))
        }
    }

    private fun errorMessage(body: String): String =
        runCatching { Json.parseToJsonElement(body).jsonObject.getValue("message").jsonPrimitive.content }
            .getOrElse { body.take(200) }

    private fun repoRoot(): File {
        val cwd = File("").absoluteFile
        return generateSequence(cwd) { it.parentFile }.first { File(it, "AGENTS.md").isFile }
    }

    private fun renderHomeAndCapture(
        artifactDir: File,
        fileName: String,
        view: PublicDataActivityView,
        dark: Boolean,
        paletteId: String?,
    ): List<String> {
        var texts: List<String> = emptyList()
        SwingUtilities.invokeAndWait {
            val schedule = HomeSchedulePresentation(
                courses = emptyList(),
                supplementalCourses = emptyList(),
                currentWeek = 14,
                today = LocalDate(2026, 12, 18),
            )
            val scene = ImageComposeScene(
                width = 430,
                height = 1000,
                density = Density(1f),
                coroutineContext = Dispatchers.Unconfined,
            ) {
                PlatformAppTheme(
                    useDarkTheme = dark,
                    dynamicColorEnabled = false,
                    paletteId = paletteId,
                    activityTheme = view.theme,
                ) {
                    CompositionLocalProvider(LocalHomeSchedule provides schedule) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                            HomeWorkspace(
                                model = HomeScreenModel(object : HomeStatusRepository {
                                    override fun load(): HomeStatus? = null
                                    override suspend fun refresh(): HomeStatusRefreshResult =
                                        HomeStatusRefreshResult.Success(HomeStatus("0", "100", "100"))
                                }),
                                platform = PlatformInfo(PlatformFamily.Android, "Android 16"),
                                expanded = false,
                                homework = emptyList(),
                                exams = emptyList(),
                                phyVlabEvents = emptyList(),
                                currentWeek = 14,
                                now = LocalDateTime(2026, 12, 18, 10, 0),
                                timeZone = TimeZone.of("Asia/Shanghai"),
                                isAgendaLoading = false,
                                onOpenMailbox = {},
                                onOpenHomework = {},
                                onOpenExams = {},
                                changes = emptyList(),
                                onClearAllChanges = {},
                                onClearChangeDomain = {},
                                onOpenChangeDomain = {},
                                hasCachedAgenda = true,
                                hasCourseSchedule = true,
                                publicDataActivity = view.activity,
                                publicDataActivityThemeApplied = view.themeApplied,
                            )
                        }
                    }
                }
            }
            try {
                var time = 1_000_000_000L
                repeat(20) {
                    scene.render(time).close()
                    time += 16_000_000L
                }
                texts = nodes(scene).flatMap { node ->
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                }
                val data = assertNotNull(scene.render(3_000_000_000L).use { it.encodeToData(EncodedImageFormat.PNG) })
                try {
                    val file = File(artifactDir, fileName)
                    file.parentFile?.mkdirs()
                    file.writeBytes(data.bytes)
                    assertTrue(file.length() > 1000L, "渲染截图应非空：$fileName")
                } finally {
                    data.close()
                }
            } finally {
                scene.close()
            }
        }
        return texts
    }

    private fun nodes(scene: ImageComposeScene): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    /** 测试专用实时取数器：直接 HTTP 请求本地隔离 Worker，保持与真实客户端一致的 ETag/状态映射。 */
    private class LivePublicDataFetcher(private val baseUrl: String) : PublicDataSourceFetcher {
        private val client: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
        @Volatile var mode: String = "live"
        @Volatile var rogueBody: String? = null
        @Volatile var rogueEtag: String? = null
        @Volatile var lastBody: String? = null
        val liveFetchCount = java.util.concurrent.atomic.AtomicInteger(0)

        override suspend fun fetch(etag: String?): PublicDataSourceFetchResult = when (mode) {
            "rogue" -> PublicDataSourceFetchResult.Updated(rogueBody!!, rogueEtag)
            "network-failure" -> withContext(Dispatchers.IO) {
                try {
                    val failing = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500)).build()
                    val req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:1/v3/public-data.json"))
                        .timeout(Duration.ofMillis(800))
                        .GET()
                        .build()
                    failing.send(req, HttpResponse.BodyHandlers.ofString())
                    PublicDataSourceFetchResult.Failure("意外连上 127.0.0.1:1")
                } catch (_: Exception) {
                    PublicDataSourceFetchResult.Failure("网络错误")
                }
            }
            else -> withContext(Dispatchers.IO) {
                liveFetchCount.incrementAndGet()
                val builder = HttpRequest.newBuilder(URI.create("$baseUrl/v3/public-data.json"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/json")
                if (etag != null) builder.header("If-None-Match", etag)
                try {
                    val response = client.send(builder.GET().build(), HttpResponse.BodyHandlers.ofString())
                    val responseEtag = response.headers().firstValue("ETag").orElse(null)?.takeIf(String::isNotBlank)
                    when {
                        response.statusCode() == 304 -> PublicDataSourceFetchResult.NotModified(responseEtag ?: etag)
                        response.statusCode() in 200..299 -> {
                            lastBody = response.body()
                            PublicDataSourceFetchResult.Updated(response.body(), responseEtag)
                        }
                        else -> PublicDataSourceFetchResult.Failure("HTTP " + response.statusCode())
                    }
                } catch (_: Exception) {
                    PublicDataSourceFetchResult.Failure("网络错误")
                }
            }
        }
    }

    private class LiveAdmin(private val baseUrl: String, private val token: String) {
        private val client: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
        data class Result(val status: Int, val body: String)

        fun call(method: String, path: String, body: String? = null): Result {
            val builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer $token")
            if (body != null) builder.header("Content-Type", "application/json")
            val publisher = if (body != null) HttpRequest.BodyPublishers.ofString(body) else HttpRequest.BodyPublishers.noBody()
            val response = client.send(builder.method(method, publisher).build(), HttpResponse.BodyHandlers.ofString())
            return Result(response.statusCode(), response.body())
        }

        fun putPublicData(payload: JsonObject): JsonObject {
            val result = call("PUT", "/admin/api/public-data", payload.toString())
            assertEquals(200, result.status, "发布公开数据失败：" + result.body)
            return Json.parseToJsonElement(result.body).jsonObject
        }
    }
}
