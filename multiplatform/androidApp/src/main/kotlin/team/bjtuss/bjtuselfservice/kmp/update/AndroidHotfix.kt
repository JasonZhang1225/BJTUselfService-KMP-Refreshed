package team.bjtuss.bjtuselfservice.kmp.update

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.tencent.tinker.lib.listener.DefaultPatchListener
import com.tencent.tinker.lib.service.DefaultTinkerResultService
import com.tencent.tinker.lib.service.PatchResult
import com.tencent.tinker.lib.util.TinkerServiceInternals
import com.tencent.tinker.loader.shareutil.SharePatchFileUtil
import java.io.File
import java.security.cert.CertificateFactory
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.bjtuss.bjtuselfservice.kmp.BjtuApplication
import team.bjtuss.bjtuselfservice.kmp.BuildConfig
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource
import team.bjtuss.bjtuselfservice.shared.update.androidHotfixAsset

private const val HOTFIX_TAG = "AndroidHotfix"

internal data class HotfixOffer(
    val release: AppUpdateChecker.Release,
    val url: String,
    val sequence: Long,
    val revoke: Boolean,
)

// Only the withdrawal uses the old tag. Keep its exact release for revalidation and mirror lookup.
internal fun selectHotfixOffer(
    release: AppUpdateChecker.Release,
    runningTag: String?,
    offer: (AppUpdateChecker.Release) -> HotfixOffer?,
): HotfixOffer? = release.androidWithdrawal
    ?.takeIf { it.tagName == runningTag && it.source == release.source }
    ?.let(offer)
    ?.takeIf { it.revoke }
    ?: offer(release)

private val results = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

class HotfixResultService : DefaultTinkerResultService() {
    override fun checkIfNeedKill(result: PatchResult) = false

    override fun onPatchResult(result: PatchResult) {
        try {
            super.onPatchResult(result)
        } finally {
            result.rawPatchFilePath?.let { rawPath ->
                val waiter = results.remove(rawPath)
                if (waiter != null) {
                    waiter.complete(result.isSuccess)
                } else {
                    // Clean up staged hotfix APKs when the result arrives after timeout or restart.
                    deleteLateStagedHotfixFile(applicationContext.filesDir, rawPath)
                }
            }
        }
    }
}

/**
 * Pass useEmergencyMode = true so TinkerDexOptimizer triggers PM dexopt asynchronously on
 * Android Q+ (TinkerDex2oatTrigger) instead of blocking patch application waiting for vdex
 * generation. This keeps synthesis bounded within HOTFIX_APPLY_TIMEOUT_MILLIS on API 36/37,
 * at the trade-off that the first cold start after patching may rely on JIT until dex2oat finishes.
 */
private class AsyncListener(context: Context) : DefaultPatchListener(context) {
    override fun onPatchReceived(path: String) = checkPackageAndRunPatchService(path, true)
}

