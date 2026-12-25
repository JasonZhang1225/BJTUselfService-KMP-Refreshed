package team.bjtuss.bjtuselfservice.kmp.update

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.tencent.tinker.lib.listener.DefaultPatchListener
import com.tencent.tinker.lib.service.DefaultTinkerResultService
import com.tencent.tinker.lib.service.PatchResult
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

internal data class HotfixOffer(val release: AppUpdateChecker.Release, val url: String, val sequence: Long)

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

internal class AndroidHotfix(private val app: Application) {
    private val ledger by lazy { app.getSharedPreferences("hotfix_" + BuildConfig.HOTFIX_ID, Context.MODE_PRIVATE) }
    private val filename = Regex("android-" + BuildConfig.HOTFIX_ID + "-([1-9][0-9]{0,17})[.]patch")

    fun offer(release: AppUpdateChecker.Release): HotfixOffer? {
        if (BuildConfig.DEBUG || Build.VERSION.SDK_INT !in 36..37 ||
            Build.SUPPORTED_ABIS.firstOrNull() != "arm64-v8a" || !AppUpdateChecker.isNewer(release)
        ) return null
        val prefix = AppUpdateChecker.installerDownloadUrl(release, currentPlatform())
            ?.let { it.substringBeforeLast('/') + "/" } ?: HotfixSource.testPrefix(release) ?: return null
        val patch = release.assets.singleOrNull { filename.matches(it.name) } ?: return null
        val meta = release.assets.singleOrNull { it.name == patch.name + ".manifest" } ?: return null
        if (patch.downloadUrl != prefix + patch.name || meta.downloadUrl != prefix + meta.name) return null
        val sequence = filename.matchEntire(patch.name)!!.groupValues[1].toLong()
        if (sequence <= ledger.getLong("reserved", 0)) return null
        return HotfixOffer(release, patch.downloadUrl, sequence)
    }

    suspend fun install(fix: HotfixOffer, progress: (UpdateSource) -> Unit): UpdateSource? {
        progress(fix.release.source)
        return try {
            withContext(Dispatchers.IO) {
                require(offer(fix.release) == fix)
                val patch = verifiedBytes(fix)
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
                    check(ledger.edit().putLong("reserved", fix.sequence).commit())
                    results[path] = result
                    submitted = AsyncListener(app).onPatchReceived(path) == 0
                    if (submitted && withTimeoutOrNull(90_000) { result.await() } == true) fix.release.source else null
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
    private fun verifiedBytes(fix: HotfixOffer): ByteArray {
        val envelope = HotfixSource.read(app, fix.url + ".manifest", 4096)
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
        val length = fields[7].toInt()
        require(length in 1..2_097_152)
        require(fields[5] == sha256(File(app.applicationInfo.sourceDir).inputStream()))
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
