package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.runtime.*
import com.google.zxing.RGBLuminanceSource
import java.awt.FileDialog
import java.awt.Frame
import javax.imageio.ImageIO
import kotlinx.coroutines.*

internal actual val scanPasswordLabel = "读取本地授权二维码图片"

@Composable
internal actual fun rememberPasswordScanner(onResult: (String?) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val callback by rememberUpdatedState(onResult)
    return {
        val picker = FileDialog(null as Frame?, "读取一次性授权码（请勿使用云相册）", FileDialog.LOAD)
        val file = try { picker.isVisible = true; picker.files.firstOrNull() } finally { picker.dispose() }
        if (file != null) scope.launch {
            callback(withContext(Dispatchers.IO) {
                runCatching {
                    require(file.length() in 1..12_000_000)
                    ImageIO.createImageInputStream(file).use { stream ->
                        val reader = ImageIO.getImageReaders(stream).next()
                        try {
                            reader.input = stream
                            require(reader.getWidth(0).toLong() * reader.getHeight(0) <= 16_000_000)
                            val image = reader.read(0)
                            val pixels = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
                            readPasswordQr(RGBLuminanceSource(image.width, image.height, pixels))
                        } finally { reader.dispose() }
                    }
                }.getOrNull()
            })
        }
    }
}
