package team.bjtuss.bjtuselfservice.windows.update

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinDef.DWORD
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.ptr.IntByReference
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.charset.StandardCharsets
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.BasicFileAttributes
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.EnumSet
import java.util.Properties
import java.util.UUID
import java.util.prefs.Preferences
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.windows.Dpapi
import team.bjtuss.bjtuselfservice.windows.autostartCommand
import team.bjtuss.bjtuselfservice.windows.startupApprovedEnabled
import team.bjtuss.bjtuselfservice.windows.useSecretBytes

/**
 * UpgradeCode used by legacy default per-machine builds of this application.
 * The new per-user MSI intentionally uses a separate UpgradeCode: Windows
 * Installer cannot perform a cross-scope (per-machine <-> per-user) in-place
 * MajorUpgrade and would fail trying to remove the old per-machine product
 * without administrator rights. The migration helper identifies the old
 * product through this legacy code, never through the new per-user code.
 */
internal const val WINDOWS_LEGACY_PER_MACHINE_UPGRADE_CODE = "8f3a1c2e-7b64-4d91-a5e0-2c9b6f4d8a17"
internal const val WINDOWS_PACKAGE_VENDOR = "BJTUselfService Contributors"
internal const val WINDOWS_APP_DATA_DIRECTORY_NAME = "BJTUselfServiceKMP"
internal const val WINDOWS_MIGRATION_STATE_DIRECTORY_NAME = "BJTUselfServiceKMP-install-migration"
internal const val WINDOWS_CACHE_DATABASE_NAME = "bjtuselfservice_cache.db"
internal const val WINDOWS_PREFERENCES_REGISTRY_KEY =
    "Software\\JavaSoft\\Prefs\\team\\bjtuss\\bjtuselfservice"

internal enum class MsiInstallScope {
    PER_USER,
    PER_MACHINE,
}

internal fun MsiInstallScope.hive(): WinReg.HKEY = when (this) {
    MsiInstallScope.PER_USER -> WinReg.HKEY_CURRENT_USER
    MsiInstallScope.PER_MACHINE -> WinReg.HKEY_LOCAL_MACHINE
}

internal data class WindowsInstallRegistration(
    val productCode: String,
    val scope: MsiInstallScope,
    val displayName: String?,
    val publisher: String?,
    val displayVersion: String?,
    val installLocation: String?,
    val installDate: String? = null,
)

/**
 * Packs a GUID the way Windows Installer stores ProductCode / UpgradeCode
 * names under HKLM/HKCU\\SOFTWARE\\Classes\\Installer\\{Products,UpgradeCodes}.
 */
internal fun packWindowsInstallerGuid(guid: String): String? {
    val trimmed = guid.trim().trim('{', '}').uppercase()
    if (!Regex("[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}").matches(trimmed)) return null
    val parts = trimmed.split('-')
    val last = parts[3] + parts[4]
    val builder = StringBuilder(32)
    builder.append(parts[0].reversed())
    builder.append(parts[1].reversed())
    builder.append(parts[2].reversed())
    var i = 0
    while (i < last.length) {
        builder.append(last[i + 1]).append(last[i])
        i += 2
    }
    return builder.toString()
}

/** Unpacks a registry packed GUID back into the canonical {XXXXXXXX-....} form. */
internal fun unpackWindowsInstallerPackedGuid(packed: String): String? {
    val value = packed.trim().uppercase()
    if (!Regex("[0-9A-F]{32}").matches(value)) return null
    val tail = (16 until 32 step 2).map { value[it + 1].toString() + value[it] }.joinToString("")
    return "{${value.substring(0, 8).reversed()}-${value.substring(8, 12).reversed()}-" +
        "${value.substring(12, 16).reversed()}-${tail.substring(0, 4)}-${tail.substring(4)}}"
}

internal fun normalizedWindowsPath(value: String?): String {
    if (value == null) return ""
    val cleaned = value.trim().trim('"').replace('/', '\\').trimEnd('\\', '/')
    if (cleaned.isEmpty()) return ""
    return runCatching { File(cleaned).toPath().toAbsolutePath().normalize().toString() }
        .getOrElse { cleaned }
        .lowercase()
}

internal interface WindowsMsiRegistryView {
    fun upgradeCodeProducts(packedUpgradeCode: String): List<Pair<MsiInstallScope, String>>
    fun readUninstallProduct(scope: MsiInstallScope, productCode: String): WindowsInstallRegistration?
    fun allUninstallProducts(): List<WindowsInstallRegistration>
}

