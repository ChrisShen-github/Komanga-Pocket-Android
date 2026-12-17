package com.chrisshen.komangapocket.android

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFFA62954), onPrimary = Color.White,
    primaryContainer = Color(0xFFF7E4E8), onPrimaryContainer = Color(0xFFA62954),
    secondary = Color(0xFF625652), onSecondary = Color.White,
    secondaryContainer = Color(0xFFF1EAE0), onSecondaryContainer = Color(0xFF25201E),
    tertiary = Color(0xFF28594B), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDFEEE5), onTertiaryContainer = Color(0xFF28594B),
    background = Color(0xFFFAF7F0), onBackground = Color(0xFF25201E),
    surface = Color(0xFFFFFCF7), onSurface = Color(0xFF25201E),
    surfaceVariant = Color(0xFFF1EAE0), onSurfaceVariant = Color(0xFF625652),
    surfaceContainer = Color(0xFFFAF7F0), surfaceContainerHigh = Color(0xFFF1EAE0),
    outline = Color(0xFF87776D), outlineVariant = Color(0xFFDDD2C7),
    error = Color(0xFF9E2821), errorContainer = Color(0xFFF8DDD8),
    onErrorContainer = Color(0xFF9E2821),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFADC6), onPrimary = Color(0xFF291520),
    primaryContainer = Color(0xFF402A34), onPrimaryContainer = Color(0xFFFFADC6),
    secondary = Color(0xFFCBBDBF), onSecondary = Color(0xFF2B2429),
    secondaryContainer = Color(0xFF2B2429), onSecondaryContainer = Color(0xFFFAF1ED),
    tertiary = Color(0xFFB2DEC8), onTertiary = Color(0xFF203A31),
    tertiaryContainer = Color(0xFF203A31), onTertiaryContainer = Color(0xFFB2DEC8),
    background = Color(0xFF171517), onBackground = Color(0xFFFAF1ED),
    surface = Color(0xFF211D20), onSurface = Color(0xFFFAF1ED),
    surfaceVariant = Color(0xFF2B2429), onSurfaceVariant = Color(0xFFCBBDBF),
    surfaceContainer = Color(0xFF211D20), surfaceContainerHigh = Color(0xFF2B2429),
    outline = Color(0xFF9A858F), outlineVariant = Color(0xFF4B3D45),
    error = Color(0xFFFFB4A8), errorContainer = Color(0xFF422622),
    onErrorContainer = Color(0xFFFFB4A8),
)

private val PocketTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold,
        fontSize = 36.sp, lineHeight = 43.sp, letterSpacing = (-1.2).sp),
    headlineSmall = TextStyle(fontSize = 27.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
)

internal object PocketMetrics {
    val hairline = 1.dp
    val marker = 3.dp
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val gutter = 20.dp
    val lg = 24.dp
    val xl = 32.dp
    val touch = 48.dp
    val accountRow = 52.dp
    val accountGroupRadius = 28.dp
    val accountGroupSpacing = 30.dp
    val accountMax = 560.dp
    val lockIcon = 86.dp
    val historyCoverWidth = 46.dp
    val floatingNavWidth = 280.dp
    val floatingNavTabHeight = 54.dp
    val floatingNavIcon = 28.dp
    val floatingNavShadow = 5.dp
    val coverShelf = 106.dp
    val homeCover = 132.dp
    val detailCover = 148.dp
    val wideCover = 196.dp
    val sidebar = 224.dp
    val compactGrid = 350.dp
    val mediumGrid = 500.dp
    val mediumWindow = 600.dp
    val expandedWindow = 840.dp
    val homeMax = 820.dp
    val detailMax = 920.dp
    val libraryMax = 1200.dp
    val mastheadTracking = 2.8.sp
}

internal val ColorScheme.quietInk: Color
    get() = if (background.luminance() > 0.5f) Color(0xFF71645C) else Color(0xFFAE9FA5)

internal val ColorScheme.apricot: Color
    get() = if (background.luminance() > 0.5f) Color(0xFFF7E8DB) else Color(0xFF3B2D27)

internal val ColorScheme.lilac: Color
    get() = if (background.luminance() > 0.5f) Color(0xFFEDE8F3) else Color(0xFF322A3D)

internal val ColorScheme.settingsPaper: Color
    get() = if (background.luminance() > 0.5f) Color.White else surface

@Composable
internal fun PocketTheme(dark: Boolean = PocketAppearance.System.isDark(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = PocketTypography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(7.dp),
            medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(18.dp),
            extraLarge = RoundedCornerShape(24.dp),
        ),
        content = content,
    )
}
