package team.bjtuss.bjtuselfservice.kmp

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.delay
import team.bjtuss.bjtuselfservice.kmp.live.CourseLiveUpdates
import team.bjtuss.bjtuselfservice.shared.App
import team.bjtuss.bjtuselfservice.shared.AuthenticatedSession
import team.bjtuss.bjtuselfservice.kmp.update.AndroidUpdateHost
import team.bjtuss.bjtuselfservice.kmp.update.observeAndroidUpdateInstallation
import team.bjtuss.bjtuselfservice.shared.logging.AppLog

class MainActivity : ComponentActivity() {
    private val guard get() = (application as BjtuApplication).startupGuard
    private val nativeHostState = team.bjtuss.bjtuselfservice.shared.feature.shell.NativeHostState()
    private val refreshRate = AndroidRefreshRateController(this)
    private lateinit var runtimeOwner: AndroidAppRuntimeOwner
    private val publishSession: (AuthenticatedSession?) -> Unit = { runtimeOwner.publish(it) }
    // 卡片 Live 菜单第一次开启时申请通知权限；结果交回实时动态协调器。
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        CourseLiveUpdates.onPermissionResult(this, granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        guard?.enteringScreen()
        super.onCreate(savedInstanceState)
        AndroidAuthenticatedSessionRegistry.installLifecycle(application)
        // 课表快照写入后通知桌面小组件重排、实时动态重新对齐（进程内一次即可，重复调用无副作用）。
        team.bjtuss.bjtuselfservice.shared.feature.widget.installAndroidCourseWidgetStore(this) {
            team.bjtuss.bjtuselfservice.kmp.widget.CourseWidgetUpdater.updateAll(it)
            CourseLiveUpdates.reconcile(it)
        }
        CourseLiveUpdates.install(this)
        CourseLiveUpdates.attachPermissionRequester {
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        // 课程回放下载/合成时的保活：前台服务负责通知栏进度，任务本身仍在会话作用域里跑。
        team.bjtuss.bjtuselfservice.shared.media.PlaybackPlatformHooks.backgroundHost =
            team.bjtuss.bjtuselfservice.kmp.playback.AndroidPlaybackBackgroundHost(applicationContext)
        enableImmersiveEdgeToEdge()
        // 调试日志只在 debug 构建开启；release 保持关闭。
        AppLog.enabled = BuildConfig.DEBUG
        // 不要在此处预热 WebView：Chromium 会让 HyperOS 把应用标成「跟随应用内设置」并锁 60Hz。
        refreshRate.start()
        runtimeOwner = ViewModelProvider(this)[AndroidAppRuntimeOwner::class.java]
        val fileGateway = AndroidFileGateway(this)
        observeAndroidUpdateInstallation()
        setContent {
            LaunchedEffect(Unit) {
                withFrameNanos { }
                withFrameNanos { }
                delay(1_000)
                while (!hasWindowFocus() || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    delay(150)
                }
                guard?.rendered()
            }
            AndroidUpdateHost {
                App(
                    appRuntime = runtimeOwner.runtime,
                    accountSecurityStore = runtimeOwner.securityStore,
                    cacheStoreHandle = runtimeOwner.cacheStore,
                    fileGateway = fileGateway,
                    playbackRecovery = runtimeOwner.playbackRecovery,
                    directoryGateway = fileGateway,
                    nativeNavigationEnabled = true,
                    nativeHostState = nativeHostState,
                    onOpenExternalUrl = ::openExternalUrl,
                    onOpenNativeRoute = { routeId ->
                        if (BuildConfig.DEBUG) Log.d("NativeNavigation", "Root requested route=$routeId sessionReady=${AndroidAuthenticatedSessionRegistry.session != null}")
                        startActivity(NativeDetailActivity.intentFor(this, routeId))
                    },
                    onAuthenticatedSessionChanged = publishSession,
                )
            }
        }
    }

    override fun onStart() {
        guard?.enteringScreen()
        super.onStart()
    }

    override fun onStop() {
        guard?.leavingScreen()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        AndroidAuthenticatedSessionRegistry.session?.reportActivePage(null)
        AndroidAuthenticatedSessionRegistry.notifyAppBecameActive()
        // 从设置页回来时通知权限可能变了；也补上后台没按时到的换课。
        CourseLiveUpdates.reconcile(this)
        refreshRate.apply()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) refreshRate.apply()
    }

    override fun onDestroy() {
        refreshRate.stop()
        CourseLiveUpdates.attachPermissionRequester(null)
        super.onDestroy()
    }

    private fun openExternalUrl(url: String) {
        openHttpsUrl(this, url)
    }
}
