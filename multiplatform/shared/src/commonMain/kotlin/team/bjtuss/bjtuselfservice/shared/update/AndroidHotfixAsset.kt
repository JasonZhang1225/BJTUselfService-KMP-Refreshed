package team.bjtuss.bjtuselfservice.shared.update

data class AndroidHotfixAsset(val url: String, val sequence: Long, val revoke: Boolean)

/** Only the newest sequence may be offered. A partial upload must never restore an older fix. */
fun AppUpdateChecker.Release.androidHotfixAsset(
    base: String,
    prefix: String,
    reserved: Long,
): AndroidHotfixAsset? {
    val pattern = Regex("android-" + Regex.escape(base) + "-([1-9][0-9]{0,17})[.](patch(?:[.]manifest)?|revoke)")
    val matches = assets.mapNotNull { asset ->
        pattern.matchEntire(asset.name)?.let { it.groupValues[1].toLong() to asset }
    }
    val latest = matches.maxOfOrNull { it.first } ?: return null
    if (latest <= reserved) return null
    val chosen = matches.filter { it.first == latest }.map { it.second }
    val stem = "android-$base-$latest"
    val revoke = chosen.size == 1 && chosen.single().name == "$stem.revoke"
    if (!revoke && chosen.map { it.name }.sorted() != listOf("$stem.patch", "$stem.patch.manifest")) return null
    if (chosen.any { it.downloadUrl != prefix + it.name }) return null
    return AndroidHotfixAsset(prefix + stem + if (revoke) ".revoke" else ".patch", latest, revoke)
}
