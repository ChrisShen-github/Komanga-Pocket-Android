package com.chrisshen.komangapocket.android

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.core.graphics.createBitmap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal data class PocketEpubCurlPosition(val page: Int, val pageCount: Int)

// Created by the reader. Taps and accessibility clicks are handled by the content.
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class PocketEpubCurlHost(
    context: Context,
    val content: View,
    private val paperColor: Int,
    private val position: () -> PocketEpubCurlPosition?,
    private val previewPage: (Int) -> Unit,
    private val afterDrawReady: (() -> Unit) -> Unit,
    private val commitPage: (Int) -> Unit,
    private val canChangeSection: (Int) -> Boolean,
    private val changeSection: (Int) -> Unit,
) : FrameLayout(context) {
    private val curl = PocketEpubCurlView(context)
    private val gesture = ViewConfiguration.get(context)
    private var turn: Turn? = null
    private var animator: ValueAnimator? = null
    private var frontBuffer: Bitmap? = null
    private var backBuffer: Bitmap? = null
    private var velocity: VelocityTracker? = null
    private var pointer = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var decidedGesture = false
    private var released = false

    init {
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(curl, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        curl.visibility = INVISIBLE
    }

    fun turn(direction: Int) {
        val started = beginTurn(direction, height * 0.75f) ?: return
        settle(started, accepted = true)
    }

    fun release() {
        released = true
        clearTurn()
        endGesture()
        frontBuffer = null
        backBuffer = null
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            endGesture()
            if (!released && turn == null && position() != null) {
                pointer = event.getPointerId(0)
                downX = event.x
                downY = event.y
                velocity = VelocityTracker.obtain()
            }
        }
        velocity?.addMovement(event)
        val handled = super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) endGesture()
        return handled
    }

    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        if (disallowIntercept && pointer != MotionEvent.INVALID_POINTER_ID && !decidedGesture) return
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (turn != null) return true
        if (event.actionMasked != MotionEvent.ACTION_MOVE || decidedGesture) return false
        val index = event.findPointerIndex(pointer)
        if (index < 0 || event.pointerCount != 1) return false
        val dx = event.getX(index) - downX
        val dy = event.getY(index) - downY
        if (maxOf(abs(dx), abs(dy)) <= gesture.scaledTouchSlop) return false
        decidedGesture = true
        if (abs(dx) <= abs(dy)) return false
        val started = beginTurn(if (dx < 0) 1 else -1, event.getY(index)) ?: return false
        parent?.requestDisallowInterceptTouchEvent(true)
        updateTurn(started, event, index)
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val active = turn ?: return super.onTouchEvent(event)
        if (animator != null || active.finishing) return true
        val index = event.findPointerIndex(pointer)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (index >= 0) updateTurn(active, event, index)
            MotionEvent.ACTION_UP -> {
                if (index >= 0) updateTurn(active, event, index)
                val xVelocity = velocity?.let {
                    it.computeCurrentVelocity(1000, gesture.scaledMaximumFlingVelocity.toFloat())
                    it.getXVelocity(pointer)
                } ?: 0f
                val forwardSpeed = -active.direction * xVelocity
                val fastSwipe = active.progress >= 0.06f &&
                    forwardSpeed >= maxOf(gesture.scaledMinimumFlingVelocity * 2f, width * 0.65f)
                settle(active, accepted = active.progress >= 0.36f || fastSwipe)
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> settle(active, accepted = false)
        }
        return true
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        if (width != oldWidth || height != oldHeight) {
            clearTurn()
            endGesture()
        }
        super.onSizeChanged(width, height, oldWidth, oldHeight)
    }

    override fun onDetachedFromWindow() {
        clearTurn()
        endGesture()
        super.onDetachedFromWindow()
    }

    private fun beginTurn(direction: Int, y: Float): Turn? {
        if (released || turn != null || (direction != -1 && direction != 1) || width <= 0 || height <= 0) return null
        val current = position() ?: return null
        if (current.page !in 0 until current.pageCount) return null
        val target = (current.page + direction).takeIf { it in 0 until current.pageCount }
        if (target == null && !canChangeSection(direction)) return null

        frontBuffer = capture(frontBuffer)
        val active = Turn(current.page, target, direction, y.coerceIn(0f, height.toFloat()), frontBuffer != null)
        turn = active
        frontBuffer?.let { front ->
            curl.show(front, null, direction > 0, paperColor)
            curl.visibility = VISIBLE
            render(active)
        }
        if (target != null && active.hasSnapshot) {
            post {
                // Let the intercepted WebView receive ACTION_CANCEL before moving its page.
                if (turn === active && !active.finishing) {
                    previewPage(target)
                    afterFrame(active) {
                        if (!active.finishing) {
                            backBuffer = capture(backBuffer)
                            frontBuffer?.let { curl.show(it, backBuffer, direction > 0, paperColor) }
                            render(active)
                        }
                    }
                }
            }
        }
        return active
    }

    private fun updateTurn(active: Turn, event: MotionEvent, index: Int) {
        active.progress = ((downX - event.getX(index)) * active.direction / width).coerceIn(0f, 1f)
        active.touchY = event.getY(index).coerceIn(0f, height.toFloat())
        render(active)
    }

    private fun render(active: Turn) {
        if (active.hasSnapshot) curl.frame(active.progress, active.touchY)
    }

    private fun settle(active: Turn, accepted: Boolean) {
        if (turn !== active || animator != null || active.finishing) return
        val goal = if (accepted) 1f else 0f
        if (!active.hasSnapshot || abs(goal - active.progress) < 0.01f) {
            finish(active, accepted)
            return
        }
        val animation = ValueAnimator.ofFloat(active.progress, goal).also { animation ->
            animation.duration = (120 + (200 * abs(goal - active.progress)).roundToInt()).toLong()
            animation.interpolator = DecelerateInterpolator(1.4f)
            animation.addUpdateListener {
                active.progress = it.animatedValue as Float
                render(active)
            }
            animation.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    animator = null
                    finish(active, accepted)
                }
            })
        }
        animator = animation
        animation.start()
    }

    private fun finish(active: Turn, accepted: Boolean) {
        if (turn !== active || active.finishing) return
        active.finishing = true
        val target = active.target
        if (target == null) {
            clearTurn()
            if (accepted) changeSection(active.direction)
            return
        }
        if (!accepted && !active.hasSnapshot) {
            clearTurn()
            return
        }
        previewPage(if (accepted) target else active.start)
        afterFrame(active) {
            clearTurn()
            if (accepted) commitPage(target)
        }
    }

    private fun afterFrame(active: Turn, action: () -> Unit) {
        var delivered = false
        val deliver = Runnable {
            if (!delivered && turn === active && !released) {
                delivered = true
                action()
            }
        }
        postDelayed(deliver, VisualFrameTimeoutMillis)
        afterDrawReady { postOnAnimation(deliver) }
    }

    private fun capture(reuse: Bitmap?): Bitmap? {
        val width = content.width
        val height = content.height
        if (width <= 0 || height <= 0) return null
        val scale = minOf(1.0, sqrt(MaxSnapshotPixels / (width.toDouble() * height)))
        val bitmapWidth = (width * scale).roundToInt().coerceAtLeast(1)
        val bitmapHeight = (height * scale).roundToInt().coerceAtLeast(1)
        return try {
            val image = reuse?.takeIf { it.width == bitmapWidth && it.height == bitmapHeight }
                ?: createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
            image.eraseColor(paperColor)
            val canvas = Canvas(image)
            canvas.scale(bitmapWidth.toFloat() / width, bitmapHeight.toFloat() / height)
            canvas.translate(-content.scrollX.toFloat(), -content.scrollY.toFloat())
            content.draw(canvas)
            image
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun endGesture() {
        velocity?.recycle()
        velocity = null
        pointer = MotionEvent.INVALID_POINTER_ID
        decidedGesture = false
    }

    private fun clearTurn() {
        turn = null
        animator?.removeAllListeners()
        animator?.cancel()
        animator = null
        curl.clear()
        curl.visibility = INVISIBLE
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    private class Turn(
        val start: Int,
        val target: Int?,
        val direction: Int,
        var touchY: Float,
        val hasSnapshot: Boolean,
        var progress: Float = 0f,
        var finishing: Boolean = false,
    )

    private companion object {
        const val MaxSnapshotPixels = 1_400_000
        const val VisualFrameTimeoutMillis = 220L
    }
}