internal class JnaWindowsMsiRegistryView : WindowsMsiRegistryView {
    private fun readString(root: WinReg.HKEY, key: String, name: String): String? = runCatching {
        if (Advapi32Util.registryValueExists(root, key, name)) {
            Advapi32Util.registryGetStringValue(root, key, name)
        } else {
            null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    override fun upgradeCodeProducts(packedUpgradeCode: String): List<Pair<MsiInstallScope, String>> {
        val result = mutableListOf<Pair<MsiInstallScope, String>>()
        for (scope in MsiInstallScope.entries) {
            val key = "SOFTWARE\\Classes\\Installer\\UpgradeCodes\\$packedUpgradeCode"
            val root = scope.hive()
            val names = runCatching {
                if (!Advapi32Util.registryKeyExists(root, key)) return@runCatching emptyList()
                Advapi32Util.registryGetValues(root, key).keys.toList()
            }.getOrElse { emptyList() }
            for (name in names) {
                val unpacked = unpackWindowsInstallerPackedGuid(name) ?: continue
                result += scope to unpacked
            }
        }
        return result
    }

    /**
     * Windows Installer writes per-user ARP/Uninstall entries under HKLM on
     * current Windows builds as well, so scope must be classified from the
     * product registration keys, not from the Uninstall hive:
     *  - HKCU\\SOFTWARE\\Microsoft\\Installer\\Products\\<packed>  -> per-user (Assignment=0)
     *  - HKLM\\SOFTWARE\\Classes\\Installer\\Products\\<packed>  -> per-machine (Assignment=1)
     */
    private fun productScope(productCode: String): MsiInstallScope? {
        val packed = packWindowsInstallerGuid(productCode) ?: return null
        val perUser = runCatching {
            Advapi32Util.registryKeyExists(
                WinReg.HKEY_CURRENT_USER,
                "SOFTWARE\\Microsoft\\Installer\\Products\\$packed",
            )
        }.getOrDefault(false)
        if (perUser) return MsiInstallScope.PER_USER
        val perMachine = runCatching {
            Advapi32Util.registryKeyExists(
                WinReg.HKEY_LOCAL_MACHINE,
                "SOFTWARE\\Classes\\Installer\\Products\\$packed",
            )
        }.getOrDefault(false)
        return if (perMachine) MsiInstallScope.PER_MACHINE else null
    }

    private fun arpKey(productCode: String): Pair<WinReg.HKEY, String>? {
        for (root in listOf(WinReg.HKEY_CURRENT_USER, WinReg.HKEY_LOCAL_MACHINE)) {
            val key = "SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\$productCode"
            if (runCatching { Advapi32Util.registryKeyExists(root, key) }.getOrDefault(false)) return root to key
        }
        return null
    }

    override fun readUninstallProduct(scope: MsiInstallScope, productCode: String): WindowsInstallRegistration? {
        if (productScope(productCode) != scope) return null
        val (root, key) = arpKey(productCode) ?: return null
        return WindowsInstallRegistration(
            productCode = productCode,
            scope = scope,
            displayName = readString(root, key, "DisplayName"),
            publisher = readString(root, key, "Publisher"),
            displayVersion = readString(root, key, "DisplayVersion"),
            installLocation = readString(root, key, "InstallLocation"),
            installDate = readString(root, key, "InstallDate"),
        )
    }

    override fun allUninstallProducts(): List<WindowsInstallRegistration> {
        val result = mutableListOf<WindowsInstallRegistration>()
        val seen = linkedSetOf<String>()
        for (root in listOf(WinReg.HKEY_CURRENT_USER, WinReg.HKEY_LOCAL_MACHINE)) {
            val base = "SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Uninstall"
            val names = runCatching {
                if (!Advapi32Util.registryKeyExists(root, base)) return@runCatching emptyList()
                Advapi32Util.registryGetKeys(root, base).toList()
            }.getOrElse { emptyList() }
            for (name in names) {
                if (!name.startsWith("{") || !name.endsWith("}")) continue
                if (!seen.add(name)) continue
                val scope = productScope(name) ?: continue
                readUninstallProduct(scope, name)?.let { result += it }
            }
        }
        return result
    }
}

internal interface OtherUserAppDataProbe {
    /**
     * Profile identifiers of other Windows users that have (or may have) this
     * app's local data. [sinceMillis] is the legacy per-machine install date:
     * profiles last loaded before then cannot have used that installation.
     */
    fun profilesWithAppData(sinceMillis: Long? = null): List<String>
}

/** Parses the MSI ARP InstallDate (YYYYMMDD) to local start-of-day epoch millis. */
internal fun parseMsiInstallDate(value: String?): Long? {
    val text = value?.trim().orEmpty()
    if (!Regex("^\\d{8}$").matches(text)) return null
    return runCatching {
        LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE)
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }.getOrNull()
}

internal class WindowsProfileOtherUserAppDataProbe(
    private val appDataDirectoryName: String = WINDOWS_APP_DATA_DIRECTORY_NAME,
    private val currentProfile: File? = System.getenv("USERPROFILE")?.takeIf { it.isNotBlank() }?.let(::File),
) : OtherUserAppDataProbe {
    override fun profilesWithAppData(sinceMillis: Long?): List<String> {
        val result = mutableListOf<String>()
        val root = WinReg.HKEY_LOCAL_MACHINE
        val listKey = "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion\\ProfileList"
        val subkeys = runCatching { Advapi32Util.registryGetKeys(root, listKey).toList() }.getOrElse { emptyList() }
        val currentNormalized = currentProfile?.let { normalizedWindowsPath(it.absolutePath) }.orEmpty()
        for (sid in subkeys) {
            if (!sid.startsWith("S-1-5-21-", ignoreCase = true)) continue
            val profileKey = "$listKey\\$sid"
            val profileImage = runCatching {
                Advapi32Util.registryGetStringValue(root, profileKey, "ProfileImagePath")
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: continue
            if (normalizedWindowsPath(profileImage) == currentNormalized) continue
            val profileDirectory = File(profileImage)
            if (!runCatching { profileDirectory.isDirectory }.getOrDefault(false)) continue
            val lastLoadedMillis = readProfileLoadTimeMillis(profileKey)
                ?: runCatching { profileDirectory.lastModified() }.getOrNull()
            if (sinceMillis != null && lastLoadedMillis != null && lastLoadedMillis < sinceMillis) {
                // This profile was not loaded on/after the legacy per-machine
                // product install date, so it cannot have used that install.
                continue
            }
            val appData = File(File(profileDirectory, "AppData\\Local"), appDataDirectoryName)
            val attrs = Kernel32.INSTANCE.GetFileAttributes(appData.absolutePath)
            if (attrs != INVALID_FILE_ATTRIBUTES) {
                result += sid
                continue
            }
            val error = Native.getLastError()
            if (error == ERROR_FILE_NOT_FOUND || error == ERROR_PATH_NOT_FOUND) continue
            // Access denied or any unknown failure for a profile active since
            // installation: conservatively keep the old per-machine product.
            result += sid
        }
        return result
    }

    private fun readProfileLoadTimeMillis(profileKey: String): Long? {
        val root = WinReg.HKEY_LOCAL_MACHINE
        val low = runCatching { Advapi32Util.registryGetIntValue(root, profileKey, "LocalProfileLoadTimeLow") }
            .getOrNull()?.toLong()?.and(0xFFFFFFFFL) ?: return null
        val high = runCatching { Advapi32Util.registryGetIntValue(root, profileKey, "LocalProfileLoadTimeHigh") }
            .getOrNull()?.toLong()?.and(0xFFFFFFFFL) ?: return null
        if (low == 0L && high == 0L) return null
        val fileTime = (high shl 32) or low
        return fileTime / 10_000L - WINDOWS_TO_UNIX_EPOCH_MILLIS
    }

    private companion object {
        const val INVALID_FILE_ATTRIBUTES = -1
        const val ERROR_FILE_NOT_FOUND = 2
        const val ERROR_PATH_NOT_FOUND = 3
        const val WINDOWS_TO_UNIX_EPOCH_MILLIS = 11_644_473_600_000L
    }
}

internal interface WindowsPreferencesSnapshotStore {
    fun exists(): Boolean
    fun capture(): ByteArray
    /** Restores captured keys/values that are missing, never overwriting newer existing values. */
    fun restoreMissing(plainSnapshot: ByteArray): Boolean
    fun verifyUsable(plainSnapshot: ByteArray): Boolean
}

/**
 * Captures the Java Preferences subtree at HKCU\\Software\\JavaSoft\\Prefs\\team\\bjtuss\\bjtuselfservice
 * as raw registry values (Java Preferences on Windows stores values as REG_SZ).
 * The plaintext snapshot is only held in memory and is written to disk encrypted.
 */
internal class JnaWindowsPreferencesSnapshotStore(
    private val registryKey: String = WINDOWS_PREFERENCES_REGISTRY_KEY,
) : WindowsPreferencesSnapshotStore {
    private val root = WinReg.HKEY_CURRENT_USER

    private data class Node(val relativePath: String, val values: LinkedHashMap<String, String>)

    override fun exists(): Boolean = runCatching { Advapi32Util.registryKeyExists(root, registryKey) }.getOrDefault(false)

    override fun capture(): ByteArray {
        val nodes = mutableListOf<Node>()
        if (exists()) collect(registryKey, "", nodes)
        return serialize(nodes)
    }

    private fun collect(fullKey: String, relativePath: String, out: MutableList<Node>) {
        val values = linkedMapOf<String, String>()
        val valueNames = Advapi32Util.registryGetValues(root, fullKey).keys.toList()
        for (name in valueNames.sorted()) {
            values[name] = Advapi32Util.registryGetStringValue(root, fullKey, name)
        }
        out += Node(relativePath, values)
        val children = Advapi32Util.registryGetKeys(root, fullKey).toList()
        for (child in children.sorted()) {
            collect("$fullKey\\$child", if (relativePath.isEmpty()) child else "$relativePath\\$child", out)
        }
    }

    override fun restoreMissing(plainSnapshot: ByteArray): Boolean = runCatching {
        val nodes = deserialize(plainSnapshot)
        for (node in nodes) {
            val fullKey = fullKeyFor(node.relativePath)
            if (!ensureKey(fullKey)) return false
            for ((name, value) in node.values) {
                if (!Advapi32Util.registryValueExists(root, fullKey, name)) {
                    Advapi32Util.registrySetStringValue(root, fullKey, name, value)
                }
            }
        }
        true
    }.getOrDefault(false)

    override fun verifyUsable(plainSnapshot: ByteArray): Boolean = runCatching {
        val nodes = deserialize(plainSnapshot)
        if (nodes.isEmpty()) return true
        for (node in nodes) {
            val fullKey = fullKeyFor(node.relativePath)
            if (!Advapi32Util.registryKeyExists(root, fullKey)) return false
            for ((name, value) in node.values) {
                if (!Advapi32Util.registryValueExists(root, fullKey, name)) return false
                if (Advapi32Util.registryGetStringValue(root, fullKey, name) != value) return false
            }
        }
        true
    }.getOrDefault(false)

    private fun fullKeyFor(relativePath: String): String =
        if (relativePath.isEmpty()) registryKey else "$registryKey\\$relativePath"

    private fun ensureKey(fullKey: String): Boolean {
        if (runCatching { Advapi32Util.registryKeyExists(root, fullKey) }.getOrDefault(false)) return true
        val segments = fullKey.split('\\').filter { it.isNotEmpty() }
        val path = StringBuilder()
        for (segment in segments) {
            if (path.isNotEmpty()) path.append('\\')
            path.append(segment)
            val partial = path.toString()
            if (!runCatching { Advapi32Util.registryKeyExists(root, partial) }.getOrDefault(false)) {
                Advapi32Util.registryCreateKey(root, partial)
            }
        }
        return runCatching { Advapi32Util.registryKeyExists(root, fullKey) }.getOrDefault(false)
    }

    private fun serialize(nodes: List<Node>): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            output.writeInt(1)
            output.writeInt(nodes.size)
            for (node in nodes) {
                writeString(output, node.relativePath)
                output.writeInt(node.values.size)
                for ((name, value) in node.values) {
                    writeString(output, name)
                    writeString(output, value)
                }
            }
        }
        return bytes.toByteArray()
    }

