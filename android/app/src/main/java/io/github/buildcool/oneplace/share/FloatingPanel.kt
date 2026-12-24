package io.github.buildcool.oneplace.share

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.content.ContextCompat
import io.github.buildcool.oneplace.Config
import io.github.buildcool.oneplace.R
import io.github.buildcool.oneplace.Shares
import io.github.buildcool.oneplace.engine.Runner
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * What the floating button opens, over the app in use: the copied link with Video, MP3 and Thumbnail, and the
 * question when it was downloaded before. Tapping outside or Back closes it.
 */
@SuppressLint("ViewConstructor")
class FloatingPanel(ctx: Context, private val onClosed: () -> Unit) : FrameLayout(ctx) {
    private val scope = MainScope()
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val ink = ContextCompat.getColor(ctx, R.color.bar_text)
    private val brand = ContextCompat.getColor(ctx, R.color.brand)
    private var hadFocus = false
    private var closed = false
    private var back: Any? = null

    private val card = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(18), dp(20), dp(20))
        background = rounded(ContextCompat.getColor(ctx, R.color.bar_bg), 24)
        isClickable = true
    }

    init {
        // Python and yt-dlp start loading now; the download is about to need them.
        Runner.prepareSpare(ctx.applicationContext)
        setOnClickListener { close() }
        addView(card, LayoutParams(minOf(dp(480), resources.displayMetrics.widthPixels - dp(24)), WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(12) })
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(key: String, fallback: String) = Config.text(context, key, fallback)

    // Android hands out the clipboard only to the window that has focus.
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus && !hadFocus) {
            hadFocus = true
            val clip = runCatching { context.getSystemService(ClipboardManager::class.java)?.primaryClip }.getOrNull()
            val url = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.let(Shares::firstUrl)
            if (url == null) showNoLink() else showLink(url)
        } else if (!hasWindowFocus && hadFocus) {
            close()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Android 13+ sends Back here instead of as a key.
        if (Build.VERSION.SDK_INT >= 33) {
            val cb = OnBackInvokedCallback { close() }
            findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
            back = cb
        }
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= 33) (back as? OnBackInvokedCallback)?.let { findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(it) }
        super.onDetachedFromWindow()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP) close()
        return true
    }

    fun close() {
        if (closed) return
        closed = true
        scope.cancel()
        runCatching { wm.removeView(this) }
        onClosed()
    }

    // ---------- what it shows ----------

    private fun showNoLink() = show(
        text("floatNoLink", "Copy a link first"),
        text("floatNoLinkHow", "In this app tap Share → Copy link, then tap the floating button again."),
        listOf(button(text("close", "Close"), false) { close() }),
    )

    private fun showLink(url: String) {
        val music = QuickDownload.usualAction(url) == QuickDownload.AUDIO
        val video = button(text("video", "Video"), !music) { choose(url, QuickDownload.VIDEO) }
        val audio = button("MP3", music) { choose(url, QuickDownload.AUDIO) }
        val thumb = button(text("thumbnail", "Thumbnail"), false) { choose(url, QuickDownload.THUMBNAIL) }
        show(text("floatTitle", "Download this link"), url.substringAfter("://"), if (music) listOf(audio, video, thumb) else listOf(video, audio, thumb), oneLine = true)
    }

    private fun choose(url: String, action: String) {
        if (!QuickDownload.canSave(context)) return finish(text("storage", "Open OnePlace and download something once, to allow saving files"))
        // One tap is enough, also while a short link is being followed.
        buttons().forEach { it.isEnabled = false; it.alpha = 0.5f }
        scope.launch {
            val item = QuickDownload.prepare(url, action)
            val earlier = QuickDownload.earlier(context, item)
            if (earlier == null) {
                add(item)
            } else {
                show(
                    QuickDownload.title(context, earlier),
                    QuickDownload.question(context, earlier),
                    listOf(button(text("dupYes", "Download again"), false) { add(item) }, button(text("dupNo", "Don't download"), true) { close() }),
                )
            }
        }
    }

    private fun add(item: QuickDownload.Item) {
        if (QuickDownload.enqueue(context, item) != null) finish(text("added", "Added to OnePlace")) else close()
    }

    private fun finish(message: String) {
        Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
        close()
    }

    // ---------- drawing ----------

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun label(value: String, size: Float, bold: Boolean = false, faded: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(ink)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        if (faded) alpha = 0.75f
    }

    private fun button(value: String, main: Boolean, run: () -> Unit) = label(value, 15f, bold = true).apply {
        gravity = Gravity.CENTER
        minHeight = dp(48)
        maxLines = 2
        setPadding(dp(8), dp(8), dp(8), dp(8))
        background = rounded(if (main) brand else (ink and 0xFFFFFF) or 0x1A000000, 16)
        if (main) setTextColor(Color.WHITE)
        isClickable = true
        isFocusable = true
        setOnClickListener { run() }
    }

    private fun buttons(): List<View> = (card.getChildAt(card.childCount - 1) as? LinearLayout)?.let { row -> List(row.childCount) { row.getChildAt(it) } } ?: emptyList()

    private fun show(title: String, body: String, actions: List<View>, oneLine: Boolean = false) {
        card.removeAllViews()
        card.addView(label(title, 18f, bold = true))
        card.addView(
            label(body, 14f, faded = true).apply {
                if (oneLine) {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) },
        )
        val row = LinearLayout(context)
        actions.forEachIndexed { i, b ->
            row.addView(b, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        card.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
    }
}
