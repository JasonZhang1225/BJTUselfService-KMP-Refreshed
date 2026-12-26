package team.bjtuss.bjtuselfservice.kmp.update

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.tencent.tinker.lib.listener.DefaultPatchListener
import com.tencent.tinker.lib.service.DefaultTinkerResultService
import com.tencent.tinker.lib.service.PatchResult
import com.tencent.tinker.loader.shareutil.SharePatchFileUtil
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import team.bjtuss.bjtuselfservice.kmp.BjtuApplication
import team.bjtuss.bjtuselfservice.kmp.BuildConfig
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource
import team.bjtuss.bjtuselfservice.shared.update.androidHotfixAsset

internal data class HotfixOffer(
    val release: AppUpdateChecker.Release,
    val url: String,
    val sequence: Long,
    val revoke: Boolean,
)

private val results = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

class HotfixResultService : DefaultTinkerResultService() {
    override fun checkIfNeedKill(result: PatchResult) = false

    override fun onPatchResult(result: PatchResult) {
        try {
            super.onPatchResult(result)
        } finally {
            result.rawPatchFilePath?.let { results.remove(it)?.complete(result.isSuccess) }
        }
    }
}

private class AsyncListener(context: Context) : DefaultPatchListener(context) {
    override fun onPatchReceived(path: String) = checkPackageAndRunPatchService(path, true)
}

