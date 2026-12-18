package com.realme.livealerts.hyperos.engine

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.sin

/**
 * Lightweight 4-bar equalizer wave tuned for 90Hz HyperOS displays.
 * Automatically pauses when hidden or paused so idle CPU/GPU cost is zero.
 */
class AudioWaveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val rect = RectF()
    private val phaseOffsets = floatArrayOf(0.0f, 1.4f, 2.7f, 0.8f)
    private var phase = 0f
    private var isPlaying = false

    private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
        duration = 1100L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    fun setWaveColor(color: Int) {
        if (barPaint.color != color) {
            barPaint.color = color
            invalidate()
        }
    }

    fun setPlaying(playing: Boolean) {
        if (isPlaying == playing) return
        isPlaying = playing
        if (playing && visibility == VISIBLE && isAttachedToWindow) {
            if (!animator.isStarted) animator.start()
        } else {
            animator.cancel()
            invalidate()
        }
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isPlaying && isAttachedToWindow) {
            if (!animator.isStarted) animator.start()
        } else {
            animator.cancel()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isPlaying && visibility == VISIBLE && !animator.isStarted) {
            animator.start()
        }
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val barCount = 4
        val gap = w * 0.12f
        val totalGap = gap * (barCount - 1)
        val barWidth = ((w - totalGap) / barCount).coerceAtLeast(2f)
        val corner = barWidth * 0.5f

        for (i in 0 until barCount) {
            val amplitude = if (isPlaying) {
                0.28f + 0.72f * ((sin((phase + phaseOffsets[i]).toDouble()) + 1.0).toFloat() * 0.5f)
            } else {
                0.30f
            }
            val barH = (h * amplitude).coerceAtLeast(barWidth)
            val left = i * (barWidth + gap)
            val top = (h - barH) * 0.5f
            rect.set(left, top, left + barWidth, top + barH)
            canvas.drawRoundRect(rect, corner, corner, barPaint)
        }
    }
}
