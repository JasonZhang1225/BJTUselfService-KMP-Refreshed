package team.bjtuss.bjtuselfservice.windows.update

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.AclFileAttributeView
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.windows.autostartCommand

class WindowsInstallMigrationTest {
    private class FakeMsiRegistry : WindowsMsiRegistryView {
        val upgrade = mutableMapOf<String, MutableList<Pair<MsiInstallScope, String>>>()
        val products = linkedMapOf<Pair<MsiInstallScope, String>, WindowsInstallRegistration>()

        override fun upgradeCodeProducts(packedUpgradeCode: String): List<Pair<MsiInstallScope, String>> =
            upgrade[packedUpgradeCode].orEmpty().toList()

        override fun readUninstallProduct(scope: MsiInstallScope, productCode: String): WindowsInstallRegistration? =
            products[scope to productCode]

        override fun allUninstallProducts(): List<WindowsInstallRegistration> = products.values.toList()

        fun registerProduct(product: WindowsInstallRegistration, registerUpgradeCode: Boolean = true) {
            products[product.scope to product.productCode] = product
            if (registerUpgradeCode && product.scope == MsiInstallScope.PER_MACHINE) {
                val packedUpgrade = packWindowsInstallerGuid(WINDOWS_LEGACY_PER_MACHINE_UPGRADE_CODE)!!
                val packedProduct = packWindowsInstallerGuid(product.productCode)!!
                val list = upgrade.getOrPut(packedUpgrade) { mutableListOf() }
                if (list.none { it.first == product.scope && it.second == product.productCode }) {
                    list += product.scope to unpackWindowsInstallerPackedGuid(packedProduct)!!
                }
            }
        }

        fun removeProduct(scope: MsiInstallScope, productCode: String) {
            products.remove(scope to productCode)
            for (list in upgrade.values) list.removeAll { it.first == scope && it.second == productCode }
        }
    }

    private class FakeOtherUsers(private val profiles: List<String> = emptyList()) : OtherUserAppDataProbe {
        override fun profilesWithAppData(sinceMillis: Long?): List<String> = profiles
    }

    private class RecordingStartupMigrator : StartupEntryMigrator {
        val calls = mutableListOf<Pair<String, String>>()
        override fun migrate(oldExecutable: File, newExecutable: File): Boolean {
            calls += oldExecutable.absolutePath to newExecutable.absolutePath
            return true
        }
    }

    private class Fixture(
        val root: File,
        val localAppData: File,
        val programFiles: File,
        val packageName: String,
        val installedDirectory: File,
        val installedExecutable: File,
        val oldDirectory: File,
        val oldExecutable: File,
        val oldProductCode: String,
        val dataDirectory: File,
        val stateDirectory: File,
        val registry: FakeMsiRegistry,
        val preferencesStore: JnaWindowsPreferencesSnapshotStore,
        val preferencesRegistryKey: String,
        val startup: RecordingStartupMigrator,
        val cacheMarker: String,
        val preferenceSentinel: String,
    ) {
        val dataFile: File get() = File(dataDirectory, WINDOWS_CACHE_DATABASE_NAME)
        val journalStore = MigrationJournalStore(stateDirectory)
        val backupDirectory: File get() = File(stateDirectory, "backup")
    }