    private fun deserialize(bytes: ByteArray): List<Node> {
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            val version = input.readInt()
            require(version == 1) { "unsupported preferences snapshot version" }
            val count = input.readInt()
            require(count in 0..MAX_NODES) { "invalid preferences node count" }
            val nodes = ArrayList<Node>(count)
            for (i in 0 until count) {
                val path = readString(input)
                val valueCount = input.readInt()
                require(valueCount in 0..MAX_VALUES_PER_NODE) { "invalid preferences value count" }
                val values = linkedMapOf<String, String>()
                for (j in 0 until valueCount) {
                    val name = readString(input)
                    val value = readString(input)
                    values[name] = value
                }
                nodes += Node(path, values)
            }
            return nodes
        }
    }

    private fun writeString(output: DataOutputStream, value: String) {
        val encoded = value.toByteArray(StandardCharsets.UTF_8)
        require(encoded.size <= MAX_STRING_BYTES) { "preferences value too large" }
        output.writeInt(encoded.size)
        output.write(encoded)
    }

    private fun readString(input: DataInputStream): String {
        val length = input.readInt()
        require(length in 0..MAX_STRING_BYTES) { "invalid preferences string length" }
        val bytes = ByteArray(length)
        input.readFully(bytes)
        return String(bytes, StandardCharsets.UTF_8)
    }

    private companion object {
        const val MAX_NODES = 4096
        const val MAX_VALUES_PER_NODE = 4096
        const val MAX_STRING_BYTES = 4 * 1024 * 1024
    }
}

internal interface MigrationBackupCrypto {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(cipher: ByteArray): ByteArray
}

internal object DpapiMigrationBackupCrypto : MigrationBackupCrypto {
    private val entropy = "team.bjtuss.bjtuselfservice.kmp.install-migration.v1".toByteArray(StandardCharsets.UTF_8)
    override fun encrypt(plain: ByteArray): ByteArray = Dpapi.cryptProtect(plain, entropy)
    override fun decrypt(cipher: ByteArray): ByteArray = Dpapi.cryptUnprotect(cipher, entropy)
}

internal object WindowsAclLockdown {
    /** Restricts a file or directory DACL to the current user only. */
    fun lockCurrentUser(target: File): Boolean = runCatching {
        val path = target.toPath()
        val view = Files.getFileAttributeView(path, AclFileAttributeView::class.java) ?: return false
        val principal = path.fileSystem.userPrincipalLookupService
            .lookupPrincipalByName(System.getProperty("user.name"))
        val entry = AclEntry.newBuilder()
            .setType(AclEntryType.ALLOW)
            .setPrincipal(principal)
            .setPermissions(EnumSet.allOf(AclEntryPermission::class.java))
            .build()
        view.acl = listOf(entry)
        val current = view.acl
        current.isNotEmpty() && current.all {
            it.type() == AclEntryType.ALLOW && it.principal().name.equals(principal.name, ignoreCase = true)
        }
    }.getOrDefault(false)
}

internal interface StartupEntryMigrator {
    /**
     * After the old per-machine product is removed, clears HKCU startup pointers
     * that referenced the old executable and preserves an enabled startup choice
     * by pointing it at the new per-user executable.
     */
    fun migrate(oldExecutable: File, newExecutable: File): Boolean
}

internal class JnaStartupEntryMigrator(
    private val runKey: String = "Software\\Microsoft\\Windows\\CurrentVersion\\Run",
    private val approvedKey: String =
        "Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\StartupApproved\\Run",
    private val valueName: String = "BJTUselfServiceKMP",
) : StartupEntryMigrator {
    override fun migrate(oldExecutable: File, newExecutable: File): Boolean = runCatching {
        val root = WinReg.HKEY_CURRENT_USER
        if (!Advapi32Util.registryValueExists(root, runKey, valueName)) return true
        val raw = Advapi32Util.registryGetStringValue(root, runKey, valueName)
        val oldDirectory = oldExecutable.parentFile?.absolutePath.orEmpty()
        val pointsToOld = oldDirectory.isNotEmpty() &&
            (raw.contains(oldDirectory, ignoreCase = true) || raw.contains(oldExecutable.absolutePath, ignoreCase = true))
        if (!pointsToOld) return true
        val approved = if (runCatching { Advapi32Util.registryKeyExists(root, approvedKey) }.getOrDefault(false) &&
            runCatching { Advapi32Util.registryValueExists(root, approvedKey, valueName) }.getOrDefault(false)
        ) {
            runCatching { Advapi32Util.registryGetBinaryValue(root, approvedKey, valueName) }.getOrNull()
        } else {
            null
        }
        val enabled = startupApprovedEnabled(approved)
        Advapi32Util.registryDeleteValue(root, runKey, valueName)
        if (approved != null) {
            runCatching { Advapi32Util.registryDeleteValue(root, approvedKey, valueName) }
        }
        if (enabled) {
            Advapi32Util.registrySetStringValue(root, runKey, valueName, autostartCommand(newExecutable.absolutePath))
        }
        true
    }.getOrDefault(false)
}

internal enum class MigrationPhase {
    NONE,
    DETECTED,

    /** 迁移已开始写加密备份，但 BACKED_UP 尚未落盘；恢复时需确认备份完整或清理残缺目录。 */
    BACKING_UP,
    BACKED_UP,
    UNINSTALLING,
    COMPLETED,
    CANCELLED_ELEVATION,
    FAILED,
    INTERRUPTED,
    KEPT_CUSTOM_DIRECTORY,
    KEPT_OTHER_USERS,
}

internal data class MigrationJournal(
    val phase: MigrationPhase = MigrationPhase.NONE,
    val oldProductCode: String = "",
    val oldInstallLocation: String = "",
    val oldExecutable: String = "",
    val newInstallDirectory: String = "",
    val newVersion: String = "",
    val updatedAtMillis: Long = 0L,
    val detail: String = "",
)

internal class MigrationJournalStore(private val stateDirectory: File) {
    val journalFile: File = File(stateDirectory, "journal.properties")

    fun read(): MigrationJournal? {
        if (!journalFile.isFile) return null
        return runCatching {
            val properties = Properties()
            journalFile.reader(StandardCharsets.UTF_8).use { properties.load(it) }
            val phase = runCatching {
                MigrationPhase.valueOf(properties.getProperty("phase", MigrationPhase.NONE.name))
            }.getOrDefault(MigrationPhase.INTERRUPTED)
            MigrationJournal(
                phase = phase,
                oldProductCode = properties.getProperty("oldProductCode").orEmpty(),
                oldInstallLocation = properties.getProperty("oldInstallLocation").orEmpty(),
                oldExecutable = properties.getProperty("oldExecutable").orEmpty(),
                newInstallDirectory = properties.getProperty("newInstallDirectory").orEmpty(),
                newVersion = properties.getProperty("newVersion").orEmpty(),
                updatedAtMillis = properties.getProperty("updatedAtMillis")?.toLongOrNull() ?: 0L,
                detail = properties.getProperty("detail").orEmpty(),
            )
        }.getOrElse { MigrationJournal(phase = MigrationPhase.INTERRUPTED, detail = "journal_unreadable") }
    }

    fun write(journal: MigrationJournal): Boolean = runCatching {
        if (!stateDirectory.isDirectory && !stateDirectory.mkdirs()) return false
        val properties = Properties()
        properties.setProperty("phase", journal.phase.name)
        properties.setProperty("oldProductCode", journal.oldProductCode)
        properties.setProperty("oldInstallLocation", journal.oldInstallLocation)
        properties.setProperty("oldExecutable", journal.oldExecutable)
        properties.setProperty("newInstallDirectory", journal.newInstallDirectory)
        properties.setProperty("newVersion", journal.newVersion)
        properties.setProperty("updatedAtMillis", journal.updatedAtMillis.toString())
        properties.setProperty("detail", journal.detail)
        val temp = File(stateDirectory, "journal.tmp")
        temp.writer(StandardCharsets.UTF_8).use { properties.store(it, null) }
        WindowsAclLockdown.lockCurrentUser(temp)
        Files.move(
            temp.toPath(),
            journalFile.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE,
        )
        WindowsAclLockdown.lockCurrentUser(journalFile)
        true
    }.getOrDefault(false)
}

