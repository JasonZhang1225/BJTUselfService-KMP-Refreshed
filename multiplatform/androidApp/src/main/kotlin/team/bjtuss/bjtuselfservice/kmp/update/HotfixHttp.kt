package team.bjtuss.bjtuselfservice.kmp.update

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal class HotfixHttp(private val hosts: Set<String>) {
    fun read(location: String, limit: Int, accept: String = "*/*"): ByteArray {
        var url = URL(location)
        repeat(5) {
            if (url.protocol != "https" || url.host !in hosts || url.userInfo != null || url.port !in setOf(-1, 443)) {
                throw IOException("Unexpected release location")
            }
            val connection = url.openConnection() as HttpsURLConnection
            try {
                connection.setRequestProperty("Accept", accept)
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 8_000
                connection.readTimeout = 12_000
                connection.useCaches = false
                when (connection.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        val next = connection.getHeaderField("Location") ?: throw IOException("Missing redirect")
                        url = URL(url, next)
                    }
                    200 -> {
                        if (connection.contentLengthLong > limit) throw IOException("Oversize")
                        connection.inputStream.use { input ->
                            val bytes = ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) return bytes.toByteArray()
                                if (n > limit - bytes.size()) throw IOException("Oversize")
                                bytes.write(buffer, 0, n)
                            }
                        }
                    }
                    else -> throw IOException("Asset unavailable")
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Redirect loop")
    }
}
