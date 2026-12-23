package team.bjtuss.bjtuselfservice.shared.cleanup

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.Path
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteAgentConfig
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteAgentStore
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.JvmAesCacheValueProtector
import team.bjtuss.bjtuselfservice.shared.cache.PlaintextCacheValueProtector
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.domain.grade.Grade
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackRecoveryAccess
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackTask
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackTaskPhase
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackTaskStore
import team.bjtuss.bjtuselfservice.shared.feature.courseware.StoredPlaybackTask
import team.bjtuss.bjtuselfservice.shared.files.StreamingDestinationResult
import team.bjtuss.bjtuselfservice.shared.media.MediaWorkDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StorageMaintenanceTest {
    private val noOpPlatform = object : CleanupPlatform {
        override suspend fun clearPresentation(allLocalData: Boolean) = true
        override suspend fun clearManagedTemporaryFiles() = true
        override suspend fun clearDeviceSettings(removeAgent: Boolean) = true
    }

    @Test
    fun scanClassifiesCurrentOtherPlaybackTemporaryWidgetAndReadOnlyData() = runBlocking {
        val root = Files.createTempDirectory("storage-scan-fixture-").toFile()
        try {
            val database = root.resolve("cache.db").apply { writeText("x".repeat(5000)) }
            val preview = root.resolve("bjtu-preview-one").apply { mkdirs() }.resolve("preview.bin").apply { writeText("12345") }
            val widget = root.resolve("course-widget.json").apply { writeText("abc") }
            val currentPlayback = root.resolve("current/work").apply { mkdirs() }.resolve("segment").apply { writeText("1234567") }
            val otherPlayback = root.resolve("other/work").apply { mkdirs() }.resolve("segment").apply { writeText("1234567890123") }
            val exported = root.resolve("user-exports").apply { mkdirs() }.resolve("lesson.mp4").apply { writeText("must-not-be-scanned") }
            withCache { cache, _ ->
                cache.replaceGrades(CURRENT, listOf(grade("current")))
                cache.replaceGrades(OTHER, listOf(grade("other")))
                cache.putMetadata(CURRENT, "agent.assignment_details.v1", "current-detail")
                cache.putMetadata(OTHER, "agent.assignment_details.v1", "other-detail")
                cache.putMetadata(CURRENT, "homework_filter_courses", "retained-current")
                RemoteAgentStore(cache).saveConfig(RemoteAgentConfig(
                    enabled = true,
                    siteUrl = "https://example.invalid",
                    deviceId = "fixture-device",
                    accountBindingId = "fixture-binding",
                    accountScope = CURRENT,
                    consentAtEpochSeconds = 1L,
                ))
                val snapshot = cache.storageSnapshot()
                val service = service(cache, StoragePaths(
                    databaseFiles = listOf(Path(database.absolutePath)),
                    playbackRoots = listOf(
                        StoragePlaybackRoot(CURRENT, Path(currentPlayback.parentFile.absolutePath), persistent = true),
                        StoragePlaybackRoot(OTHER, Path(otherPlayback.parentFile.absolutePath), persistent = true),
                    ),
                    temporaryRoots = listOf(StorageTemporaryRoot(Path(root.absolutePath), setOf("bjtu-preview-"))),
                    widgetFiles = listOf(Path(widget.absolutePath)),
                ))

                val result = service.scan()
                val reports = result.categories.associateBy { it.category }
                // 数据库文件与离线记录合成一类：字节按 db 实测，记录内容只在 detail 里说明。
                assertEquals(database.length() - otherRecordBytes(reports, snapshot), reports.getValue(StorageCategory.DATABASE_AND_RECORDS).bytes)
                assertTrue(reports.getValue(StorageCategory.DATABASE_AND_RECORDS).detail.contains("条记录"))
                assertEquals(
                    snapshot.accounts.getValue(OTHER).bytes + snapshot.accounts.getValue(OTHER).assignmentDetailBytes + 13L,
                    reports.getValue(StorageCategory.OTHER_ACCOUNTS).bytes,
                )
                assertEquals(13L, reports.getValue(StorageCategory.OTHER_ACCOUNTS).clearableBytes - snapshot.accounts.getValue(OTHER).clearableBytes - snapshot.accounts.getValue(OTHER).assignmentDetailBytes)
                assertEquals(7L, reports.getValue(StorageCategory.PLAYBACK_WORK).bytes)
                assertEquals(5L, reports.getValue(StorageCategory.PREVIEWS_TEMP).bytes)
                assertEquals(3L, reports.getValue(StorageCategory.WIDGET).bytes)
                assertEquals(0L, reports.getValue(StorageCategory.SAVED_PLAYBACK).bytes)
                assertTrue(reports.getValue(StorageCategory.SAVED_PLAYBACK).readOnly)
                assertTrue(reports.getValue(StorageCategory.REMOTE_AGENT).readOnly)
                assertTrue(reports.getValue(StorageCategory.REMOTE_AGENT).detail.contains("已配对"))
                assertEquals(database.length(), result.databaseFileBytes)
                assertEquals(10, result.categories.size)
                // 三段互斥可加总：合计 = 应用 + 数据 + 缓存 = 各分类之和。
                assertEquals(result.appBytes + result.dataBytes + result.cacheBytes, result.totalBytes)
                assertEquals(result.categories.sumOf { it.bytes }, result.totalBytes)
                assertEquals(result.bytesIn(StorageSection.APP), result.appBytes)
                assertEquals(result.bytesIn(StorageSection.DATA), result.dataBytes)
                assertEquals(result.bytesIn(StorageSection.CACHE), result.cacheBytes)
                assertTrue(result.unaccountedBytes >= 0L)
                assertTrue(reports.getValue(StorageCategory.APP_BUNDLE).readOnly)
                assertTrue(reports.getValue(StorageCategory.SYSTEM_CACHE).readOnly)
                assertTrue(reports.getValue(StorageCategory.OTHER_APP_DATA).readOnly)
                assertFalse(StorageCategory.OTHER_ACCOUNTS in result.defaultCleanupCategories)
                assertFalse(StorageCategory.SAVED_PLAYBACK in result.defaultCleanupCategories)
                assertFalse(StorageCategory.REMOTE_AGENT in result.defaultCleanupCategories)
                assertFalse(StorageCategory.APP_BUNDLE in result.defaultCleanupCategories)
                assertFalse(StorageCategory.SYSTEM_CACHE in result.defaultCleanupCategories)
                assertFalse(StorageCategory.OTHER_APP_DATA in result.defaultCleanupCategories)
                assertTrue(StorageCategory.PREVIEWS_TEMP in result.defaultCleanupCategories)
                assertTrue(exported.isFile)
                assertTrue(preview.isFile)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun encryptedDatabaseStatsStillClassifyAccountScopes() = runBlocking {
        withCache(JvmAesCacheValueProtector(ByteArray(32) { it.toByte() })) { cache, _ ->
            cache.replaceGrades(CURRENT, listOf(grade("current")))
            cache.replaceGrades(OTHER, listOf(grade("other")))
            cache.putMetadata(CURRENT, "agent.assignment_details.v1", "detail")
            val snapshot = cache.storageSnapshot()
            assertEquals(setOf(CURRENT, OTHER), snapshot.accounts.keys)
            assertTrue(snapshot.accounts.getValue(CURRENT).assignmentDetailBytes > 0L)
            assertTrue(snapshot.accounts.getValue(OTHER).bytes > 0L)
        }
    }

    @Test
    fun scanCanBeCancelledBetweenDirectoryRoots() = runBlocking {
        val root = Files.createTempDirectory("storage-cancel-fixture-").toFile()
        try {
            val first = root.resolve("bjtu-preview-first").apply { mkdirs() }.resolve("a").apply { writeText("a") }
            val second = root.resolve("bjtu-preview-second").apply { mkdirs() }.resolve("b").apply { writeText("b") }
            val paths = StoragePaths(temporaryRoots = listOf(
                StorageTemporaryRoot(Path(first.parentFile.absolutePath), setOf("bjtu-preview-")),
                StorageTemporaryRoot(Path(second.parentFile.absolutePath), setOf("bjtu-preview-")),
            ))
            withCache { cache, _ ->
                val service = service(cache, paths)
                lateinit var job: kotlinx.coroutines.Job
                job = launch(start = CoroutineStart.LAZY) {
                    service.scan { job.cancel() }
                }
                job.start()
                job.join()
                assertTrue(job.isCancelled)
                assertTrue(first.isFile)
                assertTrue(second.isFile)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun clearingPlaybackSkipsRegisteredLiveTaskAndNeverTouchesExport() = runBlocking {
        val root = Files.createTempDirectory("storage-live-fixture-").toFile()
        val liveId = "t123-0"
        try {
            val store = MemoryStore(Path(root.resolve("work").absolutePath), listOf(
                StoredPlaybackTask(PlaybackTask(liveId, "fixture", "live", emptyList(), false, PlaybackTaskPhase.DOWNLOADING)),
                StoredPlaybackTask(PlaybackTask("t123-1", "fixture", "done", emptyList(), false, PlaybackTaskPhase.DONE)),
            ))
            val liveFile = root.resolve("work/$liveId/segment").apply { parentFile.mkdirs(); writeText("live") }
            val doneFile = root.resolve("work/t123-1/segment").apply { parentFile.mkdirs(); writeText("done") }
            val exported = root.resolve("exports/lesson.mp4").apply { parentFile.mkdirs(); writeText("export") }
            val recovery = object : PlaybackRecoveryAccess {
                override fun storeFor(accountScope: String) = store
                override suspend fun restoreDestination(token: String, displayName: String): StreamingDestinationResult =
                    error("No export destination may be opened")
            }
            MediaWorkDirectory.markLive(liveId, store.workRoot)
            withCache { cache, _ ->
                val service = service(cache, StoragePaths(
                    playbackRoots = listOf(StoragePlaybackRoot(CURRENT, Path(root.absolutePath), persistent = true)),
                ), recovery)
                assertEquals(1, service.scan().livePlaybackTaskCount)
                val result = service.clear(setOf(StorageCategory.PLAYBACK_WORK))
                assertTrue(result.succeeded)
                assertEquals(1, result.skippedLiveTaskCount)
                assertTrue(liveFile.isFile)
                assertFalse(doneFile.exists())
                assertEquals("export", exported.readText())
                assertEquals(listOf(liveId), store.records.map { it.task.id })
            }
        } finally {
            MediaWorkDirectory.markFinished(liveId)
            root.deleteRecursively()
        }
    }

    @Test
    fun temporaryCleanupDoesNotFollowSymlinkOrTouchUnmatchedExportDirectory() = runBlocking {
        val root = Files.createTempDirectory("storage-export-fixture-").toFile()
        try {
            val temporary = root.resolve("tmp").apply { mkdirs() }
            val preview = temporary.resolve("bjtu-preview-one").apply { mkdirs() }.resolve("a").apply { writeText("preview") }
            val export = root.resolve("my-export").apply { mkdirs() }.resolve("lesson.mp4").apply { writeText("export") }
            val unmatched = temporary.resolve("my-export").apply { mkdirs() }.resolve("lesson.mp4").apply { writeText("keep") }
            Files.createSymbolicLink(temporary.toPath().resolve("bjtu-preview-link"), export.parentFile.toPath())
            withCache { cache, _ ->
                val service = service(cache, StoragePaths(
                    temporaryRoots = listOf(StorageTemporaryRoot(Path(temporary.absolutePath), setOf("bjtu-preview-"))),
                ))
                val scanned = service.scan().categories.single { it.category == StorageCategory.PREVIEWS_TEMP }
                assertEquals(7L, scanned.bytes)
                assertTrue(service.clear(setOf(StorageCategory.PREVIEWS_TEMP)).succeeded)
                assertFalse(preview.exists())
                assertEquals("export", export.readText())
                assertEquals("keep", unmatched.readText())
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun temporaryPrefixMatchesExactChildNameInScanAndCleanup() = runBlocking {
        val root = Files.createTempDirectory("storage-prefix-fixture-").toFile()
        try {
            val temporary = root.resolve("tmp").apply { mkdirs() }
            val exact = temporary.resolve("bjtu-preview-").apply { mkdirs() }.resolve("a").apply { writeText("preview") }
            val prefixed = temporary.resolve("bjtu-preview-two").apply { mkdirs() }.resolve("b").apply { writeText("ab") }
            val unmatched = temporary.resolve("my-export").apply { mkdirs() }.resolve("c").apply { writeText("keep") }
            withCache { cache, _ ->
                val service = service(cache, StoragePaths(
                    temporaryRoots = listOf(StorageTemporaryRoot(Path(temporary.absolutePath), setOf("bjtu-preview-"))),
                ))
                val scanned = service.scan().categories.single { it.category == StorageCategory.PREVIEWS_TEMP }
                assertEquals(9L, scanned.bytes)
                assertTrue(service.clear(setOf(StorageCategory.PREVIEWS_TEMP)).succeeded)
                assertFalse(exact.exists())
                assertFalse(prefixed.exists())
                assertEquals("keep", unmatched.readText())
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun otherAccountCleanupIsExplicitAndLeavesCurrentAccountAndExportsAlone() = runBlocking {
        val root = Files.createTempDirectory("storage-other-fixture-").toFile()
        try {
            val currentWork = root.resolve("current/work").apply { mkdirs() }.resolve("segment").apply { writeText("current") }
            val otherWork = root.resolve("other/work").apply { mkdirs() }.resolve("segment").apply { writeText("other") }
            val exported = root.resolve("exports/lesson.mp4").apply { parentFile.mkdirs(); writeText("export") }
            val otherStore = MemoryStore(Path(root.resolve("other/work").absolutePath), listOf(
                StoredPlaybackTask(PlaybackTask("t123-2", "fixture", "done", emptyList(), false, PlaybackTaskPhase.DONE)),
            ))
            val recovery = object : PlaybackRecoveryAccess {
                override fun storeFor(accountScope: String) = otherStore
                override suspend fun restoreDestination(token: String, displayName: String): StreamingDestinationResult =
                    error("No export destination may be opened")
            }
            withCache { cache, _ ->
                cache.replaceGrades(CURRENT, listOf(grade("current")))
                cache.replaceGrades(OTHER, listOf(grade("other")))
                val service = service(cache, StoragePaths(playbackRoots = listOf(
                    StoragePlaybackRoot(CURRENT, Path(currentWork.parentFile.absolutePath), persistent = true),
                    StoragePlaybackRoot(OTHER, Path(otherWork.parentFile.absolutePath), persistent = true),
                )), recovery)
                assertTrue(service.clear(setOf(StorageCategory.OTHER_ACCOUNTS)).succeeded)
                assertEquals(1, cache.grades(CURRENT).size)
                assertTrue(cache.grades(OTHER).isEmpty())
                assertTrue(currentWork.isFile)
                assertFalse(otherWork.exists())
                assertEquals("export", exported.readText())
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun databaseCleanupFailureRollsBackAndKeepsOriginalRows() = runBlocking {
        withCache { cache, driver ->
            cache.replaceGrades(CURRENT, listOf(grade("current")))
            val before = cache.grades(CURRENT)
            driver.execute(null, """
                CREATE TRIGGER reject_storage_delete BEFORE DELETE ON grade_cache
                BEGIN SELECT RAISE(ABORT, 'fixture storage deletion failure'); END;
            """.trimIndent(), 0).value
            val service = service(cache, StoragePaths())
            val result = service.clear(setOf(StorageCategory.DATABASE_AND_RECORDS))
            assertFalse(result.succeeded)
            assertEquals(setOf(StorageCategory.DATABASE_AND_RECORDS), result.failedCategories)
            assertEquals(before, cache.grades(CURRENT))
        }
    }

    @Test
    fun mergedDatabaseCategoryClearsRecordsAndDetailsTogetherAndKeepsOtherAccounts() = runBlocking {
        withCache { cache, _ ->
            cache.replaceGrades(CURRENT, listOf(grade("current")))
            cache.putMetadata(CURRENT, "agent.assignment_details.v1", "current-detail")
            cache.putMetadata(CURRENT, "homework_filter_courses", "retained")
            cache.putMetadata(OTHER, "agent.assignment_details.v1", "other-detail")
            val service = service(cache, StoragePaths())
            // 文件与记录已合成一类：清理它等于整份当前账号离线缓存，其他账号仍需单独选择。
            assertTrue(service.clear(setOf(StorageCategory.DATABASE_AND_RECORDS)).succeeded)
            assertTrue(cache.grades(CURRENT).isEmpty())
            assertEquals("retained", cache.metadata(CURRENT, "homework_filter_courses"))
            assertNull(cache.metadata(CURRENT, "agent.assignment_details.v1"))
            assertEquals("other-detail", cache.metadata(OTHER, "agent.assignment_details.v1"))
        }
    }

    @Test
    fun readOnlyCategoriesNeverEnterCleanup() = runBlocking {
        withCache { cache, _ ->
            cache.replaceGrades(CURRENT, listOf(grade("current")))
            val service = service(cache, StoragePaths())
            val readOnly = StorageCategory.entries.filter { it.readOnlyCategory }.toSet()
            assertTrue(readOnly.containsAll(setOf(
                StorageCategory.APP_BUNDLE,
                StorageCategory.SAVED_PLAYBACK,
                StorageCategory.REMOTE_AGENT,
                StorageCategory.SYSTEM_CACHE,
                StorageCategory.OTHER_APP_DATA,
            )))
            assertTrue(service.clear(readOnly).succeeded)
            assertEquals(1, cache.grades(CURRENT).size)
        }
    }

    @Test
    fun sectionTotalsAreMutuallyExclusiveAndUnaccountedStaysNonNegative() = runBlocking {
        val root = Files.createTempDirectory("storage-sections-fixture-").toFile()
        try {
            val app = root.resolve("app").apply { mkdirs() }.resolve("bundle.bin").apply { writeText("a".repeat(1000)) }
            val data = root.resolve("data").apply { mkdirs() }
            val database = data.resolve("cache.db").apply { writeText("d".repeat(200)) }
            data.resolve("other.bin").apply { writeText("o".repeat(300)) }
            val cache = root.resolve("cache").apply { mkdirs() }
            cache.resolve("webview.bin").apply { writeText("c".repeat(50)) }
            withCache { cacheStore, _ ->
                val service = StorageMaintenanceService(
                    cache = cacheStore,
                    currentAccountScope = CURRENT,
                    platform = noOpPlatform,
                    pathsProvider = { StoragePaths(databaseFiles = listOf(Path(database.absolutePath))) },
                    containersProvider = {
                        StorageContainers(
                            appRoots = listOf(Path(app.parentFile.absolutePath)),
                            dataRoots = listOf(Path(data.absolutePath)),
                            cacheRoots = listOf(Path(cache.absolutePath)),
                            source = StorageMeasureSource.FILE_MEASURED,
                        )
                    },
                    nowMillis = { 1_700_000_000_000L },
                )
                val result = service.scan()
                val reports = result.categories.associateBy { it.category }
                assertEquals(1000L, result.appBytes)
                assertEquals(500L, result.dataBytes)
                assertEquals(50L, result.cacheBytes)
                assertEquals(200L, reports.getValue(StorageCategory.DATABASE_AND_RECORDS).bytes)
                assertEquals(300L, reports.getValue(StorageCategory.OTHER_APP_DATA).bytes)
                assertEquals(50L, reports.getValue(StorageCategory.SYSTEM_CACHE).bytes)
                assertEquals(1550L, result.totalBytes)
                assertEquals(result.categories.sumOf { it.bytes }, result.totalBytes)
                assertEquals(0L, result.unaccountedBytes)
            }

            // 量不到容器时也不能出现负的「未归类」，分类之和仍等于合计。
            withCache { cacheStore, _ ->
                val service = StorageMaintenanceService(
                    cache = cacheStore,
                    currentAccountScope = CURRENT,
                    platform = noOpPlatform,
                    pathsProvider = { StoragePaths(databaseFiles = listOf(Path(database.absolutePath))) },
                    containersProvider = { StorageContainers() },
                    nowMillis = { 1_700_000_000_000L },
                )
                val result = service.scan()
                assertEquals(200L, result.dataBytes)
                assertEquals(0L, result.categories.single { it.category == StorageCategory.OTHER_APP_DATA }.bytes)
                assertTrue(result.unaccountedBytes >= 0L)
                assertEquals(result.categories.sumOf { it.bytes }, result.totalBytes)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun currentAccountCacheCleanupReturningFalseMarksDatabaseCategoryFailed() = runBlocking {
        withCache { cache, _ ->
            var attempts = 0
            val service = StorageMaintenanceService(
                cache = cache,
                currentAccountScope = CURRENT,
                platform = noOpPlatform,
                clearCurrentAccountCache = {
                    attempts++
                    false
                },
                pathsProvider = { StoragePaths() },
                nowMillis = { 1_700_000_000_000L },
            )

            val result = service.clear(setOf(StorageCategory.DATABASE_AND_RECORDS))

            assertEquals(1, attempts)
            assertFalse(result.succeeded)
            assertEquals(setOf(StorageCategory.DATABASE_AND_RECORDS), result.failedCategories)
        }
    }

    @Test
    fun temporaryCleanupReturningFalseMarksPreviewsCategoryFailed() = runBlocking {
        val root = Files.createTempDirectory("storage-temp-failure-fixture-").toFile()
        try {
            val temporary = root.resolve("tmp").apply { mkdirs() }
            val preview = temporary.resolve("bjtu-preview-one").apply { mkdirs() }
                .resolve("a").apply { writeText("preview") }
            withCache { cache, _ ->
                var attempts = 0
                val service = StorageMaintenanceService(
                    cache = cache,
                    currentAccountScope = CURRENT,
                    platform = noOpPlatform,
                    pathsProvider = {
                        StoragePaths(temporaryRoots = listOf(
                            StorageTemporaryRoot(Path(temporary.absolutePath), setOf("bjtu-preview-")),
                        ))
                    },
                    deleteTemporaryCandidate = {
                        attempts++
                        false
                    },
                    nowMillis = { 1_700_000_000_000L },
                )

                val result = service.clear(setOf(StorageCategory.PREVIEWS_TEMP))

                assertEquals(1, attempts)
                assertFalse(result.succeeded)
                assertEquals(setOf(StorageCategory.PREVIEWS_TEMP), result.failedCategories)
                assertTrue(preview.isFile)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun currentAccountPlaybackCleanupReturningFalseMarksPlaybackCategoryFailed() = runBlocking {
        val store = FailingPlaybackStore(Path("fixture-current-playback-work"))
        val requestedScopes = mutableListOf<String>()
        val recovery = object : PlaybackRecoveryAccess {
            override fun storeFor(accountScope: String): PlaybackTaskStore {
                requestedScopes += accountScope
                return store
            }

            override suspend fun restoreDestination(token: String, displayName: String): StreamingDestinationResult =
                error("No export destination may be opened")
        }
        withCache { cache, _ ->
            val service = StorageMaintenanceService(
                cache = cache,
                currentAccountScope = CURRENT,
                platform = noOpPlatform,
                playbackRecovery = recovery,
                pathsProvider = {
                    StoragePaths(playbackRoots = listOf(
                        StoragePlaybackRoot(CURRENT, Path("fixture-current-playback-root"), persistent = true),
                    ))
                },
                nowMillis = { 1_700_000_000_000L },
            )

            val result = service.clear(setOf(StorageCategory.PLAYBACK_WORK))

            assertEquals(listOf(CURRENT), requestedScopes)
            assertEquals(1, store.loadCount)
            assertFalse(result.succeeded)
            assertEquals(setOf(StorageCategory.PLAYBACK_WORK), result.failedCategories)
        }
    }

    @Test
    fun otherAccountPlaybackCleanupReturningFalseMarksOtherAccountsCategoryFailed() = runBlocking {
        val store = FailingPlaybackStore(Path("fixture-other-playback-work"))
        val requestedScopes = mutableListOf<String>()
        val recovery = object : PlaybackRecoveryAccess {
            override fun storeFor(accountScope: String): PlaybackTaskStore {
                requestedScopes += accountScope
                return store
            }

            override suspend fun restoreDestination(token: String, displayName: String): StreamingDestinationResult =
                error("No export destination may be opened")
        }
        withCache { cache, _ ->
            val service = StorageMaintenanceService(
                cache = cache,
                currentAccountScope = CURRENT,
                platform = noOpPlatform,
                playbackRecovery = recovery,
                pathsProvider = {
                    StoragePaths(playbackRoots = listOf(
                        StoragePlaybackRoot(OTHER, Path("fixture-other-playback-root"), persistent = true),
                    ))
                },
                nowMillis = { 1_700_000_000_000L },
            )

            val result = service.clear(setOf(StorageCategory.OTHER_ACCOUNTS))

            assertEquals(listOf(OTHER), requestedScopes)
            assertEquals(1, store.loadCount)
            assertFalse(result.succeeded)
            assertEquals(setOf(StorageCategory.OTHER_ACCOUNTS), result.failedCategories)
        }
    }

    @Test
    fun widgetCleanupReturningFalseMarksWidgetCategoryFailed() = runBlocking {
        var attempts = 0
        val platform = cleanupPlatform { allLocalData ->
            assertFalse(allLocalData)
            attempts++
            false
        }
        withCache { cache, _ ->
            val service = StorageMaintenanceService(
                cache = cache,
                currentAccountScope = CURRENT,
                platform = platform,
                pathsProvider = { StoragePaths() },
                nowMillis = { 1_700_000_000_000L },
            )

            val result = service.clear(setOf(StorageCategory.WIDGET))

            assertEquals(1, attempts)
            assertFalse(result.succeeded)
            assertEquals(setOf(StorageCategory.WIDGET), result.failedCategories)
        }
    }

    @Test
    fun failedCleanupDoesNotStopRemainingCategories() = runBlocking {
        val root = Files.createTempDirectory("storage-partial-failure-fixture-").toFile()
        try {
            val temporary = root.resolve("tmp").apply { mkdirs() }
            val preview = temporary.resolve("bjtu-preview-one").apply { mkdirs() }
                .resolve("a").apply { writeText("preview") }
            var temporaryAttempts = 0
            var presentationAttempts = 0
            val platform = cleanupPlatform {
                presentationAttempts++
                true
            }
            withCache { cache, _ ->
                cache.replaceGrades(CURRENT, listOf(grade("current")))
                val service = StorageMaintenanceService(
                    cache = cache,
                    currentAccountScope = CURRENT,
                    platform = platform,
                    pathsProvider = {
                        StoragePaths(temporaryRoots = listOf(
                            StorageTemporaryRoot(Path(temporary.absolutePath), setOf("bjtu-preview-")),
                        ))
                    },
                    deleteTemporaryCandidate = {
                        temporaryAttempts++
                        false
                    },
                    nowMillis = { 1_700_000_000_000L },
                )

                val result = service.clear(setOf(
                    StorageCategory.DATABASE_AND_RECORDS,
                    StorageCategory.PREVIEWS_TEMP,
                    StorageCategory.WIDGET,
                ))

                assertTrue(cache.grades(CURRENT).isEmpty())
                assertEquals(1, temporaryAttempts)
                assertEquals(1, presentationAttempts)
                assertTrue(preview.isFile)
                assertFalse(result.succeeded)
                assertEquals(setOf(StorageCategory.PREVIEWS_TEMP), result.failedCategories)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun cleanupCallbackCancellationPropagates() = runBlocking {
        withCache { cache, _ ->
            val service = StorageMaintenanceService(
                cache = cache,
                currentAccountScope = CURRENT,
                platform = noOpPlatform,
                clearCurrentAccountCache = {
                    throw CancellationException("fixture cleanup cancellation")
                },
                pathsProvider = { StoragePaths() },
                nowMillis = { 1_700_000_000_000L },
            )

            var cancellation: CancellationException? = null
            try {
                service.clear(setOf(StorageCategory.DATABASE_AND_RECORDS))
            } catch (cancelled: CancellationException) {
                cancellation = cancelled
            }

            assertEquals("fixture cleanup cancellation", cancellation?.message)
        }
    }

    @Test
    fun allCleanupsSucceedWhenCallbacksReturnTrue() = runBlocking {
        val root = Files.createTempDirectory("storage-all-success-fixture-").toFile()
        try {
            val temporary = root.resolve("tmp").apply { mkdirs() }
            val preview = temporary.resolve("bjtu-preview-one").apply { mkdirs() }
                .resolve("a").apply { writeText("preview") }
            val currentWork = root.resolve("current-work").apply { mkdirs() }
            val otherWork = root.resolve("other-work").apply { mkdirs() }
            val currentStore = MemoryStore(Path(currentWork.absolutePath), listOf(
                StoredPlaybackTask(PlaybackTask("t123-1", "fixture", "current", emptyList(), false, PlaybackTaskPhase.DONE)),
            ))
            val otherStore = MemoryStore(Path(otherWork.absolutePath), listOf(
                StoredPlaybackTask(PlaybackTask("t123-2", "fixture", "other", emptyList(), false, PlaybackTaskPhase.DONE)),
            ))
            val currentTaskFile = currentWork.resolve("t123-1").apply { mkdirs() }
                .resolve("segment").apply { writeText("current") }
            val otherTaskFile = otherWork.resolve("t123-2").apply { mkdirs() }
                .resolve("segment").apply { writeText("other") }
            val recovery = object : PlaybackRecoveryAccess {
                override fun storeFor(accountScope: String): PlaybackTaskStore = when (accountScope) {
                    CURRENT -> currentStore
                    OTHER -> otherStore
                    else -> error("Unexpected playback account scope: $accountScope")
                }

                override suspend fun restoreDestination(token: String, displayName: String): StreamingDestinationResult =
                    error("No export destination may be opened")
            }
            var presentationAttempts = 0
            val platform = cleanupPlatform {
                presentationAttempts++
                true
            }
            withCache { cache, _ ->
                cache.replaceGrades(CURRENT, listOf(grade("current")))
                cache.replaceGrades(OTHER, listOf(grade("other")))
                val service = StorageMaintenanceService(
                    cache = cache,
                    currentAccountScope = CURRENT,
                    platform = platform,
                    playbackRecovery = recovery,
                    pathsProvider = {
                        StoragePaths(
                            playbackRoots = listOf(
                                StoragePlaybackRoot(CURRENT, Path(currentWork.absolutePath), persistent = true),
                                StoragePlaybackRoot(OTHER, Path(otherWork.absolutePath), persistent = true),
                            ),
                            temporaryRoots = listOf(
                                StorageTemporaryRoot(Path(temporary.absolutePath), setOf("bjtu-preview-")),
                            ),
                        )
                    },
                    nowMillis = { 1_700_000_000_000L },
                )

                val result = service.clear(setOf(
                    StorageCategory.DATABASE_AND_RECORDS,
                    StorageCategory.OTHER_ACCOUNTS,
                    StorageCategory.PLAYBACK_WORK,
                    StorageCategory.PREVIEWS_TEMP,
                    StorageCategory.WIDGET,
                ))

                assertTrue(result.succeeded)
                assertTrue(result.failedCategories.isEmpty())
                assertTrue(cache.grades(CURRENT).isEmpty())
                assertTrue(cache.grades(OTHER).isEmpty())
                assertTrue(currentStore.records.isEmpty())
                assertTrue(otherStore.records.isEmpty())
                assertFalse(currentTaskFile.exists())
                assertFalse(otherTaskFile.exists())
                assertFalse(preview.exists())
                assertEquals(1, presentationAttempts)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    private fun otherRecordBytes(
        reports: Map<StorageCategory, StorageCategoryReport>,
        snapshot: team.bjtuss.bjtuselfservice.shared.cache.CacheStorageSnapshot,
    ): Long = snapshot.accounts.getValue(OTHER).bytes + snapshot.accounts.getValue(OTHER).assignmentDetailBytes


    private fun service(
        cache: CacheStore,
        paths: StoragePaths,
        recovery: PlaybackRecoveryAccess? = null,
    ) = StorageMaintenanceService(
        cache = cache,
        currentAccountScope = CURRENT,
        platform = noOpPlatform,
        playbackRecovery = recovery,
        pathsProvider = { paths },
        nowMillis = { 1_700_000_000_000L },
    )

    private class FailingPlaybackStore(
        override val workRoot: Path,
    ) : PlaybackTaskStore {
        var loadCount = 0

        override suspend fun load(): List<StoredPlaybackTask> {
            loadCount++
            throw IllegalStateException("fixture playback storage load failure")
        }

        override suspend fun save(tasks: List<StoredPlaybackTask>) {
            error("Failed playback cleanup must not save")
        }
    }

    private fun cleanupPlatform(
        clearPresentation: suspend (Boolean) -> Boolean,
    ): CleanupPlatform = object : CleanupPlatform {
        override suspend fun clearPresentation(allLocalData: Boolean): Boolean = clearPresentation(allLocalData)
        override suspend fun clearManagedTemporaryFiles() = true
        override suspend fun clearDeviceSettings(removeAgent: Boolean) = true
    }

    private class MemoryStore(
        override val workRoot: Path,
        initial: List<StoredPlaybackTask>,
    ) : PlaybackTaskStore {
        var records = initial
        override suspend fun load() = records
        override suspend fun save(tasks: List<StoredPlaybackTask>) { records = tasks }
    }

    private fun grade(account: String) = Grade(
        courseName = "course-$account",
        courseTeacher = "teacher",
        courseScore = "90",
        courseCredits = "2",
        courseYear = "2026-2027",
        semester = "1",
        detail = "fixture",
    )

    private inline fun withCache(
        protector: team.bjtuss.bjtuselfservice.shared.cache.CacheValueProtector = PlaintextCacheValueProtector,
        block: (CacheStore, JdbcSqliteDriver) -> Unit,
    ) {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver).value
        val cache = CacheStore(driver, protector)
        try { block(cache, driver) } finally { cache.close() }
    }

    private companion object {
        const val CURRENT = "fixture-current"
        const val OTHER = "fixture-other"
    }
}