    private fun createFixture(
        root: File,
        oldCustomDirectory: Boolean = false,
        withOldPerMachine: Boolean = true,
        otherUsers: List<String> = emptyList(),
        newInstallUnderLocalAppData: Boolean = true,
    ): Fixture {
        val localAppData = File(root, "LocalAppData").apply { mkdirs() }
        val programFiles = File(root, "ProgramFiles").apply { mkdirs() }
        val packageName = "BJTUselfServiceKMP-Test"
        val installedRoot = if (newInstallUnderLocalAppData) {
            File(localAppData, "Programs/$packageName")
        } else {
            File(programFiles, packageName)
        }
        installedRoot.mkdirs()
        val installedExe = File(installedRoot, "$packageName.exe").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        File(installedRoot, "app/libs").mkdirs()
        File(installedRoot, "app/base-manifest.txt").writeText("base-manifest")
        val oldDirectory = if (oldCustomDirectory) {
            File(root, "CustomApps/$packageName").apply { mkdirs() }
        } else {
            File(programFiles, "$packageName").apply { mkdirs() }
        }
        val oldExe = File(oldDirectory, "$packageName.exe").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        File(oldDirectory, "app/libs").mkdirs()
        File(oldDirectory, "runtime").mkdirs()
        val oldProductCode = unpackWindowsInstallerPackedGuid(
            packWindowsInstallerGuid("9B365C80-FF39-47A7-95C1-21DA851C32F3")!!,
        )!!
        val registry = FakeMsiRegistry()
        if (withOldPerMachine) {
            registry.registerProduct(
                WindowsInstallRegistration(
                    productCode = oldProductCode,
                    scope = MsiInstallScope.PER_MACHINE,
                    displayName = packageName,
                    publisher = WINDOWS_PACKAGE_VENDOR,
                    displayVersion = "2.0.4",
                    installLocation = oldDirectory.absolutePath + "\\",
                ),
            )
        }
        val dataDirectory = File(localAppData, WINDOWS_APP_DATA_DIRECTORY_NAME).apply { mkdirs() }
        val cacheMarker = "TEST-CACHE-MARKER-${UUID.randomUUID()}"
        File(dataDirectory, WINDOWS_CACHE_DATABASE_NAME).writeText(cacheMarker)
        File(dataDirectory, "settings-test.txt").writeText("setting=test-value")
        val stateDirectory = File(localAppData, WINDOWS_MIGRATION_STATE_DIRECTORY_NAME)
        val testId = UUID.randomUUID().toString()
        val prefsKey = "Software\\BJTUselfServiceKMP-Tests\\Prefs-$testId"
        val prefSentinel = "DPAPI-CIPHERTEXT-SENTINEL-${UUID.randomUUID()}"
        Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, prefsKey)
        Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, prefsKey, "credential_payload", prefSentinel)
        Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, "$prefsKey\\account")
        Advapi32Util.registrySetStringValue(
            WinReg.HKEY_CURRENT_USER, "$prefsKey\\account", "remember_credentials", "true",
        )
        return Fixture(
            root = root,
            localAppData = localAppData,
            programFiles = programFiles,
            packageName = packageName,
            installedDirectory = installedRoot,
            installedExecutable = installedExe,
            oldDirectory = oldDirectory,
            oldExecutable = oldExe,
            oldProductCode = oldProductCode,
            dataDirectory = dataDirectory,
            stateDirectory = stateDirectory,
            registry = registry,
            preferencesStore = JnaWindowsPreferencesSnapshotStore(prefsKey),
            preferencesRegistryKey = prefsKey,
            startup = RecordingStartupMigrator(),
            cacheMarker = cacheMarker,
            preferenceSentinel = prefSentinel,
        )
    }

    private fun migration(
        fixture: Fixture,
        otherUsers: List<String> = emptyList(),
        targetDir: File = fixture.installedDirectory,
        install: (() -> Boolean)? = null,
        backupCrypto: MigrationBackupCrypto = DpapiMigrationBackupCrypto,
        uninstall: (String) -> MsiUninstallOutcome,
    ): WindowsInstallMigration = WindowsInstallMigration(
        installedApp = InstalledWindowsApp(File(targetDir, fixture.installedExecutable.name), targetDir),
        expectedPackageName = fixture.packageName,
        dataDirectory = fixture.dataDirectory,
        stateDirectory = fixture.stateDirectory,
        localAppDataDirectory = fixture.localAppData,
        programFilesDirectory = fixture.programFiles,
        registry = fixture.registry,
        otherUsersProbe = FakeOtherUsers(otherUsers),
        preferences = fixture.preferencesStore,
        backupCrypto = backupCrypto,
        installNew = install,
        uninstallOldProduct = uninstall,
        startupEntries = fixture.startup,
        clock = { 1_700_000_000_000L },
        newVersionLabel = "test-version+51",
    )

    private fun withFixture(
        oldCustomDirectory: Boolean = false,
        withOldPerMachine: Boolean = true,
        otherUsers: List<String> = emptyList(),
        newInstallUnderLocalAppData: Boolean = true,
        block: (Fixture) -> Unit,
    ) {
        val root = Files.createTempDirectory("bjtu-migration-test-").toFile()
        var fixture: Fixture? = null
        try {
            fixture = createFixture(
                root,
                oldCustomDirectory = oldCustomDirectory,
                withOldPerMachine = withOldPerMachine,
                otherUsers = otherUsers,
                newInstallUnderLocalAppData = newInstallUnderLocalAppData,
            )
            block(fixture)
        } finally {
            // Always remove the temporary HKCU test node so repeated local runs stay clean.
            fixture?.let { deleteRegistryTree(it.preferencesRegistryKey) }
            root.deleteRecursively()
        }
    }

    private fun deleteRegistryTree(key: String) {
        val root = WinReg.HKEY_CURRENT_USER
        val children = runCatching { Advapi32Util.registryGetKeys(root, key).toList() }.getOrElse { emptyList() }
        for (child in children) deleteRegistryTree("$key\\$child")
        if (runCatching { Advapi32Util.registryKeyExists(root, key) }.getOrDefault(false)) {
            runCatching { Advapi32Util.registryDeleteKey(root, key) }
        }
    }

    private fun removePreferences(fixture: Fixture) = deleteRegistryTree(fixture.preferencesRegistryKey)

    private fun simulateOldUninstall(fixture: Fixture): MsiUninstallOutcome {
        fixture.dataDirectory.deleteRecursively()
        removePreferences(fixture)
        fixture.registry.removeProduct(MsiInstallScope.PER_MACHINE, fixture.oldProductCode)
        return MsiUninstallOutcome.Removed
    }

    private fun assertRestrictedToCurrentUser(target: File) {
        // The ACL must contain only the current user's ALLOW entry.
        // Note: on elevated Windows runners (e.g. GitHub Actions), newly created files have
        // BUILTIN\Administrators as FileOwner even when the DACL is locked strictly to the
        // current user principal, so compare against the current user principal rather than owner.
        val path = target.toPath()
        val acl = Files.getFileAttributeView(path, AclFileAttributeView::class.java).acl
        assertTrue(acl.isNotEmpty(), "$target has an empty ACL")
        val currentUser = path.fileSystem.userPrincipalLookupService
            .lookupPrincipalByName(System.getProperty("user.name"))
        assertTrue(
            acl.all {
                it.type() == java.nio.file.attribute.AclEntryType.ALLOW &&
                    it.principal().name.equals(currentUser.name, ignoreCase = true)
            },
            "ACL is not current-user-only (expected ${currentUser.name}): $acl",
        )
    }

    @Test
    fun packedGuidHelpersMatchRealWindowsInstallerRegistryKeys() {
        assertEquals(
            "08C563B993FF7A74591C12AD58C1233F",
            packWindowsInstallerGuid("9B365C80-FF39-47A7-95C1-21DA851C32F3"),
        )
        assertEquals(
            "E2C1A3F846B719D45A0EC2B9F6D4A871",
            packWindowsInstallerGuid(WINDOWS_LEGACY_PER_MACHINE_UPGRADE_CODE),
        )
        assertEquals(
            "{9B365C80-FF39-47A7-95C1-21DA851C32F3}",
            unpackWindowsInstallerPackedGuid("08C563B993FF7A74591C12AD58C1233F"),
        )
        assertEquals(
            "{8F3A1C2E-7B64-4D91-A5E0-2C9B6F4D8A17}",
            unpackWindowsInstallerPackedGuid(packWindowsInstallerGuid(WINDOWS_LEGACY_PER_MACHINE_UPGRADE_CODE)!!),
        )
        assertNull(packWindowsInstallerGuid("not-a-guid"))
        assertNull(unpackWindowsInstallerPackedGuid("1234"))
        assertTrue(validateMsiProductCode("{9B365C80-FF39-47A7-95C1-21DA851C32F3}"))
        assertFalse(validateMsiProductCode("9B365C80-FF39-47A7-95C1-21DA851C32F3"))
        assertFalse(validateMsiProductCode("{9B365C80}; calc"))
        val installDate = assertNotNull(parseMsiInstallDate("20261216"))
        assertTrue(installDate > 1_700_000_000_000L)
        assertEquals(null, parseMsiInstallDate("2026-12-16"))
        assertEquals(null, parseMsiInstallDate(""))
        assertEquals(null, parseMsiInstallDate(null))
        assertIs<MsiUninstallOutcome.Removed>(classifyMsiUninstallExit(0))
        assertIs<MsiUninstallOutcome.Removed>(classifyMsiUninstallExit(3010))
        assertIs<MsiUninstallOutcome.AlreadyAbsent>(classifyMsiUninstallExit(1605))
        assertIs<MsiUninstallOutcome.Cancelled>(classifyMsiUninstallExit(1223))
        assertIs<MsiUninstallOutcome.Cancelled>(classifyMsiUninstallExit(1602))
        assertEquals(1618, assertIs<MsiUninstallOutcome.Failed>(classifyMsiUninstallExit(1618)).exitCode)
    }

    @Test
    fun inspectionRequiresMsiUpgradeRegistrationAndActualDefaultPerMachinePath() {
        withFixture { fixture ->
            val migration = migration(fixture, uninstall = { error("must not uninstall during inspection") })
            val plan = assertIs<MigrationPlan.MigrateDefaultPerMachine>(migration.inspect())
            assertEquals(fixture.oldProductCode, plan.product.productCode)
            assertEquals(MsiInstallScope.PER_MACHINE, plan.product.scope)
            assertEquals(fixture.oldDirectory.absoluteFile.normalize(), plan.installDirectory.absoluteFile.normalize())
            assertEquals(fixture.oldExecutable.absoluteFile.normalize(), plan.executable.absoluteFile.normalize())
            // Inspection is strictly read-only.
            assertTrue(fixture.dataFile.isFile)
            assertFalse(fixture.stateDirectory.exists())
        }
        withFixture(oldCustomDirectory = true) { fixture ->
            // Custom directory: never force-migrated.
            val plan = assertIs<MigrationPlan.KeepCustomDirectory>(
                migration(fixture, uninstall = { error("must not uninstall") }).inspect(),
            )
            assertEquals(fixture.oldDirectory.absoluteFile.normalize(), File(plan.installLocation).absoluteFile.normalize())
        }
        withFixture { fixture ->
            // Registration without an actual matching exe/app directory is not a usable old install.
            assertTrue(fixture.oldExecutable.delete())
            assertIs<MigrationPlan.NoAction>(migration(fixture, uninstall = { error("must not uninstall") }).inspect())
        }
        withFixture(withOldPerMachine = false) { fixture ->
            // A per-user product alone must not trigger per-machine migration.
            val perUserCode = "{11111111-2222-3333-4444-555555555555}"
            fixture.registry.registerProduct(
                WindowsInstallRegistration(
                    perUserCode,
                    MsiInstallScope.PER_USER,
                    fixture.packageName,
                    WINDOWS_PACKAGE_VENDOR,
                    "2.0.5",
                    fixture.installedDirectory.absolutePath,
                ),
                registerUpgradeCode = false,
            )
            assertIs<MigrationPlan.NoAction>(migration(fixture, uninstall = { error("must not uninstall") }).inspect())
        }
        withFixture { fixture ->
            // Fallback detection by exact display name + publisher when the UpgradeCodes mapping is absent.
            fixture.registry.upgrade.clear()
            assertIs<MigrationPlan.MigrateDefaultPerMachine>(migration(fixture, uninstall = { error("x") }).inspect())
        }
    }

    @Test
    fun fullMigrationBacksUpEncryptedRestrictedDataAndRestoresAfterOldUninstallWipesIt() {
        withFixture { fixture ->
            val originalPrefs = fixture.preferencesStore.capture()
            var backupChecked = false
            var oldProductRegisteredDuringUninstall = false
            val migration = migration(fixture) {
                oldProductRegisteredDuringUninstall =
                    fixture.registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, fixture.oldProductCode) != null
                val backupDir = fixture.backupDirectory
                val dataBackup = File(backupDir, "data.bin")
                val prefsBackup = File(backupDir, "prefs.bin")
                assertTrue(backupDir.isDirectory && dataBackup.isFile && prefsBackup.isFile)
                assertRestrictedToCurrentUser(backupDir)
                assertRestrictedToCurrentUser(dataBackup)
                assertRestrictedToCurrentUser(prefsBackup)
                val dataCipher = dataBackup.readBytes()
                val prefsCipher = prefsBackup.readBytes()
                assertFalse(String(dataCipher, Charsets.ISO_8859_1).contains(fixture.cacheMarker))
                assertFalse(String(dataCipher, Charsets.ISO_8859_1).contains("setting=test-value"))
                assertFalse(String(prefsCipher, Charsets.ISO_8859_1).contains(fixture.preferenceSentinel))
                assertFalse(String(prefsCipher, Charsets.ISO_8859_1).contains("remember_credentials"))
                assertFalse(backupDir.toPath().startsWith(fixture.dataDirectory.toPath()))
                assertContentEquals(originalPrefs, fixture.preferencesStore.capture())
                backupChecked = true
                simulateOldUninstall(fixture)
            }

            val outcome = migration.run(MigrationTrigger.INSTALLER_MANUAL)
            assertIs<MigrationOutcome.Completed>(outcome)
            assertTrue(backupChecked)
            assertTrue(oldProductRegisteredDuringUninstall, "old product must still exist while backup is taken")
            assertNull(fixture.registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, fixture.oldProductCode))
            assertTrue(fixture.dataFile.isFile)
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
            assertEquals("setting=test-value", File(fixture.dataDirectory, "settings-test.txt").readText())
            assertTrue(fixture.preferencesStore.verifyUsable(originalPrefs))
            assertEquals(
                fixture.preferenceSentinel,
                Advapi32Util.registryGetStringValue(
                    WinReg.HKEY_CURRENT_USER, fixture.preferencesRegistryKey, "credential_payload",
                ),
            )
            assertEquals(
                "true",
                Advapi32Util.registryGetStringValue(
                    WinReg.HKEY_CURRENT_USER, "${fixture.preferencesRegistryKey}\\account", "remember_credentials",
                ),
            )
            assertEquals(1, fixture.startup.calls.size)
            assertEquals(fixture.oldExecutable.absolutePath, fixture.startup.calls.single().first)
            assertEquals(fixture.installedExecutable.absolutePath, fixture.startup.calls.single().second)
            val journal = assertNotNull(fixture.journalStore.read())
            assertEquals(MigrationPhase.COMPLETED, journal.phase)
            assertEquals(fixture.oldProductCode, journal.oldProductCode)
            assertFalse(fixture.backupDirectory.exists())
            val journalText = fixture.journalStore.journalFile.readText()
            assertFalse(journalText.contains(fixture.cacheMarker))
            assertFalse(journalText.contains(fixture.preferenceSentinel))
            assertTrue(WindowsAclLockdown.lockCurrentUser(fixture.stateDirectory))
            assertRestrictedToCurrentUser(fixture.journalStore.journalFile)
        }
    }

    @Test
    fun cancelledUacKeepsOldVersionAndDataNeverMarksSuccessAndDoesNotLoopUntilManualRetry() {
        withFixture { fixture ->
            val originalPrefs = fixture.preferencesStore.capture()
            var attempts = 0
            val migration = migration(fixture) {
                attempts++
                if (attempts == 1) MsiUninstallOutcome.Cancelled else simulateOldUninstall(fixture)
            }
            val cancelled = assertIs<MigrationOutcome.Cancelled>(
                migration.run(MigrationTrigger.AUTOMATIC_STARTUP),
            )
            assertEquals(fixture.oldProductCode, cancelled.oldProductCode)
            assertEquals(1, attempts)
            assertNotNull(fixture.registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, fixture.oldProductCode))
            assertTrue(fixture.installedExecutable.isFile)
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
            assertTrue(fixture.preferencesStore.verifyUsable(originalPrefs))
            assertFalse(fixture.backupDirectory.exists())
            assertEquals(0, fixture.startup.calls.size)
            val journal = assertNotNull(fixture.journalStore.read())
            assertEquals(MigrationPhase.CANCELLED_ELEVATION, journal.phase)
            assertTrue(journal.detail.contains("cancel"))

            // A later automatic startup must not prompt again / loop UAC.
            val skipped = migration.run(MigrationTrigger.AUTOMATIC_STARTUP)
            assertIs<MigrationOutcome.SkippedAfterPreviousAttempt>(skipped)
            assertEquals(1, attempts)
            assertNotNull(fixture.registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, fixture.oldProductCode))
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())

            // Manual retry from the installer / explicit command is allowed and succeeds cleanly.
            val retry = migration.run(MigrationTrigger.INSTALLER_MANUAL)
            assertIs<MigrationOutcome.Completed>(retry)
            assertEquals(2, attempts)
            assertNull(fixture.registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, fixture.oldProductCode))
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
            assertTrue(fixture.preferencesStore.verifyUsable(originalPrefs))
            assertEquals(MigrationPhase.COMPLETED, fixture.journalStore.read()?.phase)
            assertEquals(1, fixture.startup.calls.size)
        }
    }

    @Test
    fun interruptedMigrationRestoresDataAfterCrashWithoutSecondUacAndDoesNotAutoRetryBeforeRemoval() {
        withFixture { fixture ->
            val originalPrefs = fixture.preferencesStore.capture()
            var attempts = 0
            val migration = migration(fixture) {
                attempts++
                simulateOldUninstall(fixture)
                // Simulate the migration helper process dying after msiexec removed the old product
                // but before it could restore the wiped data directory/preferences.
                throw SimulatedInterruption()
            }
            val crash = kotlin.runCatching { migration.run(MigrationTrigger.INSTALLER_MANUAL) }.exceptionOrNull()
            assertIs<SimulatedInterruption>(crash)
            assertEquals(1, attempts)
            assertFalse(fixture.dataDirectory.exists(), "old uninstall simulated wiping data before restore")
            assertFalse(fixture.preferencesStore.exists())
            assertTrue(fixture.backupDirectory.isDirectory)
            assertIs<MsiUninstallOutcome.Removed>(MsiUninstallOutcome.Removed)

            // Next automatic startup recovers from the encrypted backup without invoking UAC/msiexec.
            val recovered = migration.run(MigrationTrigger.AUTOMATIC_STARTUP)
            assertIs<MigrationOutcome.Completed>(recovered)
            assertEquals(1, attempts, "recovery must not run msiexec/UAC again")
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
            assertTrue(fixture.preferencesStore.verifyUsable(originalPrefs))
            assertEquals(MigrationPhase.COMPLETED, fixture.journalStore.read()?.phase)
            assertTrue(fixture.journalStore.read()?.detail == "recovered")
            assertFalse(fixture.backupDirectory.exists())
        }
        withFixture { fixture ->
            val originalPrefs = fixture.preferencesStore.capture()
            var attempts = 0
            val migration = migration(fixture) {
                attempts++
                // Crash before msiexec was ever launched; old product and user data stay intact.
                throw SimulatedInterruption()
            }
            val crash = kotlin.runCatching { migration.run(MigrationTrigger.INSTALLER_MANUAL) }.exceptionOrNull()
            assertIs<SimulatedInterruption>(crash)
            assertEquals(1, attempts)
            assertTrue(fixture.dataDirectory.isDirectory)
            assertTrue(fixture.preferencesStore.verifyUsable(originalPrefs))
            assertNotNull(fixture.registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, fixture.oldProductCode))
            assertIs<MigrationOutcome.SkippedAfterPreviousAttempt>(migration.run(MigrationTrigger.AUTOMATIC_STARTUP))
            assertEquals(1, attempts, "an interrupted automatic attempt must not keep prompting UAC")
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
            assertTrue(fixture.preferencesStore.verifyUsable(originalPrefs))
            assertNotNull(fixture.registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, fixture.oldProductCode))
        }
    }

    private class SimulatedInterruption : Error("simulated process interruption")

    /**
     * 模拟 createBackup 中途进程被杀：Error 不被 migration 的 Exception 兜底捕获。
     * 第 2 次调用发生在 prefs 加密（data.bin/prefs.bin 尚未写出）；第 3 次发生在两个文件
     * 已写出后的回读验证（备份已完整落盘，但 BACKED_UP 尚未写入 journal）。
     */
    private class InterruptingBackupCrypto(private val crashOnCall: Int) : MigrationBackupCrypto {
        private var calls = 0
        private val delegate = DpapiMigrationBackupCrypto

        private fun countCall() {
            calls++
            if (calls == crashOnCall) throw SimulatedInterruption()
        }

        override fun encrypt(plain: ByteArray): ByteArray {
            countCall()
            return delegate.encrypt(plain)
        }

        override fun decrypt(cipher: ByteArray): ByteArray {
            countCall()
            return delegate.decrypt(cipher)
        }
    }

    @Test
    fun interruptedBackingUpPhaseWithCompleteBackupIsRecoveredNotLeftPending() {
        withFixture { fixture ->
            val originalPrefs = fixture.preferencesStore.capture()
            val crashed = migration(
                fixture,
                backupCrypto = InterruptingBackupCrypto(crashOnCall = 3),
                uninstall = { error("must not uninstall while backup is unconfirmed") },
            )
            val crash = kotlin.runCatching { crashed.run(MigrationTrigger.INSTALLER_MANUAL) }.exceptionOrNull()
            assertIs<SimulatedInterruption>(crash)
            assertEquals(MigrationPhase.BACKING_UP, fixture.journalStore.read()?.phase)
            assertTrue(File(fixture.backupDirectory, "data.bin").isFile)
            assertTrue(File(fixture.backupDirectory, "prefs.bin").isFile)
            assertNotNull(fixture.registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, fixture.oldProductCode))

            var attempts = 0
            val migration = migration(fixture) {
                attempts++
                simulateOldUninstall(fixture)
            }
            // 自动启动只恢复并清理备份，不再次尝试 UAC，更不能永久卡在 pending_backup。
            val recovered = migration.run(MigrationTrigger.AUTOMATIC_STARTUP)
            assertIs<MigrationOutcome.SkippedAfterPreviousAttempt>(recovered)
            assertEquals(0, attempts)
            assertFalse(fixture.backupDirectory.exists())
            val afterRecovery = fixture.journalStore.read()
            assertEquals(MigrationPhase.INTERRUPTED, afterRecovery?.phase)
            assertEquals("recovered_interrupted", afterRecovery?.detail)
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
            assertTrue(fixture.preferencesStore.verifyUsable(originalPrefs))

            // 用户手动重跑 Setup 仍然可以真正完成迁移。
            assertIs<MigrationOutcome.Completed>(migration.run(MigrationTrigger.INSTALLER_MANUAL))
            assertEquals(1, attempts)
            assertEquals(MigrationPhase.COMPLETED, fixture.journalStore.read()?.phase)
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
            assertTrue(fixture.preferencesStore.verifyUsable(originalPrefs))
        }
    }

    @Test
    fun interruptedBackingUpWithPartialBackupIsCleanedAndManualRetrySucceeds() {
        withFixture { fixture ->
            val crashed = migration(
                fixture,
                backupCrypto = InterruptingBackupCrypto(crashOnCall = 2),
                uninstall = { error("must not uninstall while backup is unconfirmed") },
            )
            val crash = kotlin.runCatching { crashed.run(MigrationTrigger.INSTALLER_MANUAL) }.exceptionOrNull()
            assertIs<SimulatedInterruption>(crash)
            assertEquals(MigrationPhase.BACKING_UP, fixture.journalStore.read()?.phase)
            assertTrue(fixture.backupDirectory.isDirectory)
            assertFalse(File(fixture.backupDirectory, "data.bin").exists())
            assertFalse(File(fixture.backupDirectory, "prefs.bin").exists())

            var attempts = 0
            val migration = migration(fixture) {
                attempts++
                simulateOldUninstall(fixture)
            }
            // 残缺备份不能解密恢复，但必须被清理并回退为普通中断，而不是 pending_backup 永久阻断。
            assertIs<MigrationOutcome.SkippedAfterPreviousAttempt>(migration.run(MigrationTrigger.AUTOMATIC_STARTUP))
            assertEquals(0, attempts)
            assertFalse(fixture.backupDirectory.exists())
            val afterCleanup = fixture.journalStore.read()
            assertEquals(MigrationPhase.INTERRUPTED, afterCleanup?.phase)
            assertEquals("backup_incomplete", afterCleanup?.detail)

            assertIs<MigrationOutcome.Completed>(migration.run(MigrationTrigger.INSTALLER_MANUAL))
            assertEquals(1, attempts)
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
            assertEquals(MigrationPhase.COMPLETED, fixture.journalStore.read()?.phase)
        }
    }

    @Test
    fun partialBackupCanBeArchivedOnRetryWithoutStartingAnUninstall() {
        for (phase in listOf(MigrationPhase.DETECTED, MigrationPhase.BACKING_UP, MigrationPhase.INTERRUPTED)) {
            withFixture { fixture ->
                val journal = MigrationJournal(
                    phase = phase,
                    oldProductCode = fixture.oldProductCode,
                    oldInstallLocation = fixture.oldDirectory.absolutePath,
                    oldExecutable = fixture.oldExecutable.absolutePath,
                    newInstallDirectory = fixture.installedDirectory.absolutePath,
                    newVersion = "test-version+51",
                    updatedAtMillis = 1L,
                    detail = if (phase == MigrationPhase.INTERRUPTED) "backup_cleanup_failed" else "",
                )
                assertTrue(fixture.journalStore.write(journal))
                assertTrue(fixture.backupDirectory.mkdirs())
                val partial = File(fixture.backupDirectory, "data.bin").apply { writeBytes(byteArrayOf(1, 2, 3)) }
                val blocker = File(fixture.backupDirectory, "journal.tmp")
                assertTrue(blocker.mkdir())
                var attempts = 0
                val migration = migration(fixture) {
                    attempts++
                    MsiUninstallOutcome.Cancelled
                }
                assertEquals(MigrationOutcome.Failed("pending_backup"), migration.run(MigrationTrigger.AUTOMATIC_STARTUP))
                assertEquals(phase, fixture.journalStore.read()?.phase)
                assertContentEquals(byteArrayOf(1, 2, 3), partial.readBytes())
                assertTrue(blocker.delete())
                assertEquals(MigrationOutcome.SkippedAfterPreviousAttempt, migration.run(MigrationTrigger.AUTOMATIC_STARTUP))
                assertEquals(0, attempts)
                assertFalse(fixture.backupDirectory.exists())
                val archive = fixture.stateDirectory.listFiles().orEmpty().single { it.name.startsWith("backup-conflict-") }
                assertContentEquals(byteArrayOf(1, 2, 3), File(archive, "data.bin").readBytes())
                assertEquals(MigrationPhase.INTERRUPTED, fixture.journalStore.read()?.phase)
                assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
            }
        }
    }

    @Test
    fun partialBackupAfterUninstallRemainsPendingOnRetry() {
        withFixture { fixture ->
            assertTrue(fixture.journalStore.write(MigrationJournal(phase = MigrationPhase.UNINSTALLING)))
            assertTrue(fixture.backupDirectory.mkdirs())
            val partial = File(fixture.backupDirectory, "data.bin").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val migration = migration(fixture) { error("must not restart an interrupted uninstall") }
            repeat(2) {
                assertEquals(MigrationOutcome.Failed("pending_backup"), migration.run(MigrationTrigger.AUTOMATIC_STARTUP))
                assertContentEquals(byteArrayOf(1, 2, 3), partial.readBytes())
                assertEquals(MigrationPhase.INTERRUPTED, fixture.journalStore.read()?.phase)
                assertEquals("recovery_failed", fixture.journalStore.read()?.detail)
            }
        }
    }

    @Test
    fun legacyDetectedJournalWithPartialBackupDirectoryIsCleanedInsteadOfBlockingForever() {
        withFixture { fixture ->
            val legacyJournal = MigrationJournal(
                phase = MigrationPhase.DETECTED,
                oldProductCode = fixture.oldProductCode,
                oldInstallLocation = fixture.oldDirectory.absolutePath,
                oldExecutable = fixture.oldExecutable.absolutePath,
                newInstallDirectory = fixture.installedDirectory.absolutePath,
                newVersion = "test-version+51",
                updatedAtMillis = 1L,
                detail = "",
            )
            assertTrue(fixture.journalStore.write(legacyJournal))
            assertTrue(fixture.backupDirectory.mkdirs())
            // 旧版本被杀时 journal 停在 DETECTED、backup 目录只写了一半（缺 prefs.bin）。
            File(fixture.backupDirectory, "data.bin").writeBytes(byteArrayOf(1, 2, 3))

            var attempts = 0
            val migration = migration(fixture) {
                attempts++
                simulateOldUninstall(fixture)
            }
            val outcome = migration.run(MigrationTrigger.INSTALLER_MANUAL)
            assertIs<MigrationOutcome.Completed>(outcome)
            assertEquals(1, attempts)
            assertFalse(fixture.backupDirectory.exists())
            val archive = fixture.stateDirectory.listFiles().orEmpty().single { it.name.startsWith("backup-conflict-") }
            assertContentEquals(byteArrayOf(1, 2, 3), File(archive, "data.bin").readBytes())
            assertEquals(MigrationPhase.COMPLETED, fixture.journalStore.read()?.phase)
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
        }
    }

    @Test
    fun customDirectoryIsRecordedButNeverUninstalledAndOtherUsersPreventSilentRemoval() {
        withFixture(oldCustomDirectory = true) { fixture ->
            var uninstalls = 0
            val migration = migration(fixture) {
                uninstalls++
                error("custom directory install must never be uninstalled")
            }
            val outcome = assertIs<MigrationOutcome.KeptCustomDirectory>(migration.run(MigrationTrigger.INSTALLER_MANUAL))
            assertEquals(
                fixture.oldDirectory.absoluteFile.normalize().path.lowercase(),
                File(outcome.installLocation).absoluteFile.normalize().path.lowercase(),
            )
            assertEquals(0, uninstalls)
            assertNotNull(fixture.registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, fixture.oldProductCode))
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
            assertEquals(MigrationPhase.KEPT_CUSTOM_DIRECTORY, fixture.journalStore.read()?.phase)
            assertFalse(fixture.backupDirectory.exists())
        }
        withFixture { fixture ->
            var uninstalls = 0
            val migration = migration(
                fixture,
                uninstall = {
                    uninstalls++
                    error("old per-machine install still used by another profile must not be removed")
                },
                otherUsers = listOf("S-1-5-21-1111111111-2222222222-3333333333-1001"),
            )
            val outcome = assertIs<MigrationOutcome.KeptForOtherUsers>(migration.run(MigrationTrigger.INSTALLER_MANUAL))
            assertEquals(1, outcome.otherProfileCount)
            assertEquals(0, uninstalls)
            assertNotNull(fixture.registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, fixture.oldProductCode))
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
            assertEquals(MigrationPhase.KEPT_OTHER_USERS, fixture.journalStore.read()?.phase)
            assertFalse(fixture.backupDirectory.exists())
            assertEquals(0, fixture.startup.calls.size)
        }
    }

    @Test
    fun newInstallOutsideStandardPerUserDirectoryNeverTouchesOldProductOrData() {
        withFixture(newInstallUnderLocalAppData = false) { fixture ->
            var uninstalls = 0
            val migration = migration(fixture) {
                uninstalls++
                error("must not run")
            }
            val outcome = assertIs<MigrationOutcome.Failed>(migration.run(MigrationTrigger.INSTALLER_MANUAL))
            assertEquals("not_standard_per_user_install", outcome.reason)
            assertEquals(0, uninstalls)
            assertNotNull(fixture.registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, fixture.oldProductCode))
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
            assertFalse(fixture.backupDirectory.exists())
            assertEquals(MigrationPhase.FAILED, fixture.journalStore.read()?.phase)
        }
    }

    @Test
    fun preferencesSnapshotStoreCapturesRestoresAndVerifiesMissingValues() {
        val testId = UUID.randomUUID().toString()
        val key = "Software\\BJTUselfServiceKMP-Tests\\Snapshot-$testId"
        try {
            Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, key)
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, key, "credential_payload", "ENCRYPTED-TEST-BLOB")
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, key, "empty_value", "")
            Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, "$key\\nested")
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, "$key\\nested", "flag", "true")
            val store = JnaWindowsPreferencesSnapshotStore(key)
            assertTrue(store.exists())
            val snapshot = store.capture()
            assertTrue(store.verifyUsable(snapshot))
            deleteRegistryTree(key)
            assertFalse(store.exists())
            assertFalse(store.verifyUsable(snapshot))
            assertTrue(store.restoreMissing(snapshot))
            assertTrue(store.verifyUsable(snapshot))
            assertEquals("ENCRYPTED-TEST-BLOB", Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, key, "credential_payload"))
            assertEquals("", Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, key, "empty_value"))
            assertEquals(
                "true",
                Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, "$key\\nested", "flag"),
            )
            // Existing newer values are not overwritten by restoreMissing.
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, key, "credential_payload", "NEWER")
            assertFalse(store.verifyUsable(snapshot))
            assertTrue(store.restoreMissing(snapshot))
            assertEquals("NEWER", Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, key, "credential_payload"))
        } finally {
            deleteRegistryTree(key)
        }
    }

    @Test
    fun startupEntryMigratorClearsStaleOldPointerAndPreservesEnabledOrDisabledChoice() {
        val testId = UUID.randomUUID().toString()
        val runKey = "Software\\BJTUselfServiceKMP-Tests\\Run-$testId"
        val approvedKey = "Software\\BJTUselfServiceKMP-Tests\\Approved-$testId"
        val valueName = "BJTUselfServiceKMPTest"
        val oldDir = File("C:\\Program Files\\BJTU Test")
        val oldExe = File(oldDir, "BJTU Test.exe")
        val newExe = File("C:\\Users\\test\\AppData\\Local\\Programs\\BJTU Test\\BJTU Test.exe")
        try {
            val migrator = JnaStartupEntryMigrator(runKey, approvedKey, valueName)
            // Enabled old pointer: moved to the new executable.
            Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, runKey)
            Advapi32Util.registrySetStringValue(
                WinReg.HKEY_CURRENT_USER, runKey, valueName, "\"${oldExe.absolutePath}\" -background",
            )
            assertTrue(migrator.migrate(oldExe, newExe))
            assertEquals(
                autostartCommand(newExe.absolutePath),
                Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, runKey, valueName),
            )
            assertFalse(Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, approvedKey))

            // Disabled old pointer: both stale Run and StartupApproved entries are removed;
            // the new per-user app stays disabled by default (no silent re-enable).
            Advapi32Util.registrySetStringValue(
                WinReg.HKEY_CURRENT_USER, runKey, valueName, "\"${oldExe.absolutePath}\" -background",
            )
            Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, approvedKey)
            Advapi32Util.registrySetBinaryValue(
                WinReg.HKEY_CURRENT_USER, approvedKey, valueName, byteArrayOf(3, 0, 0, 0, 0, 0, 0, 0),
            )
            assertTrue(migrator.migrate(oldExe, newExe))
            assertFalse(Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, runKey, valueName))
            assertFalse(Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, approvedKey, valueName))

            // An unrelated Run value pointing elsewhere is not modified.
            Advapi32Util.registrySetStringValue(
                WinReg.HKEY_CURRENT_USER, runKey, valueName, "\"C:\\Other\\Other.exe\" -background",
            )
            assertTrue(migrator.migrate(oldExe, newExe))
            assertEquals(
                "\"C:\\Other\\Other.exe\" -background",
                Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, runKey, valueName),
            )
        } finally {
            deleteRegistryTree(runKey)
            deleteRegistryTree(approvedKey)
        }
    }

    @Test
    fun partialUninstallDeletingCacheDbStillRestoresMissingFilesWithoutOverwritingExistingOnes() {
        withFixture { fixture ->
            val settingsFile = File(fixture.dataDirectory, "settings-test.txt")
            val migration = migration(fixture) {
                // Simulate a legacy uninstaller that deletes the cache DB while leaving the directory and another file behind.
                assertTrue(fixture.dataFile.delete())
                settingsFile.writeText("setting=newer-value")
                fixture.registry.removeProduct(MsiInstallScope.PER_MACHINE, fixture.oldProductCode)
                MsiUninstallOutcome.Removed
            }

            val outcome = migration.run(MigrationTrigger.INSTALLER_MANUAL)
            assertIs<MigrationOutcome.Completed>(outcome)
            assertTrue(fixture.dataFile.isFile, "deleted cache DB must be restored even when dataDirectory remained")
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
            assertEquals("setting=newer-value", settingsFile.readText(), "existing newer file must not be overwritten")
        }
    }

    @Test
    fun conflictingPendingFilesRetainARecoverableEncryptedSnapshot() {
        for (changed in listOf("cut", "other-data")) {
            withFixture { fixture ->
                val pending = File(fixture.dataDirectory, "personal-sync/pending.bin")
                pending.parentFile.mkdirs()
                pending.writeText("saved-data")
                var attempts = 0
                val migration = migration(fixture) {
                    attempts++
                    simulateOldUninstall(fixture)
                    pending.parentFile.mkdirs()
                    pending.writeText(changed)
                    MsiUninstallOutcome.Removed
                }
                assertIs<MigrationOutcome.Completed>(migration.run(MigrationTrigger.INSTALLER_MANUAL))
                assertEquals(changed, pending.readText())
                assertFalse(fixture.backupDirectory.exists())
                val detail = assertNotNull(fixture.journalStore.read()).detail
                assertTrue(detail.startsWith("migrated:backup-conflict-"))
                val archive = File(fixture.stateDirectory, detail.substringAfter(':'))
                assertRestrictedToCurrentUser(archive)
                assertRestrictedToCurrentUser(File(archive, "data.bin"))
                assertRestrictedToCurrentUser(File(archive, "prefs.bin"))
                val archivedJournal = assertNotNull(MigrationJournalStore(archive).read())
                assertEquals(MigrationPhase.INTERRUPTED, archivedJournal.phase)

                // 在隔离目录中用原迁移恢复路径读取归档，确认旧数据与偏好都还在。
                assertTrue(pending.delete())
                removePreferences(fixture)
                assertTrue(archive.copyRecursively(fixture.backupDirectory))
                assertTrue(fixture.journalStore.write(archivedJournal))
                assertIs<MigrationOutcome.Completed>(migration.run(MigrationTrigger.AUTOMATIC_STARTUP))
                assertEquals(1, attempts)
                assertEquals("saved-data", pending.readText())
                assertTrue(fixture.preferencesStore.exists())
                assertFalse(pending.parentFile.listFiles().orEmpty().any { it.name.startsWith(".bjtu-restore-") })
            }
        }
    }

    @Test
    fun conflictArchiveFailureDoesNotDiscardTheBackup() {
        withFixture { fixture ->
            val migration = migration(fixture) {
                fixture.registry.removeProduct(MsiInstallScope.PER_MACHINE, fixture.oldProductCode)
                File(fixture.dataDirectory, "settings-test.txt").writeText("cut")
                // 归档元数据无法落盘，必须保留原始加密备份。
                assertTrue(File(fixture.backupDirectory, "journal.tmp").mkdir())
                MsiUninstallOutcome.Removed
            }
            assertIs<MigrationOutcome.Failed>(migration.run(MigrationTrigger.INSTALLER_MANUAL))
            assertTrue(File(fixture.backupDirectory, "data.bin").isFile)
            assertTrue(File(fixture.backupDirectory, "prefs.bin").isFile)
            assertTrue(fixture.journalStore.read()?.phase != MigrationPhase.COMPLETED)
        }
    }

    @Test
    fun recreatedDatabaseIsAConflictAndNeverDiscardsBackupOnRetry() {
        withFixture { fixture ->
            var attempts = 0
            val migration = migration(fixture, install = { error("must not install") }) {
                attempts++
                simulateOldUninstall(fixture)
                fixture.dataDirectory.mkdirs()
                fixture.dataFile.writeText("empty-new-db")
                MsiUninstallOutcome.Removed
            }
            repeat(2) {
                assertIs<MigrationOutcome.Failed>(migration.run(MigrationTrigger.INSTALLER_MANUAL))
                assertEquals("empty-new-db", fixture.dataFile.readText())
                assertTrue(File(fixture.backupDirectory, "data.bin").isFile)
            }
            assertEquals(1, attempts)
        }
    }

    @Test
    fun migrationQuotesOnlyTheInstallDirValueForWindowsInstaller() {
        val msi = File("""C:\Users\Test User\AppData\Local\bjtu-test\payload.msi""")
        for (dir in listOf(
            File("""C:\Users\Test User\AppData\Local\交大自由行 KMP"""),
            File("""D:\Apps & Tools (校园)\交大自由行 KMP"""),
            File("""D:\BJTU"""),
        )) {
            assertEquals(
                """msiexec.exe /i "$msi" INSTALLDIR="$dir" /passive /norestart""",
                migrationMsiCommandLine(msi, dir),
            )
        }
        val invalid = File("""D:\Apps" EXTRA="value""")
        assertFailsWith<IllegalArgumentException> { migrationMsiCommandLine(msi, invalid) }
        assertFailsWith<IllegalArgumentException> { migrationMsiCommandLine(invalid, File("D:\\BJTU")) }
    }

    @Test
    fun setupRestoresBeforeInstallAndRetriesWithoutSecondRemoval() {
        withFixture { fixture ->
            var installs = 0
            var removals = 0
            val migration = migration(fixture, install = {
                assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
                assertTrue(fixture.backupDirectory.isDirectory)
                ++installs == 2
            }) {
                removals++
                simulateOldUninstall(fixture)
            }
            assertIs<MigrationOutcome.Failed>(migration.run(MigrationTrigger.INSTALLER_MANUAL))
            assertTrue(fixture.backupDirectory.isDirectory)
            assertIs<MigrationOutcome.Completed>(migration.run(MigrationTrigger.INSTALLER_MANUAL))
            assertEquals(1, removals)
            assertEquals(2, installs)
            assertFalse(fixture.backupDirectory.exists())
        }
    }

    @Test
    fun cancelledSetupDoesNotInstallOrRemoveOldProduct() {
        withFixture { fixture ->
            val migration = migration(fixture, install = { error("cancelled") }) { MsiUninstallOutcome.Cancelled }
            assertIs<MigrationOutcome.Cancelled>(migration.run(MigrationTrigger.INSTALLER_MANUAL))
            assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
            assertIs<MigrationPlan.MigrateDefaultPerMachine>(migration.inspect())
        }
    }

    @Test
    fun legacyBackgroundProcessBlocksMigrationBeforeBackup() {
        withFixture { fixture ->
            val lease = checkNotNull(team.bjtuss.bjtuselfservice.shared.agent.holdAgentAppLock(fixture.dataDirectory))
            lease.use {
                val migration = migration(fixture) { error("old process is running") }
                assertIs<MigrationOutcome.Busy>(migration.run(MigrationTrigger.INSTALLER_MANUAL))
                assertFalse(fixture.backupDirectory.exists())
            }
        }
    }

    @Test
    fun sqliteSettingsSurviveDestructiveLegacyRemoval() {
        withFixture { fixture ->
            assertTrue(fixture.dataFile.delete())
            val url = "jdbc:sqlite:" + fixture.dataFile.absolutePath
            val settings = listOf("homework_filter_courses", "physics", "lab", "demo", "citel")
            java.sql.DriverManager.getConnection(url).use { db ->
                db.createStatement().use { sql ->
                    sql.execute("CREATE TABLE settings (name TEXT PRIMARY KEY, value TEXT)")
                    settings.forEach { sql.execute("INSERT INTO settings VALUES ('$it', 'fixture')") }
                }
            }
            val before = fixture.dataFile.readBytes()
            val migration = migration(fixture) { simulateOldUninstall(fixture) }
            assertIs<MigrationOutcome.Completed>(migration.run(MigrationTrigger.INSTALLER_MANUAL))
            assertContentEquals(before, fixture.dataFile.readBytes())
            java.sql.DriverManager.getConnection(url).use { db ->
                db.createStatement().use { sql ->
                    val rows = sql.executeQuery("SELECT name FROM settings WHERE value='fixture'")
                    val restored = mutableSetOf<String>()
                    while (rows.next()) restored.add(rows.getString(1))
                    assertEquals(settings.toSet(), restored)
                }
            }
        }
    }

    @Test
    fun writableCustomDirectoryChangesScopeOnceWithoutChangingPath() {
        withFixture(oldCustomDirectory = true) { fixture ->
            val order = mutableListOf<String>()
            val migration = migration(fixture, targetDir = fixture.oldDirectory, install = {
                order += "install"
                assertEquals(fixture.cacheMarker, fixture.dataFile.readText())
                File(fixture.oldDirectory, "app/base-manifest.txt").writeText("new")
                true
            }) {
                order += "uninstall"
                simulateOldUninstall(fixture)
            }
            assertIs<MigrationOutcome.Completed>(migration.run(MigrationTrigger.INSTALLER_MANUAL))
            assertEquals(listOf("uninstall", "install"), order)
            assertEquals(fixture.oldDirectory.absolutePath, fixture.journalStore.read()?.newInstallDirectory)
        }
    }

    @Test
    fun runtimeLeaseSeparatesHeldLockFromPendingBackupAndReportsSetupHint() {
        val root = Files.createTempDirectory("bjtu-runtime-lease-test-").toFile()
        try {
            val state = File(root, WINDOWS_MIGRATION_STATE_DIRECTORY_NAME).apply { mkdirs() }
            assertEquals(RuntimeLeaseResult.ACQUIRED, WindowsInstallMigrationCli.acquireRuntimeLease(state))
            WindowsInstallMigrationCli.releaseRuntimeLease()

            // 另一通道已持独占锁时必须是 BUSY（同一 JVM 下 tryLock 会抛 OverlappingFileLockException）。
            val lockChannel = FileChannel.open(
                File(state, ".migration.lock").toPath(),
                StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE,
            )
            try {
                val exclusive = lockChannel.lock()
                try {
                    assertEquals(RuntimeLeaseResult.BUSY, WindowsInstallMigrationCli.acquireRuntimeLease(state))
                } finally {
                    exclusive.release()
                }
            } finally {
                lockChannel.close()
            }

            assertTrue(File(state, "backup").mkdirs())
            assertEquals(RuntimeLeaseResult.PENDING_BACKUP, WindowsInstallMigrationCli.acquireRuntimeLease(state))
            WindowsInstallMigrationCli.releaseRuntimeLease()
            assertTrue(WindowsInstallMigrationCli.startupBlockedMessage(RuntimeLeaseResult.PENDING_BACKUP)!!.contains("Setup.exe"))
            assertTrue(WindowsInstallMigrationCli.startupBlockedMessage(RuntimeLeaseResult.PENDING_BACKUP)!!.contains("迁移"))
            assertNull(WindowsInstallMigrationCli.startupBlockedMessage(RuntimeLeaseResult.ACQUIRED))
            assertNotNull(WindowsInstallMigrationCli.startupBlockedMessage(RuntimeLeaseResult.BUSY))

            // 目录已清掉（恢复/清理之后）即可重新取得启动租约。
            assertTrue(File(state, "backup").deleteRecursively())
            assertEquals(RuntimeLeaseResult.ACQUIRED, WindowsInstallMigrationCli.acquireRuntimeLease(state))
        } finally {
            WindowsInstallMigrationCli.releaseRuntimeLease()
            root.deleteRecursively()
        }
    }
}
