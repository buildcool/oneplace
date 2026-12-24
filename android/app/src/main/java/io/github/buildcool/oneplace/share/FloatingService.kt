package io.github.buildcool.oneplace.share

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.buildcool.oneplace.Config
import io.github.buildcool.oneplace.queue.Job
import io.github.buildcool.oneplace.queue.JobStore
import io.github.buildcool.oneplace.queue.Notifier
import io.github.buildcool.oneplace.queue.Queue
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The floating download button over other apps. Copy a link, tap the button, pick Video or MP3.
 *
 * Everything is drawn in overlay windows and no activity ever opens, so the app underneath stays in front:
 * an app lock on it (Instagram, WhatsApp…) has no reason to ask again. The button itself never takes focus;
 * its panel does, because Android lets only the focused window read the clipboard.
 */
class FloatingService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var bubble: BubbleView? = null
    private lateinit var place: WindowManager.LayoutParams
    private var closeTarget: TextView? = null
    private var panel: FloatingPanel? = null
    private var glide: ValueAnimator? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val off = PendingIntent.getService(this, 0, Intent(this, FloatingService::class.java).setAction(ACTION_OFF), PendingIntent.FLAG_IMMUTABLE)
            val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            ServiceCompat.startForeground(this, Notifier.FLOATING_ID, Notifier.floating(this, off), type)
        } catch (e: Exception) {
            // Restarted by Android when it may not be: it comes back the next time OnePlace is opened.
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_OFF) {
            turnOff()
            return START_NOT_STICKY
        }
        if (!wanted(this) || !allowed(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        show()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (instance === this) instance = null
        Queue.watcher = null
        main.removeCallbacksAndMessages(null)
        glide?.cancel()
        panel?.close()
        showCloseTarget(false)
        bubble?.let { runCatching { wm.removeView(it) } }
        bubble = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Turned sideways: back to its edge, once the new size is known.
        main.post { if (bubble != null) restPosition(animate = false) }
    }

    private fun turnOff() {
        save(this, false)
        Toast.makeText(applicationContext, Config.text(this, "floatGone", "Floating button off. Turn it on again in OnePlace → More."), Toast.LENGTH_LONG).show()
        stopSelf()
    }

    // ---------- the button ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** The part of the screen windows are placed in (without the system bars). */
    private fun area(): Rect = if (Build.VERSION.SDK_INT >= 30) {
        val m = wm.currentWindowMetrics
        val i = m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        Rect(0, 0, m.bounds.width() - i.left - i.right, m.bounds.height() - i.top - i.bottom)
    } else {
        Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels - dp(24))
    }

    private fun overlay(width: Int, height: Int, flags: Int) = WindowManager.LayoutParams(
        width,
        height,
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
        flags or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
    )

    private fun show() {
        if (bubble != null) return update()
        val v = BubbleView(this)
        v.contentDescription = Config.text(this, "floatTitle", "Download this link")
        place = overlay(dp(SIZE), dp(SIZE), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply { gravity = Gravity.TOP or Gravity.LEFT }
        restPosition(animate = false)
        v.setOnTouchListener(Drag())
        v.setOnClickListener { openPanel() }
        try {
            wm.addView(v, place)
        } catch (e: Exception) {
            // The permission was taken back a moment ago.
            stopSelf()
            return
        }
        bubble = v
        Queue.watcher = { job -> main.post { progress(job) } }
        progress(null)
        update()
    }

    /** Hidden while OnePlace itself is in front, and while its panel is open. */
    private fun update() {
        bubble?.visibility = if (inFront || panel != null) View.GONE else View.VISIBLE
        if (inFront) panel?.close()
    }

    private fun move(x: Int, y: Int) {
        place.x = x
        place.y = y
        bubble?.let { runCatching { wm.updateViewLayout(it, place) } }
    }

    /** To the edge and height it was left at. */
    private fun restPosition(animate: Boolean) {
        val a = area()
        val p = prefs(this)
        val x = if (p.getBoolean(KEY_RIGHT, true)) a.width() - dp(SIZE) else 0
        val y = (p.getFloat(KEY_Y, 0.4f) * a.height()).toInt().coerceIn(0, (a.height() - dp(SIZE)).coerceAtLeast(0))
        glide?.cancel()
        if (!animate) return move(x, y)
        val (fromX, fromY) = place.x to place.y
        glide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 180
            addUpdateListener {
                val f = it.animatedValue as Float
                move((fromX + (x - fromX) * f).toInt(), (fromY + (y - fromY) * f).toInt())
            }
            start()
        }
    }

    /** The ring follows the downloads that run; a tick when one is done. */
    private fun progress(changed: Job?) {
        val b = bubble ?: return
        val active = JobStore.active()
        val known = active.filter { it.status == "running" && it.progress >= 0 }
        b.progress = if (active.isEmpty()) -1f else if (known.isEmpty()) 0f else known.map { it.progress }.average().toFloat() / 100f
        if (changed?.status == "done" && changed.finishedAt.let { it != null && System.currentTimeMillis() - it < 3000 }) b.tick()
    }

    private inner class Drag : View.OnTouchListener {
        private val slop = ViewConfiguration.get(this@FloatingService).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    glide?.cancel()
                    downX = e.rawX
                    downY = e.rawY
                    startX = place.x
                    startY = place.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && hypot(dx, dy) > slop) {
                        dragging = true
                        showCloseTarget(true)
                    }
                    if (dragging) {
                        move(startX + dx.toInt(), startY + dy.toInt())
                        closeTarget?.let { t -> (if (overTarget(v)) 1.25f else 1f).let { s -> t.scaleX = s; t.scaleY = s } }
                    }
                }
                MotionEvent.ACTION_UP -> when {
                    !dragging -> v.performClick()
                    overTarget(v) -> turnOff()
                    else -> drop()
                }
                MotionEvent.ACTION_CANCEL -> if (dragging) drop()
            }
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) showCloseTarget(false)
            return true
        }

        private fun drop() {
            val a = area()
            prefs(this@FloatingService).edit()
                .putBoolean(KEY_RIGHT, place.x + dp(SIZE) / 2 > a.width() / 2)
                .putFloat(KEY_Y, if (a.height() > 0) place.y.toFloat() / a.height() else 0.4f)
                .apply()
            restPosition(animate = true)
        }

        private fun overTarget(v: View): Boolean {
            val t = closeTarget?.takeIf { it.width > 0 } ?: return false
            val p = IntArray(2).also(v::getLocationOnScreen)
            val q = IntArray(2).also(t::getLocationOnScreen)
            val near = dp(56)
            return abs(p[0] + v.width / 2 - q[0] - t.width / 2) < near && abs(p[1] + v.height / 2 - q[1] - t.height / 2) < near
        }
    }

    /** ✕ at the bottom while the button is dragged: drop it there to turn it off. */
    private fun showCloseTarget(on: Boolean) {
        if (!on) {
            closeTarget?.let { runCatching { wm.removeView(it) } }
            closeTarget = null
            return
        }
        if (closeTarget != null) return
        val t = TextView(this).apply {
            text = "✕"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xD9DC2626.toInt())
            }
        }
        val at = overlay(dp(56), dp(56), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(48)
        }
        if (runCatching { wm.addView(t, at) }.isSuccess) closeTarget = t
    }

    // ---------- its panel ----------

    private fun openPanel() {
        if (panel != null) return
        val p = FloatingPanel(this) {
            panel = null
            update()
        }
        // Focusable, unlike the button: that is what lets it read the copied link.
        val at = overlay(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            .apply { dimAmount = 0.4f }
        if (runCatching { wm.addView(p, at) }.isFailure) return
        panel = p
        update()
    }

    companion object {
        private const val ACTION_OFF = "io.github.buildcool.oneplace.FLOATING_OFF"
        private const val KEY_ON = "floating"
        private const val KEY_RIGHT = "floatingRight"
        private const val KEY_Y = "floatingY"
        private const val SIZE = 56

        @SuppressLint("StaticFieldLeak")
        private var instance: FloatingService? = null
        private var inFront = false

        private fun prefs(ctx: Context) = ctx.getSharedPreferences("floating", Context.MODE_PRIVATE)

        private fun save(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(KEY_ON, on).apply()

        /** Turned on by the user (it also needs [allowed]). */
        fun wanted(ctx: Context) = prefs(ctx).getBoolean(KEY_ON, false)

        /** "Display over other apps" in the phone's settings. */
        fun allowed(ctx: Context) = Settings.canDrawOverlays(ctx)

        fun set(ctx: Context, on: Boolean) {
            save(ctx, on)
            if (on) sync(ctx) else ctx.stopService(Intent(ctx, FloatingService::class.java))
        }

        /** Show it when it is turned on, allowed and not there yet. */
        fun sync(ctx: Context) {
            if (instance != null || !wanted(ctx) || !allowed(ctx)) return
            // Android may refuse this from the background; opening OnePlace tries again.
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, FloatingService::class.java)) }
        }

        /** OnePlace itself came to the front, or left it. */
        fun appInFront(value: Boolean) {
            inFront = value
            instance?.update()
        }
    }
}

/** The phone restarted or OnePlace was updated: the floating button comes back when it is turned on. */
class FloatingStarter : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) FloatingService.sync(ctx.applicationContext)
    }
}
