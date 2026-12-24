package io.github.buildcool.oneplace.queue

/**
 * The same video, reel or post has the same key, whichever way its link is written, so a second download of it
 * can be noticed. Mirrors linkKey() in src/core/duplicates.ts (tests/link-keys.json is checked against both).
 */
object LinkKey {
    private val PARTS = Regex("""^https?://([^/?#]+)([^?#]*)(?:\?([^#]*))?""", RegexOption.IGNORE_CASE)
    private val MOBILE = Regex("""^(?:www|m|mobile|web|mbasic|touch|old|new|np|amp)\.""")
    private val TRACKING = setOf(
        "fbclid", "gclid", "dclid", "msclkid", "igsh", "igshid", "mibextid", "rdid", "share_url", "sfnsn", "wtsid", "ref_src", "ref_url",
        "_rdr", "xmt", "is_from_webapp", "sender_device", "web_id", "share_app_id", "share_link_id", "share_item_id", "u_code", "preview_pb",
        "checksum", "sec_user_id", "utm",
    )

    fun of(raw: String): String {
        val url = raw.trim()
        val m = PARTS.find(url) ?: return url
        val host = m.groupValues[1].lowercase().substringBefore(':').replace(MOBILE, "")
        val path = m.groupValues[2].trimEnd('/')
        val seg = path.split('/').filter { it.isNotEmpty() }
        val query = m.groupValues[3].split('&').filter { it.isNotEmpty() }.map { it.substringBefore('=') to it.substringAfter('=', "") }
        idOf(host, seg) { k -> query.firstOrNull { it.first == k }?.second?.ifEmpty { null } }?.let { return it }
        val rest = query.filter { it.first !in TRACKING && !it.first.startsWith("utm_") }.map { "${it.first}=${it.second}" }.sorted()
        return host + path + if (rest.isEmpty()) "" else rest.joinToString("&", "?")
    }

    /** "site:id" for links that carry the video's id. */
    private fun idOf(host: String, seg: List<String>, q: (String) -> String?): String? {
        fun after(vararg names: String): String? = seg.indexOfFirst { it in names }.takeIf { it >= 0 }?.let { seg.getOrNull(it + 1) }
        val first = seg.firstOrNull()
        return when {
            host == "youtu.be" -> first?.let { "youtube:$it" }
            host.endsWith("youtube.com") || host.endsWith("youtube-nocookie.com") ->
                (if (first == null || first == "watch") q("v") else if (first in setOf("shorts", "live", "embed", "v", "e")) seg.getOrNull(1) else null)?.let { "youtube:$it" }
            host == "instagram.com" || host == "instagr.am" ->
                (if (first == "share") null else after("p", "reel", "reels", "tv"))?.let { "instagram:$it" }
            host == "x.com" || host == "twitter.com" -> after("status")?.let { "x:$it" }
            host == "tiktok.com" -> after("video", "photo")?.let { "tiktok:$it" }
            host == "reddit.com" -> after("comments")?.let { "reddit:$it" }
            host.contains("pinterest.") -> after("pin")?.let { "pinterest:$it" }
            host == "facebook.com" || host == "fb.com" -> when {
                first == "reel" -> seg.getOrNull(1)
                first == "watch" || first == "video.php" -> q("v")
                seg.getOrNull(1) == "videos" -> seg.getOrNull(2)?.let { seg.last() }
                else -> null
            }?.let { "facebook:$it" }
            else -> null
        }
    }
}
