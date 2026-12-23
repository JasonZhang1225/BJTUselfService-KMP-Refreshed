package team.bjtuss.bjtuselfservice.shared.data.libraryseat

/**
 * 座位预约提交参数签名与页面 Token 提取工具（对齐官方 `submitVerify.min.js`）。
 *
 * `data/apps/seat/submit` 要求将全部业务参数按字典序排列后拼成
 * `[key=value]...[%sd`~7^/>N4!Q#){'']` 并计算 32 位小写十六进制 MD5 作为 `enc`。
 */
internal object LibrarySeatVerify {
    private const val SUBMIT_SALT = "%sd`~7^/>N4!Q#){''"

    private val tokenPatterns = listOf(
        Regex("""\btoken\s*=\s*['"]([0-9a-fA-F]{16,128})['"]"""),
        Regex("""var\s+token\s*=\s*['"]([^'"]+)['"]"""),
    )

    fun extractSelectToken(html: String): String? {
        for (pattern in tokenPatterns) {
            val match = pattern.find(html)?.groupValues?.getOrNull(1)?.trim()
            if (!match.isNullOrBlank()) return match
        }
        return null
    }

    fun buildVerifyPayload(params: Map<String, String>): String = buildString {
        params.entries.sortedBy { it.key }.forEach { (key, value) ->
            append('[').append(key).append('=').append(value).append(']')
        }
        append('[').append(SUBMIT_SALT).append(']')
    }

    fun computeSubmitEnc(
        deptIdEnc: String,
        roomId: Long,
        day: String,
        startTime: String,
        endTime: String,
        seatNum: String,
        captcha: String = "",
        token: String,
    ): String {
        val payload = buildVerifyPayload(
            mapOf(
                "deptIdEnc" to deptIdEnc,
                "roomId" to roomId.toString(),
                "day" to day,
                "startTime" to startTime,
                "endTime" to endTime,
                "seatNum" to seatNum,
                "captcha" to captcha,
                "token" to token,
            ),
        )
        return md5Hex(payload.encodeToByteArray())
    }

    /** 纯 Kotlin RFC 1321 MD5（四端共用，无 JVM/平台依赖）。 */
    fun md5Hex(input: ByteArray): String {
        val shifts = intArrayOf(
            7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
            5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
            4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
            6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
        )
        val table = intArrayOf(
            0xd76aa478.toInt(), 0xe8c7b756.toInt(), 0x242070db, 0xc1bdceee.toInt(),
            0xf57c0faf.toInt(), 0x4787c62a, 0xa8304613.toInt(), 0xfd469501.toInt(),
            0x698098d8, 0x8b44f7af.toInt(), 0xffff5bb1.toInt(), 0x895cd7be.toInt(),
            0x6b901122, 0xfd987193.toInt(), 0xa679438e.toInt(), 0x49b40821,
            0xf61e2562.toInt(), 0xc040b340.toInt(), 0x265e5a51, 0xe9b6c7aa.toInt(),
            0xd62f105d.toInt(), 0x02441453, 0xd8a1e681.toInt(), 0xe7d3fbc8.toInt(),
            0x21e1cde6, 0xc33707d6.toInt(), 0xf4d50d87.toInt(), 0x455a14ed,
            0xa9e3e905.toInt(), 0xfcefa3f8.toInt(), 0x676f02d9, 0x8d2a4c8a.toInt(),
            0xfffa3942.toInt(), 0x8771f681.toInt(), 0x6d9d6122, 0xfde5380c.toInt(),
            0xa4beea44.toInt(), 0x4bdecfa9, 0xf6bb4b60.toInt(), 0xbebfbc70.toInt(),
            0x289b7ec6, 0xeaa127fa.toInt(), 0xd4ef3085.toInt(), 0x04881d05,
            0xd9d4d039.toInt(), 0xe6db99e5.toInt(), 0x1fa27cf8, 0xc4ac5665.toInt(),
            0xf4292244.toInt(), 0x432aff97, 0xab9423a7.toInt(), 0xfc93a039.toInt(),
            0x655b59c3, 0x8f0ccc92.toInt(), 0xffeff47d.toInt(), 0x85845dd1.toInt(),
            0x6fa87e4f, 0xfe2ce6e0.toInt(), 0xa3014314.toInt(), 0x4e0811a1,
            0xf7537e82.toInt(), 0xbd3af235.toInt(), 0x2ad7d2bb, 0xeb86d391.toInt(),
        )

        val messageLenBytes = input.size
        val numBlocks = ((messageLenBytes + 8) ushr 6) + 1
        val totalLen = numBlocks shl 6
        val padded = ByteArray(totalLen)
        input.copyInto(padded)
        padded[messageLenBytes] = 0x80.toByte()
        var messageLenBits = messageLenBytes.toLong() shl 3
        for (i in 0 until 8) {
            padded[totalLen - 8 + i] = (messageLenBits and 0xffL).toByte()
            messageLenBits = messageLenBits ushr 8
        }

        var a0 = 0x67452301
        var b0 = 0xefcdab89.toInt()
        var c0 = 0x98badcfe.toInt()
        var d0 = 0x10325476

        val buffer = IntArray(16)
        for (block in 0 until numBlocks) {
            val offset = block shl 6
            for (i in 0 until 16) {
                val base = offset + (i shl 2)
                buffer[i] = (padded[base].toInt() and 0xff) or
                    ((padded[base + 1].toInt() and 0xff) shl 8) or
                    ((padded[base + 2].toInt() and 0xff) shl 16) or
                    ((padded[base + 3].toInt() and 0xff) shl 24)
            }
            var a = a0
            var b = b0
            var c = c0
            var d = d0
            for (i in 0 until 64) {
                val f: Int
                val g: Int
                when {
                    i < 16 -> {
                        f = (b and c) or (b.inv() and d)
                        g = i
                    }
                    i < 32 -> {
                        f = (d and b) or (d.inv() and c)
                        g = (5 * i + 1) and 15
                    }
                    i < 48 -> {
                        f = b xor c xor d
                        g = (3 * i + 5) and 15
                    }
                    else -> {
                        f = c xor (b or d.inv())
                        g = (7 * i) and 15
                    }
                }
                val temp = d
                d = c
                c = b
                b += (a + f + table[i] + buffer[g]).rotateLeft(shifts[i])
                a = temp
            }
            a0 += a
            b0 += b
            c0 += c
            d0 += d
        }

        val hexChars = "0123456789abcdef"
        val out = CharArray(32)
        val digestWords = intArrayOf(a0, b0, c0, d0)
        var pos = 0
        for (word in digestWords) {
            for (byteIdx in 0 until 4) {
                val b = (word ushr (byteIdx * 8)) and 0xff
                out[pos++] = hexChars[b ushr 4]
                out[pos++] = hexChars[b and 0x0f]
            }
        }
        return out.concatToString()
    }
}
