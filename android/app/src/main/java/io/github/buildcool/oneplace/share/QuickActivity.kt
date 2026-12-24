package io.github.buildcool.oneplace.share

import android.Manifest
import android.content.ClipboardManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import io.github.buildcool.oneplace.Config
import io.github.buildcool.oneplace.Shares
import io.github.buildcool.oneplace.engine.Runner
import kotlinx.coroutines.launch

/**
 * "OnePlace · Video / · MP3 / · Thumbnail" in the share menu, and the "Download copied link" tile:
 * queue the link with the saved defaults and show a toast, without opening the app. Only a link that was
 * downloaded before asks first.
 */
class QuickActivity : ComponentActivity() {
    companion object {
        /** From the Quick Settings tile: download the copied link. */
        const val ACTION_COPIED = "io.github.buildcool.oneplace.COPIED"
    }

    private var pending: Pair<String, String>? = null
    private var waitingForClipboard = false

    private val storagePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val p = pending
        if (granted && p != null) go(p.first, p.second) else finish()
    }

    /** Which share entry was picked. */
    private val shareAction: String
        get() = when (intent.component?.className?.substringAfterLast('.')) {
            "QuickAudio" -> QuickDownload.AUDIO
            "QuickThumb" -> QuickDownload.THUMBNAIL
            else -> QuickDownload.VIDEO
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Python and yt-dlp start loading now; the download is about to need them.
        Runner.prepareSpare(applicationContext)
        if (intent.action == ACTION_COPIED) {
            // Android hands out the clipboard only once this window has focus (onWindowFocusChanged).
            waitingForClipboard = true
            window.decorView.postDelayed({ if (waitingForClipboard) finish() }, 3000)
            return
        }
        val url = Shares.textFrom(intent)?.let(Shares::firstUrl)
        if (url == null) {
            toast(Config.text(this, "noLink", "No link found in what you shared"))
            finish()
            return
        }
        start(url, shareAction)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || !waitingForClipboard) return
        waitingForClipboard = false
        val clip = runCatching { getSystemService(ClipboardManager::class.java)?.primaryClip }.getOrNull()
        val url = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.let(Shares::firstUrl)
        if (url == null) {
            toast(Config.text(this, "noCopied", "Copy a video link first, then tap the tile"))
            finish()
            return
        }
        start(url, QuickDownload.usualAction(url))
    }

    private fun start(url: String, action: String) {
        if (!QuickDownload.canSave(this)) {
            pending = url to action
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        go(url, action)
    }

    private fun go(url: String, action: String) {
        lifecycleScope.launch {
            val item = QuickDownload.prepare(url, action)
            val earlier = QuickDownload.earlier(applicationContext, item)
            if (earlier == null) add(item) else ask(item, earlier)
        }
    }

    private fun ask(item: QuickDownload.Item, earlier: QuickDownload.Earlier) {
        AlertDialog.Builder(this)
            .setTitle(QuickDownload.title(this, earlier))
            .setMessage(QuickDownload.question(this, earlier))
            .setPositiveButton(Config.text(this, "dupYes", "Download again")) { _, _ -> add(item) }
            .setNegativeButton(Config.text(this, "dupNo", "Don't download"), null)
            .setOnDismissListener { finish() }
            .show()
    }

    private fun add(item: QuickDownload.Item) {
        // Queue while this (invisible) activity is in front: Android only lets visible apps start user-initiated jobs.
        if (QuickDownload.enqueue(applicationContext, item) != null) toast(Config.text(this, "added", "Added to OnePlace"))
        finish()
    }

    private fun toast(text: String) = Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()
}
