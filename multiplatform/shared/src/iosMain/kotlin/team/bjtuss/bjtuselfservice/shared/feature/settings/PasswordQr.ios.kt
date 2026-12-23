@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.runtime.*
import platform.UIKit.*
import platform.darwin.NSObject
import team.bjtuss.bjtuselfservice.shared.BJTUAuthorizationMatrix
import team.bjtuss.bjtuselfservice.shared.BJTUReadAuthorizationImage
import team.bjtuss.bjtuselfservice.shared.BJTUVaultPresenter
import team.bjtuss.bjtuselfservice.shared.BJTUVaultCamera

internal actual val scanPasswordLabel = "拍摄原设备授权码"
internal actual fun passwordQrMatrix(value: String): List<String> =
    BJTUAuthorizationMatrix(value)?.takeIf { it.isNotEmpty() }?.lines().orEmpty()

private class VaultPhotoDelegate(val callback: (String?) -> Unit) :
    NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
    override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) {
        val code = BJTUReadAuthorizationImage(didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage)
        picker.dismissViewControllerAnimated(true) { callback(code) }
    }

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
        picker.dismissViewControllerAnimated(true, completion = null)
    }
}

@Composable
internal actual fun rememberPasswordScanner(onResult: (String?) -> Unit): () -> Unit {
    val result by rememberUpdatedState(onResult)
    val handler = remember { VaultPhotoDelegate { result(it) } }
    return {
        val top = BJTUVaultPresenter()
        val camera = BJTUVaultCamera()
        if (top == null || camera == null) {
            result(null)
        } else {
            camera.delegate = handler
            top.presentViewController(camera, animated = true, completion = null)
        }
    }
}