internal enum class MigrationTrigger {
    AUTOMATIC_STARTUP,
    INSTALLER_MANUAL,
}

internal sealed interface MigrationPlan {
    data object NoAction : MigrationPlan
    data class MigrateDefaultPerMachine(
        val product: WindowsInstallRegistration,
        val installDirectory: File,
        val executable: File,
    ) : MigrationPlan
    data class KeepCustomDirectory(
        val product: WindowsInstallRegistration,
        val installLocation: String,
    ) : MigrationPlan
    data class KeepForOtherUsers(
        val product: WindowsInstallRegistration,
        val otherProfiles: List<String>,
    ) : MigrationPlan
}

internal sealed interface MigrationOutcome {
    data object NoMigrationNeeded : MigrationOutcome
    data object Completed : MigrationOutcome
    data object Busy : MigrationOutcome
    data object SkippedAfterPreviousAttempt : MigrationOutcome
    data class Cancelled(val oldProductCode: String) : MigrationOutcome
    data class Failed(val reason: String) : MigrationOutcome
    data class KeptCustomDirectory(val installLocation: String) : MigrationOutcome
    data class KeptForOtherUsers(val otherProfileCount: Int) : MigrationOutcome
}

internal sealed interface MsiUninstallOutcome {
    data object Removed : MsiUninstallOutcome
    data object AlreadyAbsent : MsiUninstallOutcome
    data object Cancelled : MsiUninstallOutcome
    data class Failed(val exitCode: Int) : MsiUninstallOutcome
}

internal fun validateMsiProductCode(productCode: String): Boolean =
    Regex("^\\{[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}}").matches(productCode)

internal fun classifyMsiUninstallExit(exitCode: Int): MsiUninstallOutcome = when (exitCode) {
    0, 3010, 1641 -> MsiUninstallOutcome.Removed
    1605 -> MsiUninstallOutcome.AlreadyAbsent
    1223, 1602 -> MsiUninstallOutcome.Cancelled
    else -> MsiUninstallOutcome.Failed(exitCode)
}

/** Requests one foreground UAC prompt only to run msiexec /x on the old per-machine product. */
internal fun runElevatedMsiUninstall(productCode: String): MsiUninstallOutcome {
    if (!validateMsiProductCode(productCode)) return MsiUninstallOutcome.Failed(1603)
    val script = """
        ${'$'}ErrorActionPreference = 'Stop'
        try {
            ${'$'}p = Start-Process -FilePath 'msiexec.exe' -ArgumentList @('/x','$productCode','/passive','/norestart','BJTU_KEEP_USER_DATA=1') -Verb RunAs -Wait -PassThru
            exit ${'$'}p.ExitCode
        } catch {
            ${'$'}e = ${'$'}_.Exception
            while (${'$'}e.InnerException) { ${'$'}e = ${'$'}e.InnerException }
            ${'$'}code = 0
            if (${'$'}e -is [System.ComponentModel.Win32Exception]) { ${'$'}code = ${'$'}e.NativeErrorCode }
            if (${'$'}code -eq 1223) { exit 1223 }
            exit (2000 + ${'$'}code)
        }
    """.trimIndent()
    return try {
        val powerShell = File(System.getenv("SystemRoot") ?: "C:\\Windows", "System32\\WindowsPowerShell\\v1.0\\powershell.exe")
        val executable = if (powerShell.isFile) powerShell.absolutePath else "powershell.exe"
        val process = ProcessBuilder(
            executable, "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", script,
        ).redirectErrorStream(true).start()
        process.inputStream.close()
        val exitCode = process.waitFor()
        classifyMsiUninstallExit(exitCode)
    } catch (_: Exception) {
        MsiUninstallOutcome.Failed(-1)
    }
}

