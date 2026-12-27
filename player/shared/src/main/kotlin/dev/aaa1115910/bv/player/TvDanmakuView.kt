package dev.aaa1115910.bv.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import dev.aaa1115910.bv.player.entity.DanmakuType
import dev.aaa1115910.bv.player.entity.TvDanmakuTimeline
import dev.aaa1115910.bv.player.entity.TvDanmakuTimeline.Cue

/** Draw only the visible TV lanes, using the video clock instead of an independent timer. */
class TvDanmakuView(context: Context, private val positionMs: () -> Long) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
    private val lanes = arrayOfNulls<Cue>(TvDanmakuTimeline.MAX_LANES)
    private val widths = FloatArray(lanes.size)
    private val redraw = Runnable { invalidate() }
    private var timeline: TvDanmakuTimeline? = null
    private var types = emptyList<DanmakuType>()
    private var scale = 1f
    private var opacity = 255
    private var playing = false
    private var previous = -1L
    private var next = 0

    fun bind(
        feed: TvDanmakuTimeline,
        enabled: List<DanmakuType>,
        textScale: Float,
        alpha: Float,
        running: Boolean,
        sampledPosition: Long
    ) {
        val newOpacity = (alpha * 255).toInt().coerceIn(0, 255)
        if (timeline !== feed || enabled != types || scale != textScale) {
            timeline = feed
            types = enabled.toList()
            scale = textScale
            previous = -1L
        } else if (playing == running && opacity == newOpacity) {
            // A backwards seek must restart a finished timeline with no pending callbacks.
            if (sampledPosition == previous ||
                (running && kotlin.math.abs(sampledPosition - previous) < 500)
            ) return
        }
        playing = running
        opacity = newOpacity
        removeCallbacks(redraw)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        previous = -1L
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(redraw)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        removeCallbacks(redraw)
        val feed = timeline ?: return
        if (width == 0 || height == 0 || opacity == 0 || types.isEmpty()) return
        val now = positionMs().coerceAtLeast(0)
        val unit = width / 1200f * scale.coerceIn(0.25f, 2f)
        val line = (unit * 46).coerceAtMost(height.toFloat())
        val count = (height / line).toInt().coerceIn(1, lanes.size)
        if (previous < 0 || now < previous || now - previous > 500) {
            lanes.fill(null)
            next = feed.firstVisibleIndex(now)
        }
        previous = now
        for (i in 0 until count) {
            val cue = lanes[i] ?: continue
            if (now - cue.startMs >= cue.durationMs) lanes[i] = null
        }
        while (next < feed.cues.size && feed.cues[next].startMs <= now) {
            val cue = feed.cues[next++]
            if (now - cue.startMs >= cue.durationMs) continue
            if (DanmakuType.All !in types && cue.type !in types) continue
            for (offset in 0 until count) {
                val i = if (cue.type == DanmakuType.Bottom) count - offset - 1 else offset
                if (lanes[i] != null) continue
                lanes[i] = cue
                paint.textSize = minOf(unit * cue.size, line * 0.8f)
                widths[i] = paint.measureText(cue.text)
                break
            }
        }

        var scrolling = false
        var wakeAt = feed.cues.getOrNull(next)?.startMs ?: Long.MAX_VALUE
        for (i in 0 until count) {
            val cue = lanes[i] ?: continue
            val rolling = cue.type == DanmakuType.Rolling
            scrolling = scrolling || rolling
            wakeAt = minOf(wakeAt, cue.startMs + cue.durationMs)
            paint.textSize = minOf(unit * cue.size, line * 0.8f)
            paint.textScaleX = if (rolling) 1f else minOf(1f, width / widths[i].coerceAtLeast(1f))
            val x = if (rolling) {
                width - (width + widths[i]) * (now - cue.startMs) / cue.durationMs
            } else (width - widths[i] * paint.textScaleX) / 2
            val top = if (cue.type == DanmakuType.Bottom) height - (count - i) * line else i * line
            val y = top + (line - paint.ascent() - paint.descent()) / 2
            paint.color = if (cue.color and 0xffffff == 0) Color.WHITE else Color.BLACK
            paint.alpha = opacity
            paint.strokeWidth = maxOf(1f, unit * 2)
            paint.style = Paint.Style.STROKE
            canvas.drawText(cue.text, x, y, paint)
            paint.color = cue.color
            paint.alpha = opacity
            paint.style = Paint.Style.FILL
            canvas.drawText(cue.text, x, y, paint)
            paint.textScaleX = 1f
        }
        // Paused, empty and finished timelines have no frame loop. A seek calls bind again.
        if (playing && wakeAt != Long.MAX_VALUE) {
            val delay = if (scrolling) 30L else ((wakeAt - now) / 2).coerceIn(30, 250)
            postDelayed(redraw, delay)
        }
    }
}