internal class AndroidHotfix(
    private val app: Application,
    private val lookup: suspend (UpdateSource, String) -> AppUpdateChecker.Release?,
) {
    private val ledger by lazy { app.getSharedPreferences("hotfix_" + BuildConfig.HOTFIX_ID, Context.MODE_PRIVATE) }

    private val loadedId = (app as BjtuApplication).startupGuard?.loadedPatchId()?.takeIf { it.isNotBlank() }

    // The loader decides which patch actually ran. Never infer it from the last download
    // or the anti-replay counter: either may refer to a failed or still-pending update.
    fun runningPatch(): AppUpdateChecker.AndroidPatch? {
        val id = loadedId ?: return null
        val tag = ledger.getString("tag.$id", null) ?: return null
        return AppUpdateChecker.AndroidPatch(
            BuildConfig.HOTFIX_ID, tag, ledger.getLong("reserved", 0), ledger.getString("notes.$id", null),
        )
    }

    fun offer(release: AppUpdateChecker.Release): HotfixOffer? {
        if (BuildConfig.DEBUG || Build.VERSION.SDK_INT !in 36..37 ||
            Build.SUPPORTED_ABIS.firstOrNull() != "arm64-v8a" || !AppUpdateChecker.isNewer(release, current = BuildConfig.VERSION_NAME) ||
            AppUpdateChecker.compareVersions(release.tagName, runningPatch()?.version ?: BuildConfig.VERSION_NAME) < 0
        ) return null
        val prefix = AppUpdateChecker.installerDownloadUrl(release, currentPlatform())
            ?.let { it.substringBeforeLast('/') + "/" } ?: HotfixSource.testPrefix(release) ?: return null
        val asset = release.androidHotfixAsset(BuildConfig.HOTFIX_ID, prefix, ledger.getLong("reserved", 0))
            ?: return null
        return HotfixOffer(release, asset.url, asset.sequence, asset.revoke)
    }

    private suspend fun fetch(fix: HotfixOffer, progress: (UpdateSource) -> Unit): Pair<UpdateSource, ByteArray?> {
        val first = fix.release.source
        try {
            return first to verifiedBytes(fix)
        } catch (failure: java.io.IOException) {
            // Switch only on transport errors, never on an invalid signature or incompatible APK.
            if (HotfixSource.testPrefix(fix.release) != null) throw failure
            currentCoroutineContext().ensureActive()
            val other = if (first == UpdateSource.GITHUB) UpdateSource.GITEE else UpdateSource.GITHUB
            progress(other)
            val release = requireNotNull(lookup(other, fix.release.tagName))
            val alternate = requireNotNull(offer(release))
            require(release.tagName == fix.release.tagName && release.source == other &&
                alternate.sequence == fix.sequence && alternate.revoke == fix.revoke)
            return other to verifiedBytes(alternate)
        }
    }

    suspend fun install(fix: HotfixOffer, progress: (UpdateSource) -> Unit): UpdateSource? {
        progress(fix.release.source)
        return try {
            withContext(Dispatchers.IO) {
                require(offer(fix.release) == fix)
                val (source, patch) = fetch(fix, progress)
                currentCoroutineContext().ensureActive()
                require(offer(fix.release) == fix)
                if (fix.revoke) {
                    check(ledger.edit().putLong("reserved", fix.sequence).putBoolean("withdrawn", true).commit())
                    AppUpdateChecker.installRunningAndroidPatch(runningPatch())
                    return@withContext source
                }
                checkNotNull(patch)
                if (ledger.getBoolean("withdrawn", false)) {
                    check((app as BjtuApplication).startupGuard?.canReplaceAfterWithdrawal(app) == true)
                }
                val part = File(app.filesDir, "hotfix.part")
                val staged = File(app.filesDir, "hotfix-${fix.sequence}.apk")
                try {
                    part.outputStream().use { it.write(patch); it.fd.sync() }
                    require((app as BjtuApplication).startupGuard?.rejects(part) == false)
                    Files.move(part.toPath(), staged.toPath(), ATOMIC_MOVE)
                } finally {
                    part.delete()
                }
                val path = staged.absolutePath
                val result = CompletableDeferred<Boolean>()
                var submitted = false
                try {
                    currentCoroutineContext().ensureActive()
                    // Reserve before crossing the process boundary. A lost callback must not allow replay.
                    // Tinker's file ID is only a lookup key. verifiedBytes already checked
                    // the signed tag, base APK, sequence and SHA-256 of this payload.
                    val id = checkNotNull(SharePatchFileUtil.getMD5(staged))
                    require(id.isNotBlank() && id != loadedId)
                    check(ledger.edit()
                        .putLong("reserved", fix.sequence)
                        .putBoolean("withdrawn", false)
                        .putString("tag.$id", fix.release.tagName)
                        .putString("notes.$id", fix.release.body?.takeIf { it.length <= 65_536 })
                        .commit())
                    AppUpdateChecker.installRunningAndroidPatch(runningPatch())
                    results[path] = result
                    submitted = AsyncListener(app).onPatchReceived(path) == 0
                    if (submitted && withTimeoutOrNull(90_000) { result.await() } == true) source else null
                } finally {
                    results.remove(path)
                    if (!submitted || result.isCompleted) staged.delete()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun verifiedBytes(fix: HotfixOffer): ByteArray? {
        val envelope = HotfixSource.read(app, if (fix.revoke) fix.url else fix.url + ".manifest", 4096)
        val rows = envelope.decodeToString(throwOnInvalidSequence = true).split('\n')
        require(rows.size == 2)
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val signer = info.signingInfo!!.apkContentsSigners.single().toByteArray()
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(signer.inputStream())
        require(Signature.getInstance("SHA256withRSA").run {
            initVerify(cert)
            update(rows[0].toByteArray())
            verify(Base64.getDecoder().decode(rows[1]))
        })
        val fields = rows[0].split('|')
        require(fields.size == 9 && fields[0] == BuildConfig.HOTFIX_ID && fields[1] == app.packageName &&
            fields[2] == info.longVersionCode.toString() && fields[3] == fix.release.tagName &&
            fields[4] == fix.url.substringAfterLast('/') && fields[6] == fix.sequence.toString())
        require(fields[5] == sha256(File(app.applicationInfo.sourceDir).inputStream()))
        if (fix.revoke) {
            require(fields[7] == "0" && fields[8] == "revoke")
            return null
        }
        val length = fields[7].toInt()
        require(length in 1..2_097_152)
        val patch = HotfixSource.read(app, fix.url, length)
        require(patch.size == length && sha256(patch.inputStream()) == fields[8])
        return patch
    }

    private fun sha256(stream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        stream.use {
            val buffer = ByteArray(65536)
            while (true) {
                val count = it.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
