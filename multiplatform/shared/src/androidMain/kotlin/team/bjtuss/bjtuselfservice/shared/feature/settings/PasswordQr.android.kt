@file:Suppress("DEPRECATION")

package team.bjtuss.bjtuselfservice.shared.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.zxing.PlanarYUVLuminanceSource
import kotlinx.coroutines.*

internal actual val scanPasswordLabel = "扫描原设备授权码"

@Composable
internal actual fun rememberPasswordScanner(onResult: (String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val result by rememberUpdatedState(onResult)
    var scanning by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) scanning = true else result(null)
    }
    if (scanning) {
        val scope = rememberCoroutineScope()
        val camera = remember { VaultCamera(scope) { scanning = false; result(it) } }
        DisposableEffect(camera) { onDispose { camera.close() } }
        AndroidView(factory = { TextureView(it).apply { surfaceTextureListener = camera; camera.view = this } },
            modifier = Modifier.fillMaxWidth().height(260.dp))
        TextButton(onClick = { scanning = false }) { Text("停止扫码") }
    }
    return {
        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scanning = true
        else permission.launch(Manifest.permission.CAMERA)
    }
}

// Only sample the luminance plane in memory. No image files, gallery, external scanner or network.
private class VaultCamera(val scope: CoroutineScope, val result: (String?) -> Unit) : TextureView.SurfaceTextureListener {
    var view: TextureView? = null
    private var active: Camera? = null
    private var decoding: Job? = null

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        try {
            val camera = Camera.open()
            active = camera
            val info = Camera.CameraInfo().also { Camera.getCameraInfo(0, it) }
            val degrees = when (view?.display?.rotation) {
                Surface.ROTATION_90 -> 90
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 270
                else -> 0
            }
            camera.setDisplayOrientation((info.orientation - degrees + 360) % 360)
            val params = camera.parameters
            if (Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE in params.supportedFocusModes.orEmpty()) {
                params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                camera.parameters = params
            }
            val size = camera.parameters.previewSize
            camera.setPreviewTexture(surface)
            camera.setPreviewCallback { bytes, source ->
                if (source !== active || decoding?.isActive == true || bytes == null) return@setPreviewCallback
                val frame = bytes.copyOf(size.width * size.height)
                decoding = scope.launch {
                    val value = withContext(Dispatchers.Default) {
                        try {
                            readPasswordQr(PlanarYUVLuminanceSource(frame, size.width, size.height,
                                0, 0, size.width, size.height, false))
                        } finally { frame.fill(0) }
                    }
                    if (value != null && active === source) {
                        source.setPreviewCallback(null)
                        result(value)
                    } else delay(150)
                }
            }
            camera.startPreview()
        } catch (_: Exception) {
            close()
            result(null)
        }
    }

    fun close() {
        decoding?.cancel()
        val camera = active ?: return
        active = null
        runCatching { camera.setPreviewCallback(null); camera.stopPreview() }
        camera.release()
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean { close(); return true }
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
}
