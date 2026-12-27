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
    // Text metrics and style only change when a comment enters a lane.
    private class LaneStyle {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        val outline = Paint()
        var width = 0f
        var baseline = 0f
    }
    private val lanes = arrayOfNulls<Cue>(TvDanmakuTimeline.MAX_LANES)
    private val styles = Array(lanes.size) { LaneStyle() }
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
                val style = styles[i]
                val paint = style.fill
                paint.textSize = minOf(unit * cue.size, line * 0.8f)
                paint.textScaleX = 1f
                paint.color = cue.color
                style.width = paint.measureText(cue.text)
                if (cue.type != DanmakuType.Rolling && style.width > width) {
                    paint.textScaleX = width / style.width
                    style.width = width.toFloat()
                }
                val top = if (cue.type == DanmakuType.Bottom) height - (count - i) * line else i * line
                style.baseline = top + (line - paint.ascent() - paint.descent()) / 2
                style.outline.set(paint)
                style.outline.color = if (cue.color and 0xffffff == 0) Color.WHITE else Color.BLACK
                style.outline.strokeJoin = Paint.Join.ROUND
                style.outline.strokeWidth = maxOf(1f, unit * 2)
                style.outline.style = Paint.Style.STROKE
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
            val style = styles[i]
            val x = if (rolling) {
                width - (width + style.width) * (now - cue.startMs) / cue.durationMs
            } else (width - style.width) / 2
            style.outline.alpha = opacity
            style.fill.alpha = opacity
            canvas.drawText(cue.text, x, style.baseline, style.outline)
            canvas.drawText(cue.text, x, style.baseline, style.fill)
        }
        // Paused, empty and finished timelines have no frame loop. A seek calls bind again.
        if (playing && wakeAt != Long.MAX_VALUE) {
            // Request the next display frame only while text is actually moving.
            if (scrolling) postOnAnimation(redraw)
            else postDelayed(redraw, ((wakeAt - now) / 2).coerceIn(30, 250))
        }
    }
}