internal class AndroidHotfix(
    private val app: Application,
    private val lookup: suspend (UpdateSource, String) -> AppUpdateChecker.Release?,
) {
    private val ledgerPrefs by lazy {
        app.getSharedPreferences("hotfix_" + BuildConfig.HOTFIX_ID, Context.MODE_PRIVATE)
    }

    private val loadedId = (app as BjtuApplication).startupGuard?.loadedPatchId()?.takeIf { it.isNotBlank() }

    private val ledger = object : HotfixLedger {
        override val reserved: Long get() = ledgerPrefs.getLong("reserved", 0)
        override val withdrawn: Boolean get() = ledgerPrefs.getBoolean("withdrawn", false)
        override fun tagFor(patchId: String): String? = ledgerPrefs.getString("tag.$patchId", null)
        override fun notesFor(patchId: String): String? = ledgerPrefs.getString("notes.$patchId", null)
        override fun commitRevoke(sequence: Long): Boolean = ledgerPrefs.edit()
            .putLong("reserved", sequence)
            .putBoolean("withdrawn", true)
            .commit()

        override fun commitPatch(sequence: Long, patchId: String, tag: String, notes: String?): Boolean =
            ledgerPrefs.edit()
                .putLong("reserved", sequence)
                .putBoolean("withdrawn", false)
                .putString("tag.$patchId", tag)
                .putString("notes.$patchId", notes)
                .commit()
    }

    private val guard = object : HotfixGuardAccess {
        override val loadedPatchId: String? get() = loadedId
        override fun ensureClearedAfterWithdrawal(): Boolean =
            (app as BjtuApplication).startupGuard?.ensureClearedAfterWithdrawal(app) == true

        override fun rejects(file: File): Boolean =
            (app as BjtuApplication).startupGuard?.rejects(file) != false

        override fun lastCleanupError(): String? =
            (app as BjtuApplication).startupGuard?.lastCleanupError()
    }

    // The loader decides which patch actually ran. Never infer it from the last download
    // or the anti-replay counter: either may refer to a failed or still-pending update.
    fun runningPatch(): AppUpdateChecker.AndroidPatch? {
        val id = loadedId ?: return null
        val tag = ledger.tagFor(id) ?: return null
        return AppUpdateChecker.AndroidPatch(
            BuildConfig.HOTFIX_ID, tag, ledger.reserved, ledger.notesFor(id),
        )
    }

    suspend fun cleanupStaleFiles() {
        cleanupStagedHotfixFiles(
            filesDir = app.filesDir,
            activePaths = results.keys,
            patchServiceRunning = { TinkerServiceInternals.isTinkerPatchServiceRunning(app) },
        )
    }

    fun offer(release: AppUpdateChecker.Release): HotfixOffer? {
        val allowed = shouldOfferHotfix(
            isDebug = BuildConfig.DEBUG,
            sdkInt = Build.VERSION.SDK_INT,
            primaryAbi = Build.SUPPORTED_ABIS.firstOrNull(),
            isNewerRelease = AppUpdateChecker.isNewer(release, current = BuildConfig.VERSION_NAME),
            versionOrderVsRunning = AppUpdateChecker.compareVersions(
                release.tagName,
                runningPatch()?.version ?: BuildConfig.VERSION_NAME,
            ),
        )
        if (!allowed) return null
        val prefix = AppUpdateChecker.installerDownloadUrl(release, currentPlatform())
            ?.let { it.substringBeforeLast('/') + "/" } ?: HotfixSource.testPrefix(release) ?: return null
        val asset = release.androidHotfixAsset(BuildConfig.HOTFIX_ID, prefix, ledger.reserved)
            ?: return null
        return HotfixOffer(release, asset.url, asset.sequence, asset.revoke)
    }

    suspend fun install(fix: HotfixOffer, progress: (UpdateSource) -> Unit): HotfixInstallResult =
        withContext(Dispatchers.IO) {
            executeHotfixInstall(
                fix = fix,
                offer = ::offer,
                isTestSource = { HotfixSource.testPrefix(it) != null },
                lookup = lookup,
                verifyAndRead = ::verifiedBytes,
                ledger = ledger,
                guard = guard,
                filesDir = app.filesDir,
                patchServiceRunning = { TinkerServiceInternals.isTinkerPatchServiceRunning(app) },
                patchIdOf = { SharePatchFileUtil.getMD5(it) },
                activeResults = results,
                submitPatch = { AsyncListener(app).onPatchReceived(it) == 0 },
                onRunningPatchChanged = { AppUpdateChecker.installRunningAndroidPatch(runningPatch()) },
                progress = progress,
                onFailure = { failure ->
                    Log.w(
                        HOTFIX_TAG,
                        "stage=${failure.stage} reason=${failure.reason} reserved=${failure.reserved} error=${failure.errorType}",
                    )
                },
            )
        }

    @Suppress("DEPRECATION")
    private fun verifiedBytes(fix: HotfixOffer): ByteArray? {
        val envelope = HotfixSource.read(
            app,
            if (fix.revoke) fix.url else fix.url + ".manifest",
            MAX_HOTFIX_MANIFEST_BYTES,
        )
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val signer = info.signingInfo?.apkContentsSigners?.singleOrNull()?.toByteArray()
            ?: throw HotfixVerificationException("apk_signer_unavailable")
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(signer.inputStream())
        val baseSha256 = sha256Hex(File(app.applicationInfo.sourceDir).inputStream())
        val manifest = verifyHotfixManifest(
            envelope = envelope,
            cert = cert,
            expected = ExpectedHotfixManifest(
                baseId = BuildConfig.HOTFIX_ID,
                packageName = app.packageName,
                versionCode = info.longVersionCode,
                tag = fix.release.tagName,
                fileName = fix.url.substringAfterLast('/'),
                baseSha256 = baseSha256,
                sequence = fix.sequence,
                revoke = fix.revoke,
            ),
        )
        if (manifest.revoke) return null
        val patch = HotfixSource.read(app, fix.url, manifest.length)
        return verifyHotfixPayload(patch, manifest)
    }
}