internal class WindowsInstallMigration(
    private val installedApp: InstalledWindowsApp?,
    private val expectedPackageName: String,
    private val dataDirectory: File,
    private val stateDirectory: File,
    private val localAppDataDirectory: File,
    private val programFilesDirectory: File,
    private val registry: WindowsMsiRegistryView = JnaWindowsMsiRegistryView(),
    private val otherUsersProbe: OtherUserAppDataProbe = WindowsProfileOtherUserAppDataProbe(),
    private val preferences: WindowsPreferencesSnapshotStore = JnaWindowsPreferencesSnapshotStore(),
    private val backupCrypto: MigrationBackupCrypto = DpapiMigrationBackupCrypto,
    private val uninstallOldProduct: (String) -> MsiUninstallOutcome = ::runElevatedMsiUninstall,
    private val startupEntries: StartupEntryMigrator = JnaStartupEntryMigrator(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val newVersionLabel: String = "${AppUpdateChecker.CURRENT_VERSION}+${AppUpdateChecker.CURRENT_BUILD}",
    private val installNew: (() -> Boolean)? = null,
    private val upgradeCode: String = WINDOWS_LEGACY_PER_MACHINE_UPGRADE_CODE,
) {
    private val journalStore = MigrationJournalStore(stateDirectory)
    private val backupDirectory = File(stateDirectory, "backup")
    private val lockFile = File(stateDirectory, ".migration.lock")

    companion object {
        fun forSetup(installed: InstalledWindowsApp, install: () -> Boolean): WindowsInstallMigration {
            val localAppData = File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"))

            return WindowsInstallMigration(
                installedApp = installed,
                expectedPackageName = installed.executable.nameWithoutExtension,
                installNew = install,
                dataDirectory = File(localAppData, WINDOWS_APP_DATA_DIRECTORY_NAME),
                stateDirectory = File(localAppData, WINDOWS_MIGRATION_STATE_DIRECTORY_NAME),
                localAppDataDirectory = localAppData,
                programFilesDirectory = File(System.getenv("ProgramFiles") ?: "C:\\Program Files"),
            )
        }

        private const val MAX_BACKUP_FILES = 100_000
        private const val MAX_BACKUP_BYTES = 2L * 1024 * 1024 * 1024
    }

    /** Inspects MSI registration state and the actual installation paths without modifying anything. */
    fun inspect(): MigrationPlan {
        if (expectedPackageName.isBlank()) return MigrationPlan.NoAction
        val packedUpgrade = packWindowsInstallerGuid(upgradeCode) ?: return MigrationPlan.NoAction
        val mapped = registry.upgradeCodeProducts(packedUpgrade)
        val mappedPerMachine = mapped.filter { it.first == MsiInstallScope.PER_MACHINE }.map { it.second }.toSet()
        val all = registry.allUninstallProducts()
        val perMachine = linkedMapOf<String, WindowsInstallRegistration>()
        for (code in mappedPerMachine) {
            registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, code)?.let { perMachine[it.productCode] = it }
        }
        for (product in all) {
            if (product.scope != MsiInstallScope.PER_MACHINE) continue
            if (product.productCode in perMachine) continue
            if (product.displayName == expectedPackageName && product.publisher == WINDOWS_PACKAGE_VENDOR) {
                perMachine[product.productCode] = product
            }
        }
        val defaultPerMachineDirectory = File(programFilesDirectory, expectedPackageName)
        val detected = perMachine.values.sortedBy { it.productCode }.mapNotNull { product ->
            val location = product.installLocation?.trim()?.trim('"')?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val directory = File(location)
            if (!looksLikeOurInstall(directory)) return@mapNotNull null
            product to directory
        }
        if (detected.isEmpty()) return MigrationPlan.NoAction
        val custom = detected.firstOrNull { (_, directory) ->
            normalizedWindowsPath(directory.absolutePath) != normalizedWindowsPath(defaultPerMachineDirectory.absolutePath)
        }
        if (custom != null && (installNew == null || installedApp?.installDirectory != custom.second)) {
            return MigrationPlan.KeepCustomDirectory(custom.first, custom.second.absolutePath)
        }
        val (product, directory) = custom ?: detected.first()
        val otherProfiles = otherUsersProbe.profilesWithAppData(parseMsiInstallDate(product.installDate))
        if (otherProfiles.isNotEmpty()) {
            return MigrationPlan.KeepForOtherUsers(product, otherProfiles)
        }
        return MigrationPlan.MigrateDefaultPerMachine(
            product,
            directory,
            File(directory, "$expectedPackageName.exe"),
        )
    }

    private fun looksLikeOurInstall(directory: File): Boolean {
        if (!runCatching { directory.isDirectory }.getOrDefault(false)) return false
        val executable = File(directory, "$expectedPackageName.exe")
        if (!runCatching { executable.isFile }.getOrDefault(false)) return false
        return runCatching { File(directory, "app").isDirectory || File(directory, "runtime").isDirectory }.getOrDefault(false)
    }

    /**
     * Entry point used by the staged app's hidden installer command and by first
     * startup. Only one UAC prompt is ever attempted per migration, and an
     * automatic startup never retries after a cancellation/failure.
     */
    fun run(trigger: MigrationTrigger): MigrationOutcome {
        if (installedApp == null) return MigrationOutcome.NoMigrationNeeded
        if (!ensureStateDirectoryLocked()) return MigrationOutcome.Failed("state_directory_unavailable")
        return try {
            FileChannel.open(lockFile.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
                val lock = try {
                    channel.tryLock()
                } catch (_: OverlappingFileLockException) {
                    null
                }
                if (lock == null) return MigrationOutcome.Busy
                lock.use {
                    // 2.0.4 不认识迁移锁。检查其前台 / 后台进程原本就持有的刷新锁。
                    val legacyLock = if (File(dataDirectory, "app-running.lock").isFile) {
                        team.bjtuss.bjtuselfservice.shared.agent.holdAgentAppLock(dataDirectory)
                            ?: return MigrationOutcome.Busy
                    } else null
                    legacyLock.use { runLocked(trigger) }
                }
            }
        } catch (_: Exception) {
            MigrationOutcome.Failed("migration_lock_error")
        }
    }

    private fun runLocked(trigger: MigrationTrigger): MigrationOutcome {
        val recovered = recoverPendingBackup()
        if (recovered == RecoveryResult.Completed) return MigrationOutcome.Completed
        if (backupDirectory.exists()) return MigrationOutcome.Failed("pending_backup")
        val plan = inspect()
        val journal = journalStore.read()
        return when (plan) {
            MigrationPlan.NoAction -> if (installNew == null) MigrationOutcome.NoMigrationNeeded
                else MigrationOutcome.Failed("legacy_registration_changed")
            is MigrationPlan.KeepCustomDirectory -> {
                journalStore.write(
                    baseJournal(journal)
                        .copy(phase = MigrationPhase.KEPT_CUSTOM_DIRECTORY, detail = "custom_directory"),
                )
                MigrationOutcome.KeptCustomDirectory(plan.installLocation)
            }
            is MigrationPlan.KeepForOtherUsers -> {
                journalStore.write(
                    baseJournal(journal)
                        .copy(phase = MigrationPhase.KEPT_OTHER_USERS, detail = "other_users_present"),
                )
                MigrationOutcome.KeptForOtherUsers(plan.otherProfiles.size)
            }
            is MigrationPlan.MigrateDefaultPerMachine -> {
                val current = journalStore.read()
                if (trigger == MigrationTrigger.AUTOMATIC_STARTUP &&
                    current != null &&
                    current.phase in setOf(
                        MigrationPhase.CANCELLED_ELEVATION, MigrationPhase.FAILED, MigrationPhase.INTERRUPTED,
                    ) &&
                    current.oldProductCode == plan.product.productCode &&
                    current.newVersion == newVersionLabel
                ) {
                    return MigrationOutcome.SkippedAfterPreviousAttempt
                }
                migrateDefaultPerMachine(plan, trigger)
            }
        }
    }

    private fun baseJournal(previous: MigrationJournal?): MigrationJournal = MigrationJournal(
        phase = MigrationPhase.NONE,
        oldProductCode = previous?.oldProductCode.orEmpty(),
        oldInstallLocation = previous?.oldInstallLocation.orEmpty(),
        oldExecutable = previous?.oldExecutable.orEmpty(),
        newInstallDirectory = installedApp?.installDirectory?.absolutePath.orEmpty(),
        newVersion = newVersionLabel,
        updatedAtMillis = clock(),
        detail = "",
    )

    private fun migrateDefaultPerMachine(
        plan: MigrationPlan.MigrateDefaultPerMachine,
        trigger: MigrationTrigger,
    ): MigrationOutcome {
        val app = installedApp ?: return MigrationOutcome.NoMigrationNeeded
        val product = plan.product
        val journalBase = MigrationJournal(
            phase = MigrationPhase.DETECTED,
            oldProductCode = product.productCode,
            oldInstallLocation = plan.installDirectory.absolutePath,
            oldExecutable = plan.executable.absolutePath,
            newInstallDirectory = app.installDirectory.absolutePath,
            newVersion = newVersionLabel,
            updatedAtMillis = clock(),
            detail = "",
        )
        val custom = plan.installDirectory != File(programFilesDirectory, expectedPackageName)
        if (custom && (installNew == null || app.installDirectory != plan.installDirectory ||
                !canKeepInstallDirectory(app.installDirectory))) {
            return MigrationOutcome.KeptCustomDirectory(plan.installDirectory.absolutePath)
        }
        if (!custom && !isStandardPerUserInstall(app.installDirectory)) {
            journalStore.write(journalBase.copy(phase = MigrationPhase.FAILED, detail = "not_standard_per_user_install"))
            return MigrationOutcome.Failed("not_standard_per_user_install")
        }
        if (installNew == null && !verifyInstalledApp(app)) {
            journalStore.write(journalBase.copy(phase = MigrationPhase.FAILED, detail = "new_install_unverified"))
            return MigrationOutcome.Failed("new_install_unverified")
        }
        if (!dataUsableOrAbsent()) {
            journalStore.write(journalBase.copy(phase = MigrationPhase.FAILED, detail = "data_unavailable_before_migration"))
            return MigrationOutcome.Failed("data_unavailable_before_migration")
        }
        journalStore.write(journalBase)
        // createBackup 可能持续很久（要把整个数据目录读进内存再加密）；先落可恢复的
        // BACKING_UP 阶段，进程被杀后恢复路径才能识别 DETECTED/BACKING_UP + backup 目录。
        journalStore.write(journalBase.copy(phase = MigrationPhase.BACKING_UP, updatedAtMillis = clock()))

        val backup = try {
            createBackup()
        } catch (_: Exception) {
            // runLocked refuses any pre-existing backup. Only this incomplete attempt can be here.
            deleteBackup()
            journalStore.write(journalBase.copy(phase = MigrationPhase.FAILED, detail = "backup_failed", updatedAtMillis = clock()))
            return MigrationOutcome.Failed("backup_failed")
        }
        journalStore.write(journalBase.copy(phase = MigrationPhase.BACKED_UP, updatedAtMillis = clock()))
        journalStore.write(journalBase.copy(phase = MigrationPhase.UNINSTALLING, updatedAtMillis = clock()))

        val outcome = try {
            uninstallOldProduct(product.productCode)
        } catch (_: Exception) {
            MsiUninstallOutcome.Failed(-1)
        }
        val stillRegistered = runCatching {
            registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, product.productCode) != null
        }.getOrDefault(true)
        val removalConfirmed = when (outcome) {
            MsiUninstallOutcome.Removed, MsiUninstallOutcome.AlreadyAbsent -> !stillRegistered
            is MsiUninstallOutcome.Failed -> !stillRegistered
            MsiUninstallOutcome.Cancelled -> false
        }

        if (removalConfirmed) {
            val restored = restoreDataAndPreferencesIfNeeded(backup)
            if (!restored || !dataUsableOrAbsent()) {
                journalStore.write(journalBase.copy(phase = MigrationPhase.FAILED, detail = "restore_failed", updatedAtMillis = clock()))
                return MigrationOutcome.Failed("restore_failed")
            }
            // 旧 MSI 可能清空整个目录。先恢复，再安装；失败时原数据和加密备份都留下。
            if (installNew?.invoke() == false || !verifyInstalledApp(app) ||
                !restoreDataAndPreferencesIfNeeded(backup)
            ) {
                journalStore.write(journalBase.copy(phase = MigrationPhase.FAILED, detail = "install_failed", updatedAtMillis = clock()))
                return MigrationOutcome.Failed("install_failed")
            }
            runCatching { startupEntries.migrate(plan.executable, app.executable) }
            if (!finishBackup(backup)) return MigrationOutcome.Failed("backup_cleanup_failed")
            journalStore.write(journalBase.copy(phase = MigrationPhase.COMPLETED, detail = backup.detail("migrated"), updatedAtMillis = clock()))
            return MigrationOutcome.Completed
        }

        // Cancelled or failed before the old product was removed: keep the old
        // installation usable, restore anything that may have been touched,
        // never mark success and never auto-retry.
        return when (outcome) {
            MsiUninstallOutcome.Cancelled -> {
                val restored = restoreDataAndPreferencesIfNeeded(backup)
                if (!restored || !finishBackup(backup)) keepBackup()
                journalStore.write(
                    journalBase.copy(
                        phase = MigrationPhase.CANCELLED_ELEVATION,
                        detail = backup.detail("elevation_cancelled"),
                        updatedAtMillis = clock(),
                    ),
                )
                MigrationOutcome.Cancelled(product.productCode)
            }
            else -> {
                val restored = restoreDataAndPreferencesIfNeeded(backup)
                if (!restored || !finishBackup(backup)) keepBackup()
                val code = (outcome as? MsiUninstallOutcome.Failed)?.exitCode ?: 1602
                journalStore.write(
                    journalBase.copy(
                        phase = MigrationPhase.FAILED,
                        detail = if (restored) backup.detail("uninstall_failed_$code") else "restore_failed_$code",
                        updatedAtMillis = clock(),
                    ),
                )
                MigrationOutcome.Failed(if (restored) "msi_exit_$code" else "restore_failed")
            }
        }
    }

    private fun ensureStateDirectoryLocked(): Boolean {
        if (!stateDirectory.isDirectory && !stateDirectory.mkdirs()) return false
        return WindowsAclLockdown.lockCurrentUser(stateDirectory)
    }

    // The old MSI may remove the empty install directory. Its parent must also be writable.
    private fun canKeepInstallDirectory(dir: File): Boolean = runCatching {
        val path = dir.toPath().toRealPath()
        val parent = path.parent ?: return false
        if (path.startsWith(programFilesDirectory.toPath().toAbsolutePath().normalize()) ||
            path.startsWith(dataDirectory.toPath().toAbsolutePath().normalize()) ||
            // toRealPath may expand 8.3 short names or change case on CI runners; compare identity by file.
            !Files.isSameFile(path, dir.toPath())) return false
        for (base in listOf(parent, path)) {
            Files.delete(Files.createTempFile(base, ".bjtu-setup-", ".tmp"))
        }
        true
    }.getOrDefault(false)

    private fun isStandardPerUserInstall(installDirectory: File): Boolean {
        val dir = normalizedWindowsPath(installDirectory.absolutePath)
        val local = normalizedWindowsPath(localAppDataDirectory.absolutePath)
        val programFiles = normalizedWindowsPath(programFilesDirectory.absolutePath)
        if (dir.isEmpty() || local.isEmpty()) return false
        if (dir == programFiles || dir.startsWith("$programFiles\\")) return false
        return dir == local || dir.startsWith("$local\\")
    }

    private fun verifyInstalledApp(app: InstalledWindowsApp): Boolean = runCatching {
        val appDir = File(app.installDirectory, "app")
        app.executable.isFile && File(appDir, "base-manifest.txt").isFile && File(appDir, "libs").isDirectory
    }.getOrDefault(false)

    private fun verifyDataUsable(): Boolean = runCatching {
        if (!dataDirectory.isDirectory) return false
        val database = File(dataDirectory, WINDOWS_CACHE_DATABASE_NAME)
        if (database.exists()) database.isFile && database.canRead() else dataDirectory.canRead()
    }.getOrDefault(false)

    private fun dataUsableOrAbsent(): Boolean = !dataDirectory.exists() || verifyDataUsable()

    private fun createBackup(): BackupHandle {
        if (!backupDirectory.mkdirs()) throw IOException("cannot create backup directory")
        if (!WindowsAclLockdown.lockCurrentUser(backupDirectory)) throw IOException("cannot restrict backup directory ACL")
        val dataPlain = if (dataDirectory.isDirectory) zipDirectory(dataDirectory) else emptyZip()
        return dataPlain.useSecretBytes { data ->
            preferences.capture().useSecretBytes { prefs ->
                val dataCipher = backupCrypto.encrypt(data)
                val prefsCipher = backupCrypto.encrypt(prefs)
                val dataFile = File(backupDirectory, "data.bin")
                val prefsFile = File(backupDirectory, "prefs.bin")
                dataFile.writeBytes(dataCipher)
                prefsFile.writeBytes(prefsCipher)
                if (!backupCrypto.decrypt(dataFile.readBytes()).useSecretBytes { it.contentEquals(data) } ||
                    !backupCrypto.decrypt(prefsFile.readBytes()).useSecretBytes { it.contentEquals(prefs) }
                ) throw IOException("backup verification failed")
                if (!WindowsAclLockdown.lockCurrentUser(dataFile) || !WindowsAclLockdown.lockCurrentUser(prefsFile)) {
                    throw IOException("cannot restrict backup file ACL")
                }
                BackupHandle(dataFile, prefsFile)
            }
        }
    }

    private class BackupHandle(val dataFile: File, val prefsFile: File) {
        var conflictArchive: String? = null
            private set
        fun retain() {
            if (conflictArchive == null) conflictArchive = "backup-conflict-${UUID.randomUUID()}"
        }
        fun detail(value: String): String = conflictArchive?.let { "$value:$it" } ?: value
    }

    /** 现有文件可能是更新的用户数据，也可能是上次恢复中断后的残片。保留双方，不覆盖或删除任一份。 */
    private fun finishBackup(backup: BackupHandle): Boolean = runCatching {
        val archive = backup.conflictArchive
        if (archive == null) {
            deleteBackup()
            return !backupDirectory.exists()
        }
        // 同卷重命名整个受限目录，带上加密数据、偏好及可重试的迁移记录；归档失败时原备份保持待恢复。
        val journal = journalStore.read() ?: return false
        if (!WindowsAclLockdown.lockCurrentUser(backupDirectory)) return false
        for (file in listOf(backup.dataFile, backup.prefsFile)) {
            if (file.isFile && !WindowsAclLockdown.lockCurrentUser(file)) return false
        }
        val record = journal.copy(phase = MigrationPhase.INTERRUPTED, detail = "file_conflict", updatedAtMillis = clock())
        if (!MigrationJournalStore(backupDirectory).write(record)) return false
        Files.move(backupDirectory.toPath(), File(stateDirectory, archive).toPath(), StandardCopyOption.ATOMIC_MOVE)
        true
    }.getOrDefault(false)

    private fun keepBackup() {
        // Encrypted backup and journal stay encrypted/restricted for a later manual retry.
        WindowsAclLockdown.lockCurrentUser(backupDirectory)
    }

    private fun deleteBackup() {
        runCatching { backupDirectory.deleteRecursively() }
    }

    private fun restoreDataAndPreferencesIfNeeded(backup: BackupHandle): Boolean = runCatching {
        val entries = backupCrypto.decrypt(backup.dataFile.readBytes()).useSecretBytes(::readZipEntries)
        try {
            // 数据库和日志必须属于同一份快照，禁止将旧 WAL 拼到新库上。
            val critical = setOf(WINDOWS_CACHE_DATABASE_NAME, "$WINDOWS_CACHE_DATABASE_NAME-wal",
                "$WINDOWS_CACHE_DATABASE_NAME-shm", "$WINDOWS_CACHE_DATABASE_NAME-journal", ".cache-encryption-v1")
            if (entries.isNotEmpty()) {
                for (name in critical) {
                    val current = File(dataDirectory, name).toPath()
                    if (Files.notExists(current, LinkOption.NOFOLLOW_LINKS)) continue
                    val saved = entries.firstOrNull { it.first.equals(name, ignoreCase = true) } ?: return false
                    if (!matchesSnapshot(current, saved.second)) return false
                }
            }
            backupCrypto.decrypt(backup.prefsFile.readBytes()).useSecretBytes { prefs ->
                val restored = restoreMissingDataEntries(entries)
                val prefsOk = preferences.verifyUsable(prefs) ||
                    (preferences.restoreMissing(prefs) && preferences.verifyUsable(prefs))
                if (!prefsOk || !dataUsableOrAbsent()) return false
                for ((name, bytes) in entries) {
                    val target = File(dataDirectory, name).toPath()
                    if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) || !Files.isReadable(target)) return false
                    if (matchesSnapshot(target, bytes)) continue
                    if (name in restored || name.lowercase() in critical) return false
                    backup.retain()
                }
                true
            }
        } finally {
            entries.forEach { (_, bytes) -> bytes.fill(0) }
        }
    }.getOrDefault(false)

    private enum class RecoveryResult { NONE, RECOVERED, Completed }

    /**
     * If a previous helper was interrupted after backing up (for example the
     * process died during the UAC prompt), restore any missing data from the
     * encrypted backup without asking for elevation again. Never retries UAC.
     */
    private fun recoverPendingBackup(): RecoveryResult {
        val journal = journalStore.read() ?: return RecoveryResult.NONE
        // 旧版清理未完成的备份失败后会写入 INTERRUPTED。只认卸载前专用的失败标记，
        // 其他中断可能发生在卸载之后，不能把仅存的恢复备份当成残缺快照移走。
        val backupPhase = journal.phase == MigrationPhase.DETECTED || journal.phase == MigrationPhase.BACKING_UP ||
            (journal.phase == MigrationPhase.INTERRUPTED && journal.detail == "backup_cleanup_failed")
        if (!backupPhase && journal.phase !in setOf(
                MigrationPhase.BACKED_UP, MigrationPhase.UNINSTALLING,
                MigrationPhase.CANCELLED_ELEVATION, MigrationPhase.FAILED, MigrationPhase.INTERRUPTED,
            )
        ) return RecoveryResult.NONE
        if (!backupDirectory.isDirectory) {
            if (journal.phase == MigrationPhase.BACKING_UP) {
                // 尚未创建备份目录就中断：没有任何可恢复的备份；记为一次已中断尝试，避免自动启动反复弹 UAC。
                journalStore.write(
                    journal.copy(phase = MigrationPhase.INTERRUPTED, detail = "backup_incomplete", updatedAtMillis = clock()),
                )
            }
            return RecoveryResult.NONE
        }
        val backup = BackupHandle(File(backupDirectory, "data.bin"), File(backupDirectory, "prefs.bin"))
        val restored = if (backup.dataFile.isFile && backup.prefsFile.isFile) {
            restoreDataAndPreferencesIfNeeded(backup)
        } else {
            // Missing backup payloads: restore nothing, but never leave a stale partial backup.
            false
        }
        if (backupPhase && !restored) {
            // 仅限尚未开始卸载的阶段。空目录可清理，残缺或暂时不能解密的密文仍归档，避免阻塞旧版启动。
            if (backup.dataFile.exists() || backup.prefsFile.exists()) backup.retain()
            val finished = finishBackup(backup)
            journalStore.write(
                journal.copy(
                    phase = if (finished) MigrationPhase.INTERRUPTED else journal.phase,
                    detail = if (finished) backup.detail("backup_incomplete") else "backup_cleanup_failed",
                    updatedAtMillis = clock(),
                ),
            )
            return RecoveryResult.NONE
        }
        val oldStillRegistered = if (journal.oldProductCode.isNotBlank()) {
            runCatching { registry.readUninstallProduct(MsiInstallScope.PER_MACHINE, journal.oldProductCode) != null }
                .getOrDefault(true)
        } else {
            false
        }
        val newInstallOk = when {
            !restored || !dataUsableOrAbsent() -> false
            oldStillRegistered && installNew != null -> true
            !oldStillRegistered && installNew != null && !installNew.invoke() -> false
            else -> installedApp?.let { verifyInstalledApp(it) } == true && restoreDataAndPreferencesIfNeeded(backup)
        }
        val dataOk = dataUsableOrAbsent()
        if (restored && dataOk && newInstallOk && !oldStillRegistered) {
            installedApp?.let { app ->
                val oldExe = journal.oldExecutable.takeIf { it.isNotBlank() }?.let(::File)
                if (oldExe != null) runCatching { startupEntries.migrate(oldExe, app.executable) }
            }
            if (!finishBackup(backup)) return RecoveryResult.NONE
            journalStore.write(
                journal.copy(phase = MigrationPhase.COMPLETED, detail = backup.detail("recovered"), updatedAtMillis = clock()),
            )
            return RecoveryResult.Completed
        }
        if (restored && dataOk && newInstallOk) {
            // Data and new install are intact; old product is still present. Do
            // not delete the backup if data had to be restored, but reset to an
            // interrupted automatic-skip state so the next run does not loop UAC.
            if (oldStillRegistered && verifyDataUsable()) {
                if (!finishBackup(backup)) return RecoveryResult.NONE
            }
            if (journal.phase != MigrationPhase.CANCELLED_ELEVATION && journal.phase != MigrationPhase.FAILED) {
                journalStore.write(
                    journal.copy(phase = MigrationPhase.INTERRUPTED, detail = backup.detail("recovered_interrupted"), updatedAtMillis = clock()),
                )
            }
            return RecoveryResult.RECOVERED
        }
        journalStore.write(
            journal.copy(phase = MigrationPhase.INTERRUPTED, detail = "recovery_failed", updatedAtMillis = clock()),
        )
        return RecoveryResult.NONE
    }

    private fun zipDirectory(root: File): ByteArray {
        val files = mutableListOf<Pair<String, File>>()
        Files.walkFileTree(root.toPath(), object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (attrs.isSymbolicLink || files.size >= MAX_BACKUP_FILES) throw IOException("incomplete backup")
                if (attrs.isRegularFile) {
                    val relative = root.toPath().relativize(file).toString().replace('\\', '/')
                    // 运行期文件不属于用户数据，恢复旧 IPC 地址会误连已退出的进程。
                    if (relative != "app-running.lock" && relative != "agent-ipc.json") {
                        files += relative to file.toFile()
                    }
                }
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = throw exc
        })
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            var total = 0L
            for ((name, file) in files.sortedBy { it.first }) {
                val bytes = file.readBytes()
                total += bytes.size
                if (total > MAX_BACKUP_BYTES) throw IOException("backup payload too large")
                val entry = ZipEntry(name)
                entry.time = 0L
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun emptyZip(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { }
        return out.toByteArray()
    }

    private fun readZipEntries(bytes: ByteArray): List<Pair<String, ByteArray>> {
        val entries = mutableListOf<Pair<String, ByteArray>>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var count = 0
            var total = 0L
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) {
                    zip.closeEntry()
                    continue
                }
                count++
                if (count > MAX_BACKUP_FILES) throw IOException("too many backup entries")
                val name = entry.name
                if (name.isBlank() || name.startsWith("/") || name.contains('\\') || name.contains("..")) {
                    throw IOException("unsafe backup entry")
                }
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = zip.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > MAX_BACKUP_BYTES) throw IOException("backup payload too large")
                    out.write(buffer, 0, read)
                }
                entries += name to out.toByteArray()
            }
        }
        return entries
    }

    private fun restoreMissingDataEntries(entries: List<Pair<String, ByteArray>>): Set<String> {
        if (entries.isEmpty()) return emptySet()
        val root = dataDirectory.toPath().toAbsolutePath().normalize()
        val realRoot = Files.createDirectories(root).toRealPath()
        val restored = mutableSetOf<String>()
        for ((name, bytes) in entries) {
            val target = root.resolve(name).normalize()
            if (!target.startsWith(root)) throw IOException("backup entry escapes data directory")
            val parent = Files.createDirectories(target.parent)
            if (!parent.toRealPath().startsWith(realRoot)) throw IOException("unsafe restore directory")
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) continue
            val temp = Files.createTempFile(parent, ".bjtu-restore-", ".tmp")
            try {
                FileChannel.open(temp, StandardOpenOption.WRITE).use { channel ->
                    val buffer = ByteBuffer.wrap(bytes)
                    while (buffer.hasRemaining()) channel.write(buffer)
                    channel.force(true)
                }
                // Windows 同目录 move 使用 MoveFileEx(0)，目标已出现时失败。ATOMIC_MOVE 在 Windows 会覆盖目标。
                Files.move(temp, target)
                restored += name
            } finally {
                Files.deleteIfExists(temp)
            }
        }
        return restored
    }

    /** 从已解密的原始条目计算长度和摘要，无需改变备份格式，旧版生成的 ZIP 也可逐项核对。 */
    private fun matchesSnapshot(target: Path, bytes: ByteArray): Boolean {
        if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) || Files.size(target) != bytes.size.toLong()) return false
        val digest = MessageDigest.getInstance("SHA-256")
        val expected = digest.digest(bytes)
        DigestInputStream(Files.newInputStream(target, LinkOption.NOFOLLOW_LINKS), digest).use {
            it.transferTo(OutputStream.nullOutputStream())
        }
        return digest.digest().contentEquals(expected)
    }

}

