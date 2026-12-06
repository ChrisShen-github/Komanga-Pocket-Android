package com.chrisshen.komangapocket.android

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal enum class PocketAppearance(val label: String) {
    System("跟随系统"),
    Light("浅色"),
    Dark("深色"),
}

internal enum class PocketReaderTurnGesture(val label: String) {
    Swipe("滑动"),
    Tap("点按"),
    Off("关闭"),
}

internal enum class PocketReaderTurnDirection {
    Following, Left, Right;

    fun advances(onRight: Boolean, defaultRight: Boolean): Boolean = when (this) {
        Following -> onRight == defaultRight
        Left -> !onRight
        Right -> onRight
    }
}

internal enum class PocketReaderBackground(val label: String) {
    Black("纯黑"),
    Dark("深灰"),
    Light("奶油白"),
}

@Composable
internal fun PocketAppearance.isDark(): Boolean = when (this) {
    PocketAppearance.System -> isSystemInDarkTheme()
    PocketAppearance.Light -> false
    PocketAppearance.Dark -> true
}

internal class PocketSettings(context: Context, storeName: String? = "pocket_appearance_and_reader") {
    private val store = storeName?.let { context.getSharedPreferences(it, Context.MODE_PRIVATE) }
    private val defaultReader = PocketReaderPreferences()
    var appearance by mutableStateOf(
        PocketAppearance.entries.firstOrNull { it.name == store?.getString("appearance", null) }
            ?: PocketAppearance.System,
    )
        private set
    var reader by mutableStateOf(
        PocketReaderPreferences(
            rightToLeft = store?.getBoolean("reader_direction_rtl", defaultReader.rightToLeft)
                ?: defaultReader.rightToLeft,
            fit = PocketReaderFit.entries.firstOrNull { it.name == store?.getString("reader_fit", null) }
                ?: defaultReader.fit,
            readAhead = store?.getInt("reader_read_ahead", defaultReader.readAhead)
                ?.takeIf { it in ReadAheadPages } ?: defaultReader.readAhead,
            mode = PocketReaderMode.entries.firstOrNull { it.name == store?.getString("reader_mode", null) }
                ?: defaultReader.mode,
            turnGesture = PocketReaderTurnGesture.entries.firstOrNull {
                it.name == store?.getString("reader_turn_gesture", null)
            } ?: defaultReader.turnGesture,
            swipeDirection = PocketReaderTurnDirection.entries.firstOrNull {
                it.name == store?.getString("reader_swipe_direction", null)
            } ?: defaultReader.swipeDirection,
            tapDirection = PocketReaderTurnDirection.entries.firstOrNull {
                it.name == store?.getString("reader_tap_direction", null)
            } ?: defaultReader.tapDirection,
            tapWidth = store?.getInt("reader_tap_width", defaultReader.tapWidth)
                ?.takeIf { it in EdgeTapWidths } ?: defaultReader.tapWidth,
            allowsZoom = store?.getBoolean("reader_zoom", defaultReader.allowsZoom) ?: defaultReader.allowsZoom,
            background = PocketReaderBackground.entries.firstOrNull {
                it.name == store?.getString("reader_background", null)
            } ?: defaultReader.background,
            brightness = store?.getFloat("reader_brightness", defaultReader.brightness)
                ?.takeIf { it in BrightnessRange } ?: defaultReader.brightness,
            progressRightToLeft = store?.getBoolean("reader_progress_rtl", defaultReader.progressRightToLeft)
                ?: defaultReader.progressRightToLeft,
        ),
    )
        private set
    // Read the paged mode saved by earlier versions.
    var epubPagedReading by mutableStateOf(store?.getBoolean("epub_page_curl", true) ?: true)
        private set

    fun updateEpubPagedReading(enabled: Boolean) {
        epubPagedReading = enabled
        store?.edit()?.putBoolean("epub_page_curl", enabled)?.apply()
    }

    fun updateAppearance(value: PocketAppearance) {
        appearance = value
        store?.edit()?.putString("appearance", value.name)?.apply()
    }

    fun updateReader(value: PocketReaderPreferences) {
        reader = value
        store?.edit()?.putBoolean("reader_direction_rtl", value.rightToLeft)
            ?.putString("reader_fit", value.fit.name)?.putInt("reader_read_ahead", value.readAhead)
            ?.putString("reader_mode", value.mode.name)
            ?.putString("reader_turn_gesture", value.turnGesture.name)
            ?.putString("reader_swipe_direction", value.swipeDirection.name)
            ?.putString("reader_tap_direction", value.tapDirection.name)
            ?.putInt("reader_tap_width", value.tapWidth)
            ?.putBoolean("reader_zoom", value.allowsZoom)
            ?.putString("reader_background", value.background.name)
            ?.putFloat("reader_brightness", value.brightness)
            ?.putBoolean("reader_progress_rtl", value.progressRightToLeft)?.apply()
    }

    fun previewReaderBrightness(value: Float) {
        reader = reader.copy(brightness = value.coerceIn(BrightnessRange.start, BrightnessRange.endInclusive))
    }

    fun saveReaderBrightness() {
        store?.edit()?.putFloat("reader_brightness", reader.brightness)?.apply()
    }

    companion object {
        val ReadAheadPages = listOf(0, 2, 4, 8, 12)
        val EdgeTapWidths = listOf(10, 15, 20, 27)
        val BrightnessRange = 0.35f..1f
    }
}
