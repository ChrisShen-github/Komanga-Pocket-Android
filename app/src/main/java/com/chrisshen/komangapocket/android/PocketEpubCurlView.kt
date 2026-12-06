package com.chrisshen.komangapocket.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import androidx.core.graphics.withSave
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

internal class PocketEpubCurlView(context: Context) : View(context) {
    private val pageBounds = RectF()
    private val visiblePage = Path()
    private val turnedPage = Path()
    private val shadow = Path()
    private val shadeMatrix = Matrix()
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val revealShadow = LinearGradient(0f, 0f, 1f, 0f,
        intArrayOf(Color.argb(92, 0, 0, 0), Color.argb(25, 0, 0, 0), Color.TRANSPARENT),
        floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
    private val foldLight = LinearGradient(0f, 0f, 1f, 0f,
        intArrayOf(Color.argb(23, 0, 0, 0), Color.argb(53, 255, 255, 255), Color.TRANSPARENT, Color.argb(81, 0, 0, 0)),
        floatArrayOf(0f, .23f, .58f, 1f), Shader.TileMode.CLAMP)

    private var frontPage: Bitmap? = null
    private var nextPage: Bitmap? = null
    private var turnsForward = true
    private var paper = Color.TRANSPARENT
    private var paperReverse = Color.TRANSPARENT
    private var position = 0f
    private var fingerY = 0f

    init {
        visibility = INVISIBLE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    fun show(front: Bitmap, back: Bitmap?, forward: Boolean, @ColorInt paperColor: Int) {
        frontPage = front
        nextPage = back
        turnsForward = forward
        paper = paperColor
        val lightPaper = ColorUtils.calculateLuminance(paperColor) > .35
        paperReverse = if (lightPaper) ColorUtils.blendARGB(paperColor, Color.BLACK, .06f)
            else ColorUtils.blendARGB(paperColor, Color.WHITE, .09f)
        visibility = VISIBLE
        invalidate()
    }

    fun frame(progress: Float, touchY: Float) {
        position = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
        fingerY = if (touchY.isFinite()) touchY else height * .5f
        invalidate()
    }

    fun clear() {
        frontPage = null
        nextPage = null
        position = 0f
        visibility = INVISIBLE
        invalidate()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        pageBounds.set(0f, 0f, width.toFloat(), height.toFloat())
    }

    override fun onDraw(canvas: Canvas) {
        val front = frontPage ?: return
        val pageWidth = pageBounds.width()
        val pageHeight = pageBounds.height()
        if (pageWidth <= 0f || pageHeight <= 0f) return
        paint.shader = null
        paint.color = paper
        canvas.drawRect(pageBounds, paint)
        if (position <= 0f) {
            drawPage(canvas, front)
            return
        }
        drawPage(canvas, nextPage)
        if (position >= 1f) return

        // Work in coordinates for a leftward turn, then mirror the geometry for rightward turns.
        val saved = canvas.save()
        if (!turnsForward) canvas.scale(-1f, 1f, pageBounds.centerX(), 0f)
        val lift = sin(position * PI).toFloat()
        val touch = (fingerY / pageHeight).coerceIn(0f, 1f)
        val tilt = (.5f - touch) * pageWidth * .56f * lift
        val seam = pageWidth * (1f - position)
        val top = seam - tilt * .5f
        val bottom = seam + tilt * .5f
        val curve = pageWidth * lift * .055f
        val upperX = top + tilt / 3f - curve * (1.3f - touch)
        val lowerX = bottom - tilt / 3f - curve * (.3f + touch)
        val upperY = pageHeight * .28f
        val lowerY = pageHeight * .74f
        val slope = tilt / pageHeight

        // The sheet follows a bowed hinge. The underside widens closest to the hand.
        val foldWidth = pageWidth * .28f * lift
        drawRevealShadow(canvas, pageHeight, top, bottom, upperX, upperY, lowerX, lowerY, slope,
            max(1f, foldWidth * .38f))

        visiblePage.rewind()
        visiblePage.moveTo(0f, 0f)
        visiblePage.lineTo(top, 0f)
        visiblePage.cubicTo(upperX, upperY, lowerX, lowerY, bottom, pageHeight)
        visiblePage.lineTo(0f, pageHeight)
        visiblePage.close()
        canvas.withClip(visiblePage) { drawPage(this, front, keepUpright = true) }

        val spreadTop = foldWidth * (1f - .53f * touch)
        val spreadBottom = foldWidth * (.47f + .53f * touch)
        val liftTop = pageHeight * lift * touch * .13f
        val liftBottom = pageHeight * lift * (1f - touch) * .13f
        turnedPage.rewind()
        turnedPage.moveTo(top, 0f)
        turnedPage.cubicTo(upperX, upperY, lowerX, lowerY, bottom, pageHeight)
        turnedPage.lineTo(bottom - spreadBottom * .55f, pageHeight - liftBottom)
        turnedPage.cubicTo(
            lowerX - spreadBottom, lowerY, upperX - spreadTop, upperY,
            top - spreadTop * .55f, liftTop,
        )
        turnedPage.close()
        paint.shader = null
        paint.color = paperReverse
        canvas.drawPath(turnedPage, paint)

        canvas.withClip(turnedPage) {
            translate(2f * top, 0f)
            skew(2f * slope, 0f)
            scale(-1f, 1f)
            imagePaint.alpha = 32
            drawPage(this, front, keepUpright = true)
            imagePaint.alpha = 255
        }

        shadeMatrix.setScale(max(1f, foldWidth), 1f)
        shadeMatrix.postSkew(slope, 0f)
        shadeMatrix.postTranslate(top - foldWidth, 0f)
        foldLight.setLocalMatrix(shadeMatrix)
        paint.color = Color.WHITE
        paint.shader = foldLight
        canvas.drawPath(turnedPage, paint)
        paint.shader = null
        canvas.restoreToCount(saved)
    }

    private fun drawPage(canvas: Canvas, bitmap: Bitmap?, keepUpright: Boolean = false) {
        if (bitmap == null || bitmap.isRecycled) return
        canvas.withSave {
            if (keepUpright && !turnsForward) scale(-1f, 1f, pageBounds.centerX(), 0f)
            drawBitmap(bitmap, null, pageBounds, imagePaint)
        }
    }

    private fun drawRevealShadow(
        canvas: Canvas,
        height: Float,
        top: Float,
        bottom: Float,
        upperX: Float,
        upperY: Float,
        lowerX: Float,
        lowerY: Float,
        slope: Float,
        width: Float,
    ) {
        shadow.rewind()
        shadow.moveTo(top, 0f)
        shadow.cubicTo(upperX, upperY, lowerX, lowerY, bottom, height)
        shadow.lineTo(bottom + width, height)
        shadow.cubicTo(lowerX + width, lowerY, upperX + width, upperY, top + width, 0f)
        shadow.close()
        shadeMatrix.setScale(width, 1f)
        shadeMatrix.postSkew(slope, 0f)
        shadeMatrix.postTranslate(top, 0f)
        revealShadow.setLocalMatrix(shadeMatrix)
        paint.color = Color.WHITE
        paint.shader = revealShadow
        canvas.drawPath(shadow, paint)
    }
}
