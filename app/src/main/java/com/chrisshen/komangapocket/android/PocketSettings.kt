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
        ),
    )
        private set

    fun updateAppearance(value: PocketAppearance) {
        appearance = value
        store?.edit()?.putString("appearance", value.name)?.apply()
    }

    fun updateReader(value: PocketReaderPreferences) {
        reader = value
        store?.edit()?.putBoolean("reader_direction_rtl", value.rightToLeft)
            ?.putString("reader_fit", value.fit.name)?.putInt("reader_read_ahead", value.readAhead)
            ?.putString("reader_mode", value.mode.name)?.apply()
    }

    companion object {
        val ReadAheadPages = listOf(0, 2, 4, 8, 12)
    }
}
