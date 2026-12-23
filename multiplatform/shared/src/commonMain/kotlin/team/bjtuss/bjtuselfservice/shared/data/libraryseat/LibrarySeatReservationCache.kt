package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore

/** 本机缓存里的图书馆座位预约语境键；只存预约事实，不含账号凭据。 */
const val LIBRARY_SEAT_RESERVATIONS_KEY = "agent.library.reservations"

private val librarySeatBookingJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun encodeLibrarySeatBookings(bookings: List<LibrarySeatBooking>): String =
    librarySeatBookingJson.encodeToString(ListSerializer(LibrarySeatBooking.serializer()), bookings)

fun decodeLibrarySeatBookings(raw: String?): List<LibrarySeatBooking> =
    raw?.takeIf(String::isNotBlank)?.let { text ->
        runCatching { librarySeatBookingJson.decodeFromString(ListSerializer(LibrarySeatBooking.serializer()), text) }.getOrNull()
    }.orEmpty()

/** 写入本机预约语境（供 CLI、远程快照与本地小花 BYOK 读取；fixture 与刷新流程共用）。 */
fun saveLibrarySeatBookings(cache: CacheStore, studentId: String, bookings: List<LibrarySeatBooking>) {
    cache.putMetadata(studentId, LIBRARY_SEAT_RESERVATIONS_KEY, encodeLibrarySeatBookings(bookings))
}

fun loadLibrarySeatBookings(cache: CacheStore, studentId: String): List<LibrarySeatBooking> =
    decodeLibrarySeatBookings(cache.metadata(studentId, LIBRARY_SEAT_RESERVATIONS_KEY))
