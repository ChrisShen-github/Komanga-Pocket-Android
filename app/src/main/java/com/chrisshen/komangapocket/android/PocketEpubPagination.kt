package com.chrisshen.komangapocket.android

import kotlin.math.roundToInt

private val pageMargin = PocketMetrics.gutter.value
private val pageGap = pageMargin * 2

internal val pocketEpubPagedCss: String = """
    html {
        width: 100% !important;
        height: 100vh !important;
        margin: 0 !important;
        padding: 0 !important;
        overflow-x: auto !important;
        overflow-y: hidden !important;
        direction: ltr !important;
        writing-mode: horizontal-tb !important;
    }
    body {
        box-sizing: border-box !important;
        width: 100vw !important;
        height: 100vh !important;
        min-width: 0 !important;
        min-height: 0 !important;
        max-width: none !important;
        max-height: none !important;
        margin: 0 !important;
        border: 0 !important;
        padding: ${pageMargin}px !important;
        overflow: visible !important;
        direction: ltr !important;
        writing-mode: horizontal-tb !important;
        column-count: 1 !important;
        column-width: auto !important;
        column-gap: ${pageGap}px !important;
        column-fill: auto !important;
    }
    body:dir(rtl) > :not([dir]) { direction: rtl; }
    body img, body svg, body video {
        max-width: 100% !important;
        max-height: calc(100vh - ${pageGap}px) !important;
        object-fit: contain;
        break-inside: avoid;
    }
    body pre {
        max-width: 100%;
        white-space: pre-wrap;
        overflow-wrap: anywhere;
    }
""".trimIndent()

internal data class EpubPageLayout(val viewportWidth: Int, val scrollLimit: Int) {
    private val width = viewportWidth.coerceAtLeast(1)
    private val limit = scrollLimit.coerceAtLeast(0)

    // An extra pixel from CSS-to-device rounding should not produce a blank final page.
    val pageCount: Int
        get() {
            if (viewportWidth <= 0 || limit <= 1) return 1
            val last = (limit.toLong() - 1 + width - 1) / width
            return (last + 1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }

    fun xForPage(page: Int): Int {
        if (pageCount == 1) return 0
        val index = page.coerceIn(0, pageCount - 1)
        return if (index == pageCount - 1) limit else (index.toLong() * width).toInt()
    }

    fun pageAtX(x: Int): Int {
        if (pageCount == 1) return 0
        val position = x.coerceIn(0, limit)
        val before = (position / width).coerceAtMost(pageCount - 2)
        val after = before + 1
        // The last step can be shorter than a viewport.
        return if (position - xForPage(before) < xForPage(after) - position) before else after
    }

    fun xForProgress(progress: Double): Int {
        val fraction = progress.takeIf(Double::isFinite)?.coerceIn(0.0, 1.0) ?: 0.0
        return xForPage(pageAtX((fraction * limit).roundToInt()))
    }

    fun progressAtX(x: Int): Double =
        if (pageCount == 1) 0.0 else xForPage(pageAtX(x)).toDouble() / limit
}
