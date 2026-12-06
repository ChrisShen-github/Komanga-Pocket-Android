package com.chrisshen.komangapocket.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import androidx.annotation.ColorInt
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import kotlin.math.roundToInt

internal class PocketEpubPageTurnView(context: Context) : View(context) {
    private val bounds = RectF()
    private val foregroundShape = Path()
    private val corners = FloatArray(8)
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val scrimPaint = Paint()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var current: Bitmap? = null
    private var target: Bitmap? = null
    private var forward = true
    private var changesSection = false
    private var paper = Color.TRANSPARENT
    private var progress = 0f

    init {
        visibility = INVISIBLE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    fun show(current: Bitmap, forward: Boolean, changesSection: Boolean, @ColorInt paper: Int) {
        this.current = current
        this.forward = forward
        this.changesSection = changesSection
        this.paper = paper
        visibility = VISIBLE
        invalidate()
    }

    fun showTarget(bitmap: Bitmap?) {
        target = bitmap
        invalidate()
    }

    fun frame(progress: Float) {
        this.progress = progress.coerceIn(0f, 1f)
        invalidate()
    }

    fun clear() {
        current = null
        target = null
        progress = 0f
        visibility = INVISIBLE
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        bounds.set(0f, 0f, width.toFloat(), height.toFloat())
    }

    override fun onDraw(canvas: Canvas) {
        val current = current ?: return
        val target = target
        val width = bounds.width()
        if (width <= 0f || bounds.height() <= 0f) return
        canvas.drawColor(paper)
        if (progress == 0f || (target == null && !changesSection)) {
            canvas.drawBitmap(current, null, bounds, imagePaint)
            return
        }
        if (progress == 1f) {
            target?.let { canvas.drawBitmap(it, null, bounds, imagePaint) }
            return
        }

        // Forward and backward follow the same stack of pages in opposite directions.
        val visibleFraction = if (forward) 1f - progress else progress
        val edge = width * visibleFraction
        val left = edge - width
        val underlyingPage = if (forward) target else current
        val topPage = if (forward) current else target

        canvas.withTranslation(edge * UnderlayTravel) {
            underlyingPage?.let { drawBitmap(it, null, bounds, imagePaint) }
        }
        scrimPaint.color = Color.argb((255 * UnderlayDim * visibleFraction).roundToInt(), 0, 0, 0)
        canvas.drawRect(bounds, scrimPaint)

        val radius = minOf(width * CornerWidth, bounds.height() / 4) * (-left / (width * CornerEntrance)).coerceAtMost(1f)
        shadowPaint.color = Color.argb((4 * visibleFraction).roundToInt(), 0, 0, 0)
        for (layer in ShadowLayers downTo 1) {
            val spread = width * ShadowWidth * layer / ShadowLayers
            canvas.drawRoundRect(left - spread, -spread, edge + spread, bounds.height() + spread,
                radius + spread, radius + spread, shadowPaint)
        }
        corners[2] = radius
        corners[3] = radius
        corners[4] = radius
        corners[5] = radius
        foregroundShape.rewind()
        foregroundShape.addRoundRect(bounds, corners, Path.Direction.CW)
        canvas.withTranslation(left) {
            withClip(foregroundShape) {
                if (topPage == null) drawColor(paper) else drawBitmap(topPage, null, bounds, imagePaint)
            }
        }
    }

    private companion object {
        const val UnderlayTravel = 0.16f
        const val UnderlayDim = 0.28f
        const val ShadowWidth = 0.04f
        const val ShadowLayers = 3
        const val CornerWidth = 0.13f
        const val CornerEntrance = 0.025f
    }
}
