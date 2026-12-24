package io.github.buildcool.oneplace

import android.content.Intent
import io.github.buildcool.oneplace.queue.Job
import io.github.buildcool.oneplace.queue.JobStore
import io.github.buildcool.oneplace.queue.LinkKey
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same video under another link is noticed, and an old share is not taken for a new one. */
class LinkKeyTest {
    /** Shared with tests/duplicates.test.ts, so the app and the 1-tap downloads agree. */
    private val groups: List<List<String>> = JSONObject(File("../../tests/link-keys.json").readText()).getJSONArray("groups")
        .let { a -> List(a.length()) { i -> a.getJSONArray(i).let { g -> List(g.length()) { g.getString(it) } } } }

    @Test
    fun sameVideoSameKey() {
        val keys = groups.map { g -> g.map(LinkKey::of).toSet().also { assertEquals("$g → $it", 1, it.size) }.first() }
        assertEquals(groups.size, keys.toSet().size)
        assertEquals("hello", LinkKey.of("hello"))
    }

    @Test
    fun earlierDownloadsOfTheSameLink() {
        fun put(id: String, url: String, mode: String, extra: JSONObject.() -> Unit = {}) =
            JobStore.put(Job.fromRequest(id, JSONObject().put("url", url).put("mode", mode).apply(extra)))
        put("reel", "https://www.instagram.com/reel/AAA/?igsh=one", "video")
        put("song", "https://www.instagram.com/reel/AAA/", "audio")
        put("other", "https://www.instagram.com/reel/BBB/?igsh=one", "video")
        put("short", "https://fb.watch/abc/", "video") { put("link", "https://m.facebook.com/reel/42/") }
        put("list", "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL1", "video") { put("args", JSONArray(listOf("--yes-playlist"))) }
        fun same(url: String, mode: String) = JobStore.same(url, mode).map { it.id }
        assertEquals(listOf("reel"), same("https://www.instagram.com/reel/AAA/?igsh=two", "video"))
        assertEquals(listOf("song"), same("https://www.instagram.com/reel/AAA/?igsh=two", "audio"))
        assertEquals(emptyList<String>(), same("https://www.instagram.com/reel/AAA/", "thumbnail"))
        assertEquals(listOf("short"), same("https://www.facebook.com/reel/42", "video"))
        assertEquals(emptyList<String>(), same("https://youtu.be/dQw4w9WgXcQ", "video"))
        // Kept through a restart of the app.
        assertEquals("https://m.facebook.com/reel/42/", Job.fromStore(JobStore.get("short")!!.toStoreJson()).link)
    }

    @Test
    fun shortLinks() {
        for (u in listOf("https://fb.watch/abc/", "https://www.facebook.com/share/r/1Ab/", "https://vm.tiktok.com/ZM1/", "https://pin.it/x", "https://www.reddit.com/r/videos/s/abc")) {
            assertTrue(u, Shares.isShort(u))
        }
        for (u in listOf("https://www.instagram.com/reel/AAA/", "https://youtu.be/dQw4w9WgXcQ", "https://www.reddit.com/r/videos/comments/1/", "https://example.com/pin.it/")) {
            assertFalse(u, Shares.isShort(u))
        }
    }

    @Test
    fun oldSharesAreNotTakenAgain() {
        assertFalse(Shares.isReplay(restored = false, flags = Intent.FLAG_ACTIVITY_NEW_TASK))
        // Reopened from Recents after OnePlace was closed.
        assertTrue(Shares.isReplay(restored = false, flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        // Brought back after Android freed its memory.
        assertTrue(Shares.isReplay(restored = true, flags = 0))
    }
}