/** 运行时启动租约的结果：明确区分“已持共享锁”与“存在未决备份”。 */
internal enum class RuntimeLeaseResult {
    /** 已取得共享锁且没有未决备份，可以继续启动。 */
    ACQUIRED,

    /** 已取得共享锁，但上次安装迁移留下了 backup 目录，需要先恢复或清理。 */
    PENDING_BACKUP,

    /** 另一个安装/迁移进程正持有独占迁移锁。 */
    BUSY,

    /** 状态目录或锁文件不可用。 */
    UNAVAILABLE,
}

// msiexec requires INSTALLDIR="path with spaces". ProcessBuilder instead quotes the
// entire assignment, which opens Windows Installer help even for the default app name.
internal fun migrationMsiCommandLine(msi: File, dir: File): String {
    val payload = msi.absolutePath
    val target = dir.absolutePath
    require(listOf(payload, target).none { '"' in it || '\u0000' in it })
    return """msiexec.exe /i "$payload" INSTALLDIR="$target" /passive /norestart"""
}

internal fun installMigrationMsi(msi: File, dir: File): Boolean {
    val exe = File(System.getenv("SystemRoot"), "System32/msiexec.exe")
    val command = Native.toCharArray(migrationMsiCommandLine(msi, dir))
    val kernel = Kernel32.INSTANCE
    val process = WinBase.PROCESS_INFORMATION()
    if (!kernel.CreateProcessW(
            exe.absolutePath, command, null, null, false, DWORD(0), null, null,
            WinBase.STARTUPINFO(), process,
        )
    ) return false
    try {
        if (kernel.WaitForSingleObject(process.hProcess, WinBase.INFINITE) != WinBase.WAIT_OBJECT_0) return false
        val code = IntByReference()
        return kernel.GetExitCodeProcess(process.hProcess, code) && code.value in setOf(0, 3010)
    } finally {
        kernel.CloseHandle(process.hThread)
        kernel.CloseHandle(process.hProcess)
    }
}

