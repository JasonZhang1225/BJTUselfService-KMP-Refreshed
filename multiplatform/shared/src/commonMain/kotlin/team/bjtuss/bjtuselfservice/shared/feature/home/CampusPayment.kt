package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.runtime.Composable

/** 电费链接的标准 QR（版本 3、M 级纠错），白边由 QrCodeImage 统一添加。 */
private val electricityQrMatrix = listOf(
    "11111110011010001001101111111",
    "10000010011011011000001000001",
    "10111010101000110000101011101",
    "10111010101011100110001011101",
    "10111010110011001111101011101",
    "10000010100000010100101000001",
    "11111110101010101010101111111",
    "00000000111010100010100000000",
    "10111110000101111100001111100",
    "11010101000110101011111110001",
    "11001011101000110110011010000",
    "11001001101100011001100001010",
    "00101011010111111101000101100",
    "11101000111001101111011110001",
    "01011111011100011100101111100",
    "00100101000100100010111000010",
    "00001010011110010110110001100",
    "11110000000001001111111110101",
    "10111011110011111100001110100",
    "10100100111101011000111110010",
    "11100010010100110100111110111",
    "00000000101000001001100011111",
    "11111110011100010101101011100",
    "10000010110100111001100010010",
    "10111010100110000000111110111",
    "10111010111000101100100001111",
    "10111010101001111100111111110",
    "10000010000001111000110101010",
    "11111110110111010101011111100",
)

internal enum class CampusPayment(val label: String, val url: String, val qr: QrCodeImage) {
    NETWORK(
        "网费",
        "https://weixin.bjtu.edu.cn/pay/wap/network/recharge.html",
        QrCodeImage(NETWORK_PAYMENT_QR_MATRIX, quietZone = 4, fileName = "校园网缴费二维码"),
    ),
    ELECTRICITY(
        "电费",
        "https://weixin.bjtu.edu.cn/w_electricity",
        QrCodeImage(electricityQrMatrix, quietZone = 4, fileName = "电费缴费二维码"),
    ),
}

/** 仅接受两种固定缴费目标。回调只表示系统是否启动微信，不代表网页加载或缴费成功。 */
internal typealias WeChatLauncher = (CampusPayment, (Boolean) -> Unit) -> Unit

@Composable
internal expect fun rememberWeChatLauncher(): WeChatLauncher?
