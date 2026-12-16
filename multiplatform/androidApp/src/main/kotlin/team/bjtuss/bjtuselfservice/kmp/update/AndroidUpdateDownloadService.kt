package team.bjtuss.bjtuselfservice.kmp.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.kmp.BjtuApplication
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource

private const val UPDATE_CHANNEL = "app_update"
private const val DOWNLOAD_NOTIFICATION_ID = 2203
internal const val UPDATE_READY_NOTIFICATION_ID = 2204

class AndroidUpdateDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private val downloads get() = (application as BjtuApplication).appUpdates
    private var lastSource: UpdateSource? = null
    private var lastPublished = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (job?.isCompleted == false) return START_NOT_STICKY
        ensureUpdateNotificationChannel(this)
        try {
            val notification = downloadingNotification()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(DOWNLOAD_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(DOWNLOAD_NOTIFICATION_ID, notification)
            }
        } catch (_: RuntimeException) {
            downloads.failToStart()
            stopSelf()
            return START_NOT_STICKY
        }
        val release = downloads.takeRequest()
        if (release == null) {
            removeForeground()
            return START_NOT_STICKY
        }
        lastSource = null
        lastPublished = 0
        job = scope.launch {
            try {
                downloads.transfer(release, ::publishProgress)
            } finally {
                removeForeground()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        job?.cancel(AndroidUpdateServiceInterrupted("系统已暂停后台下载，请回到 App 后重试。"))
        removeForeground()
    }

    override fun onDestroy() {
        scope.cancel(AndroidUpdateServiceInterrupted("后台下载已停止，请重试。"))
        super.onDestroy()
    }

    private fun removeForeground() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun publishProgress(source: UpdateSource, fraction: Float?) {
        val now = SystemClock.elapsedRealtime()
        if (source == lastSource && now - lastPublished < 750L) return
        lastSource = source
        lastPublished = now
        scope.launch {
            if (job?.isActive == true) {
                runCatching {
                    getSystemService(NotificationManager::class.java)
                        ?.notify(DOWNLOAD_NOTIFICATION_ID, downloadingNotification(source, fraction))
                }
            }
        }
    }

    private fun downloadingNotification(source: UpdateSource? = null, fraction: Float? = null): Notification =
        Notification.Builder(this, UPDATE_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("正在下载更新")
            .setContentText(source?.label)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, fraction?.let { (it * 100).roundToInt() } ?: 0, fraction == null)
            .build()
}

private fun ensureUpdateNotificationChannel(context: Context) {
    val channel = NotificationChannel(UPDATE_CHANNEL, "应用更新", NotificationManager.IMPORTANCE_LOW)
    context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
}

internal fun postUpdateReadyNotification(context: Context, tag: String) {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    if (!manager.areNotificationsEnabled()) return
    ensureUpdateNotificationChannel(context)
    val intent = AndroidUpdateInstallActivity.intent(context, tag)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val tap = PendingIntent.getActivity(
        context, UPDATE_READY_NOTIFICATION_ID, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    val notification = Notification.Builder(context, UPDATE_CHANNEL)
        .setSmallIcon(android.R.drawable.stat_sys_download_done)
        .setContentTitle("更新已下载，点击安装")
        .setContentText(tag)
        .setContentIntent(tap)
        .setAutoCancel(true)
        .build()
    runCatching { manager.notify(UPDATE_READY_NOTIFICATION_ID, notification) }
}
