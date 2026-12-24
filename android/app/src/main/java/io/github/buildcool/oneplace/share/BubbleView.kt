package io.github.buildcool.oneplace.share

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import androidx.core.content.ContextCompat
import io.github.buildcool.oneplace.R

/** The round floating button: a ring shows the download's progress, a tick that it is done. */
@SuppressLint("ViewConstructor")
class BubbleView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * d
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    private val icon = ContextCompat.getDrawable(ctx, R.drawable.ic_stat_download)
    private val mark = Path()
    private var ticked = false
    private val untick = Runnable {
        ticked = false
        invalidate()
    }

    /** 0..1, or below 0 when nothing downloads. */
    var progress = -1f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    fun tick() {
        ticked = true
        removeCallbacks(untick)
        postDelayed(untick, 2000)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        fill.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            ContextCompat.getColor(context, R.color.brand), ContextCompat.getColor(context, R.color.brand_2), Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = width / 2f - 4 * d
        canvas.drawCircle(cx, cy, r, fill)
        if (progress >= 0) {
            val o = r - 3 * d
            edge.alpha = 80
            canvas.drawCircle(cx, cy, o, edge)
            edge.alpha = 255
            canvas.drawArc(cx - o, cy - o, cx + o, cy + o, -90f, 360f * progress.coerceIn(0.03f, 1f), false, edge)
        }
        if (ticked) {
            mark.reset()
            mark.moveTo(cx - 8 * d, cy)
            mark.lineTo(cx - 2 * d, cy + 6 * d)
            mark.lineTo(cx + 8 * d, cy - 6 * d)
            canvas.drawPath(mark, edge)
        } else {
            val s = (11 * d).toInt()
            icon?.setBounds(cx.toInt() - s, cy.toInt() - s, cx.toInt() + s, cy.toInt() + s)
            icon?.draw(canvas)
        }
    }
}