/** Hidden installer command: runs the migration synchronously and prints only a non-sensitive status code. */
internal object WindowsInstallMigrationCli {
    const val ARGUMENT = "--bjtu-migrate-install"
    private var runtimeLease: java.nio.channels.FileLock? = null
    private var runtimeLeaseChannel: FileChannel? = null

    /**
     * GUI、后台同步与 CLI 在接触凭据或 SQLite 前调用。返回值必须区分“拿到锁”与
     * “拿到锁但存在未决备份”，否则 main 只能把未决备份当成普通失败而无声退出。
     */
    fun acquireRuntimeLease(
        stateDirectory: File = File(
            System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"),
            WINDOWS_MIGRATION_STATE_DIRECTORY_NAME,
        ),
    ): RuntimeLeaseResult = runCatching {
        check(stateDirectory.isDirectory || stateDirectory.mkdirs()) { "migration state directory unavailable" }
        val channel = FileChannel.open(
            File(stateDirectory, ".migration.lock").toPath(),
            StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE,
        )
        val lock = try {
            channel.tryLock(0, Long.MAX_VALUE, true)
        } catch (_: OverlappingFileLockException) {
            null
        }
        if (lock == null) {
            channel.close()
            return@runCatching RuntimeLeaseResult.BUSY
        }
        releaseRuntimeLease()
        runtimeLease = lock
        runtimeLeaseChannel = channel
        if (File(stateDirectory, "backup").exists()) RuntimeLeaseResult.PENDING_BACKUP else RuntimeLeaseResult.ACQUIRED
    }.getOrElse { RuntimeLeaseResult.UNAVAILABLE }

