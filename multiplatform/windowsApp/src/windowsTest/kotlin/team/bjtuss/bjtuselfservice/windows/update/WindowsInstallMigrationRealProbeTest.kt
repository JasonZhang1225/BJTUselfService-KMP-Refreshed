package team.bjtuss.bjtuselfservice.windows.update

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.windows.Dpapi

/**
 * Opt-in read-only probe against this Windows machine's real MSI registration.
 * It runs only when BJTU_REAL_REGISTRY_PROBE=1 so CI and normal developer test
 * runs stay hermetic (the test returns early, counting as passed, without
 * touching any real installation or user data). When enabled it verifies the
 * production JNA registry reader can locate a real legacy default per-machine
 * installation through its UpgradeCode/ProductCode/InstallLocation/scope and
 * actual executable path, without creating any directories or changing state.
 */
class WindowsInstallMigrationRealProbeTest {
    @Test
    fun productionRegistryReaderDetectsRealLegacyPerMachineInstallReadOnly() {
        if (System.getenv("BJTU_REAL_REGISTRY_PROBE") != "1") return
        val registry = JnaWindowsMsiRegistryView()
        val packedLegacy = packWindowsInstallerGuid(WINDOWS_LEGACY_PER_MACHINE_UPGRADE_CODE)!!
        assertEquals("E2C1A3F846B719D45A0EC2B9F6D4A871", packedLegacy)
        val mapped = registry.upgradeCodeProducts(packedLegacy)
        println("legacy-mapped-products=" + mapped.joinToString(",") { "${it.first.name}:${it.second}" })
        val perMachine = mapped.filter { it.first == MsiInstallScope.PER_MACHINE }.map { it.second }
        val registrations = perMachine.mapNotNull { registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, it) }
        println("per-machine-registrations=" + registrations.joinToString("; ") {
            "${it.productCode}|${it.displayName}|${it.installLocation}"
        })
        assertTrue(registrations.isNotEmpty(), "expected a real legacy per-machine product registered through its UpgradeCode")
        val legacy = registrations.firstOrNull { it.displayName == "交大自由行 KMP" }
        assertNotNull(legacy, "expected the real 交大自由行 KMP per-machine product")
        assertEquals(MsiInstallScope.PER_MACHINE, legacy.scope)
        val location = File(legacy.installLocation!!.trim().trimEnd('\\', '/'))
        println("legacy-install-location=${location.absolutePath}")
        assertTrue(File(location, "交大自由行 KMP.exe").isFile, "real legacy executable should exist on disk")
        assertTrue(File(location, "app").isDirectory)
        val temp = Files.createTempDirectory("bjtu-real-probe-").toFile()
        try {
            val migration = WindowsInstallMigration(
                installedApp = InstalledWindowsApp(
                    File(location, "交大自由行 KMP.exe"),
                    location,
                ),
                expectedPackageName = "交大自由行 KMP",
                dataDirectory = File(temp, "data"),
                stateDirectory = File(temp, "state"),
                localAppDataDirectory = File(System.getenv("LOCALAPPDATA") ?: temp.absolutePath),
                programFilesDirectory = File(System.getenv("ProgramFiles") ?: "C:\\Program Files"),
                otherUsersProbe = WindowsProfileOtherUserAppDataProbe(),
            )
            val otherProfiles = WindowsProfileOtherUserAppDataProbe()
                .profilesWithAppData(parseMsiInstallDate(legacy.installDate))
            println("legacy-install-date=${legacy.installDate} other-profiles-using-app=${otherProfiles.size}")
            val plan = migration.inspect()
            println("migration-plan=${plan::class.simpleName}")
            val migrate = assertIs<MigrationPlan.MigrateDefaultPerMachine>(plan)
            assertEquals("交大自由行 KMP", migrate.product.displayName)
            assertEquals(WINDOWS_PACKAGE_VENDOR, migrate.product.publisher)
            assertEquals(location.absoluteFile.normalize(), migrate.installDirectory.absoluteFile.normalize())
            assertTrue(migrate.executable.isFile)
            assertTrue(!temp.exists() || temp.listFiles().orEmpty().all { it.name != "state" }, "inspect must be read-only")
        } finally {
            temp.deleteRecursively()
        }
    }
}
