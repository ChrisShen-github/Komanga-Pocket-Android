package com.chrisshen.komangapocket.android

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

internal object PocketMotion {
    fun <T> layout() = tween<T>(280, easing = CubicBezierEasing(0.2f, 0f, 0.2f, 1f))
    fun <T> reveal() = tween<T>(220, easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f))
    fun <T> selection() = tween<T>(150, easing = CubicBezierEasing(0.2f, 0f, 0.2f, 1f))
    fun <T> press() = spring<T>(dampingRatio = 0.88f, stiffness = 685f)
}

@Composable
internal fun Modifier.pocketPress(
    interactions: MutableInteractionSource,
    scale: Float = 0.975f,
): Modifier {
    val pressed by interactions.collectIsPressedAsState()
    val visualScale by animateFloatAsState(
        if (pressed) scale else 1f,
        PocketMotion.press(),
        label = "Pocket press",
    )
    return graphicsLayer {
        scaleX = visualScale
        scaleY = visualScale
    }
}
