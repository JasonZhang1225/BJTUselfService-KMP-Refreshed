package team.bjtuss.bjtuselfservice.shared.feature.settings

import com.google.zxing.BinaryBitmap
import com.google.zxing.LuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.encoder.Encoder
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

internal actual fun passwordQrMatrix(value: String): List<String> {
    val matrix = Encoder.encode(value, ErrorCorrectionLevel.M).matrix
    return List(matrix.height) { y ->
        buildString { for (x in 0 until matrix.width) append(if (matrix.get(x, y).toInt() == 1) '1' else '0') }
    }
}

internal fun readPasswordQr(source: LuminanceSource): String? =
    runCatching { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text }
        .getOrNull()?.takeIf { it.startsWith("bjtu-vault-1:") && it.length == 56 }
