package team.bjtuss.bjtuselfservice.kmp.update

import android.app.Application
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.bjtuss.bjtuselfservice.kmp.BuildConfig
import team.bjtuss.bjtuselfservice.shared.data.homework.HomeworkJsonParseResult
import team.bjtuss.bjtuselfservice.shared.data.homework.SubmittedHomeworkParseResult
import team.bjtuss.bjtuselfservice.shared.data.homework.parseHomeworkList
import team.bjtuss.bjtuselfservice.shared.data.homework.parseSubmittedHomeworkAttachments
import team.bjtuss.bjtuselfservice.shared.domain.grade.Grade
import team.bjtuss.bjtuselfservice.shared.domain.grade.GradeInfoResult
import team.bjtuss.bjtuselfservice.shared.domain.grade.calculateGradeInfo
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

/** Isolated build only. No access to accounts, cookies or local attachments. */
internal object HotfixSource {
    private const val LOG = "AcademicPatchCI"
    private const val TAG = "v2.0.6-ci"
    private const val REPO = AppUpdateChecker.REPO
    private const val BRANCH = "test-android-hotfix-assets"
    private val prefix = "https://raw.githubusercontent.com/$REPO/$BRANCH/${BuildConfig.HOTFIX_ID}/"
    private val http = HotfixHttp(setOf("raw.githubusercontent.com", "api.github.com"))

    fun testPrefix(release: AppUpdateChecker.Release): String? =
        prefix.takeIf { release.disposableTest && release.tagName == TAG }

    suspend fun initialRelease(app: Application): AppUpdateChecker.Release? = withContext(Dispatchers.IO) {
        check(app.packageName.endsWith(".hfci"))
        probe()
        try {
            val name = read(app, prefix + "offer.txt", 256).decodeToString().trim()
            require(name.matches(Regex("android-${BuildConfig.HOTFIX_ID}-[1-9][0-9]{0,17}[.]patch")))
            AppUpdateChecker.Release(
                TAG, htmlUrl = "https://github.com/$REPO/tree/$BRANCH",
                body = "隔离测试 · 作业列表、附件解析和加权成绩。仅使用模拟数据。",
                assets = listOf(name, "$name.manifest").map { AppUpdateChecker.ReleaseAsset(it, prefix + it) },
                disposableTest = true,
            )
        } catch (failure: Exception) {
            Log.w(LOG, "No offer: ${failure.javaClass.simpleName}")
            null
        }
    }

    fun read(app: Application, location: String, limit: Int): ByteArray {
        check(app.packageName.endsWith(".hfci") && location.startsWith(prefix))
        val name = location.removePrefix(prefix)
        require(name.matches(Regex("[A-Za-z0-9_.-]+")) && name !in setOf(".", ".."))
        val bytes = try {
            http.read(location, limit)
        } catch (_: java.io.IOException) {
            val path = "${BuildConfig.HOTFIX_ID}/$name"
            http.read(
                "https://api.github.com/repos/$REPO/contents/$path?ref=$BRANCH",
                limit, "application/vnd.github.raw+json",
            )
        }
        Log.i(LOG, "HTTPS $name bytes=${bytes.size}")
        return bytes
    }

    private fun probe() {
        fun listOk(key: String): Boolean {
            val body = """{"STATUS":"0","$key":[{"id":1,"course_id":2,"course_name":"demo","title":"fixture"}]}"""
            return (parseHomeworkList(body, 0) as? HomeworkJsonParseResult.Success)?.value?.singleOrNull()?.title == "fixture"
        }
        fun attachmentOk(css: String): Boolean {
            val html = """<div class="$css" onclick="download('/demo','demo.pdf','1')"></div>"""
            val parsed = parseSubmittedHomeworkAttachments(html) as? SubmittedHomeworkParseResult.Success
            return parsed?.attachments?.singleOrNull()?.fileName == "demo.pdf"
        }
        fun row(score: Int) = Grade(0, "demo", "", "A,$score", "1", "", "")
        val result = calculateGradeInfo(listOf(row(80), row(100), row(120))) as? GradeInfoResult.Calculated
        val legacy = listOk("courseNoteList") && attachmentOk("homeworkContent")
        Log.i(LOG, "legacy=$legacy json=${listOk("assignmentList")} html=${attachmentOk("submittedFile")} average=${result?.averageScore}")
    }
}