    /** 释放当前进程持有的共享锁（升级/迁移需要独占锁，或测试隔离场景）。 */
    internal fun releaseRuntimeLease() {
        runCatching { runtimeLease?.release() }
        runCatching { runtimeLeaseChannel?.close() }
        runtimeLease = null
        runtimeLeaseChannel = null
    }

    /** 启动被租约状态拦住时给用户看的明确原因；[RuntimeLeaseResult.ACQUIRED] 返回 null。 */
    fun startupBlockedMessage(result: RuntimeLeaseResult): String? = when (result) {
        RuntimeLeaseResult.ACQUIRED -> null
        RuntimeLeaseResult.PENDING_BACKUP ->
            "检测到上次安装迁移尚未完成，仍保留着待恢复的备份。\n" +
                "请重新运行 Setup.exe 完成安装迁移后再打开本应用。"
        RuntimeLeaseResult.BUSY ->
            "另一个安装或迁移进程正在运行，请等待它完成后再打开本应用。"
        RuntimeLeaseResult.UNAVAILABLE ->
            "无法访问安装迁移状态目录，请检查磁盘权限后重试。"
    }

    /** 明确告知用户启动为何被拦住（stderr + Windows 消息框），绝不静默退出。 */
    fun reportStartupBlocked(result: RuntimeLeaseResult) {
        val message = startupBlockedMessage(result) ?: return
        System.err.println(message)
        runCatching {
            javax.swing.JOptionPane.showMessageDialog(null, message, "交大自由行 KMP", javax.swing.JOptionPane.ERROR_MESSAGE)
        }
    }

    fun run(args: List<String>): Int {
        // 只允许从安装引导程序解包的临时镜像执行，拒绝旧版 --retry 命令。
        val verify = args.size == 2 && args.first() == "--verify-stage"
        val msi = (if (verify) args.last() else args.singleOrNull())?.let(::File)?.canonicalFile ?: return 1
        val staged = detectInstalledWindowsApp() ?: return 1
        val root = File(msi.parentFile, "stage").canonicalFile
        if (msi.name != "payload.msi" || !isValidMsiFile(msi) ||
            !staged.executable.canonicalFile.toPath().startsWith(root.toPath()) ||
            !File(staged.installDirectory, "app/base-manifest.txt").isFile
        ) return 1
        if (verify) return 0
        val local = File(System.getenv("LOCALAPPDATA"))
        val state = File(local, WINDOWS_MIGRATION_STATE_DIRECTORY_NAME)
        val defaultDir = File(local, staged.executable.nameWithoutExtension)
        val candidate = InstalledWindowsApp(File(defaultDir, staged.executable.name), defaultDir)
        val plan = WindowsInstallMigration.forSetup(candidate) { false }.inspect()
        val dir = when {
            plan is MigrationPlan.KeepCustomDirectory -> File(plan.installLocation)
            File(state, "backup").isDirectory -> {
                val journal = MigrationJournalStore(state).read() ?: return 1
                File(journal.newInstallDirectory).takeIf {
                    it == defaultDir || (it.isAbsolute && it == File(journal.oldInstallLocation))
                } ?: return 1
            }
            plan is MigrationPlan.NoAction -> return 1
            else -> defaultDir
        }
        val target = InstalledWindowsApp(File(dir, staged.executable.name), dir)
        val migration = WindowsInstallMigration.forSetup(target) {
            installMigrationMsi(msi, dir) && target.executable.isFile
        }
        return when (migration.run(MigrationTrigger.INSTALLER_MANUAL)) {
            MigrationOutcome.Completed, MigrationOutcome.NoMigrationNeeded -> 0
            is MigrationOutcome.KeptCustomDirectory -> 20
            is MigrationOutcome.KeptForOtherUsers -> 21
            MigrationOutcome.Busy -> 22
            is MigrationOutcome.Cancelled -> 1223
            else -> 1
        }
    }
}
