package io.github.buildcool.oneplace.share

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateUtils
import androidx.core.content.ContextCompat
import io.github.buildcool.oneplace.Config
import io.github.buildcool.oneplace.Shares
import io.github.buildcool.oneplace.engine.Net
import io.github.buildcool.oneplace.queue.Job
import io.github.buildcool.oneplace.queue.JobStore
import io.github.buildcool.oneplace.queue.Queue
import io.github.buildcool.oneplace.storage.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** Downloads started without the app's screen, with the saved defaults: 1-tap shares, the tile and the floating button. */
object QuickDownload {
    const val VIDEO = "video"
    const val AUDIO = "audio"
    const val THUMBNAIL = "thumbnail"

    /** Like isMusic() in src/core/settings.ts: these links download as audio. */
    private val MUSIC_SITES = setOf("ytmusic", "soundcloud", "jiosaavn", "bandcamp", "mixcloud", "audiomack")

    private val lookups = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** A link ready to download. [target] is where a short link leads (null when it is not one, or did not say in time). */
    class Item(val url: String, val action: String, val target: String?)

    /** The download of the same link that is on the phone or still running. */
    class Earlier(val active: Boolean, val at: Long)

    fun usualAction(url: String) = if (Shares.siteOf(url) in MUSIC_SITES) AUDIO else VIDEO

    /** Android 7–9 need the storage permission to save into Movies/Music/Pictures. */
    fun canSave(ctx: Context) = Build.VERSION.SDK_INT >= 29 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** Short links are followed first (at most 3 s), because each share of the same video can make a new one. */
    suspend fun prepare(url: String, action: String): Item {
        if (!Shares.isShort(url)) return Item(url, action, null)
        val lookup = lookups.async { runCatching { Net.resolve(url) }.getOrNull() }
        return Item(url, action, withTimeoutOrNull(3_000) { lookup.await() }?.takeIf { it != url })
    }

    suspend fun earlier(ctx: Context, item: Item): Earlier? = withContext(Dispatchers.IO) {
        JobStore.init(ctx)
        val same = JobStore.same(item.target ?: item.url, item.action)
        same.firstOrNull { it.active }?.let { return@withContext Earlier(true, it.createdAt) }
        same.firstOrNull { j -> j.status == "done" && j.files.any { Files.exists(ctx, it.uri) != false } }
            ?.let { Earlier(false, it.finishedAt ?: it.createdAt) }
    }

    fun title(ctx: Context, e: Earlier): String =
        if (e.active) Config.text(ctx, "dupActive", "This is already downloading") else Config.text(ctx, "dupTitle", "You already downloaded this")

    fun question(ctx: Context, e: Earlier): String {
        if (e.active) return Config.text(ctx, "dupActiveAsk", "Do you want to download it a second time?")
        val time = DateUtils.formatDateTime(ctx, e.at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME)
        return Config.text(ctx, "dupAt", "Downloaded on {time}. Do you still want to download it again?").replace("{time}", time)
    }

    /** Null when this kind of download is not set up. */
    fun enqueue(ctx: Context, item: Item): Job? {
        val q = Config.quick(ctx, item.action) ?: return null
        val request = JSONObject()
            .put("url", item.url)
            .put("site", Shares.siteOf(item.target ?: item.url))
            .put("title", item.url)
            .put("titleFromFile", true)
            .put("mode", q.mode)
            .put("engine", q.main.engine)
            .put("args", JSONArray(q.main.args))
            .put("dest", q.main.dest)
        item.target?.let { request.put("link", it) }
        q.fallback?.let { request.put("fallback", it.toJson()) }
        return Queue.enqueue(ctx.applicationContext, request)
    }
}
