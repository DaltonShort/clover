package com.clover.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.clover.app.domain.ThemeMode

// Earthy & Botanical Palette
val SagePrimary = Color(0xFF5F7A61)
val SageContainer = Color(0xFFDCE6DC)
val TerracottaSecondary = Color(0xFFC66B4E)
val TerracottaContainer = Color(0xFFF6DFD6)
val HoneyTertiary = Color(0xFF9C8446)
val HoneyContainer = Color(0xFFF1E8CE)

val CreamBackground = Color(0xFFFAF6F0)
val SandSurface = Color(0xFFF2EAE0)
val PaperCard = Color(0xFFFFFCF7)
val ForestInk = Color(0xFF2B332C)
val WarmMutedInk = Color(0xFF665E55)
val OutlineLight = Color(0xFFDAD1C5)

// Dark Forest Botanical Palette
val DarkBackground = Color(0xFF161C17)
val DarkSurface = Color(0xFF202821)
val DarkCard = Color(0xFF283229)
val SageDark = Color(0xFF93B796)
val SageDarkContainer = Color(0xFF2F4231)
val TerracottaDark = Color(0xFFE38E71)
val TerracottaDarkContainer = Color(0xFF4F2B20)
val HoneyDark = Color(0xFFCDB978)
val HoneyDarkContainer = Color(0xFF433B22)
val CreamInk = Color(0xFFEFE9E0)
val MutedCreamInk = Color(0xFFAFA79B)
val OutlineDark = Color(0xFF3A463B)

private val LightColors = lightColorScheme(
    primary = SagePrimary,
    onPrimary = Color.White,
    primaryContainer = SageContainer,
    onPrimaryContainer = Color(0xFF1D2D1E),
    secondary = TerracottaSecondary,
    onSecondary = Color.White,
    secondaryContainer = TerracottaContainer,
    onSecondaryContainer = Color(0xFF421C10),
    tertiary = HoneyTertiary,
    onTertiary = Color.White,
    tertiaryContainer = HoneyContainer,
    onTertiaryContainer = Color(0xFF32290E),
    background = CreamBackground,
    onBackground = ForestInk,
    surface = PaperCard,
    onSurface = ForestInk,
    surfaceVariant = SandSurface,
    onSurfaceVariant = WarmMutedInk,
    outline = OutlineLight
)

private val DarkColors = darkColorScheme(
    primary = SageDark,
    onPrimary = Color(0xFF132215),
    primaryContainer = SageDarkContainer,
    onPrimaryContainer = Color(0xFFDCE6DC),
    secondary = TerracottaDark,
    onSecondary = Color(0xFF38150A),
    secondaryContainer = TerracottaDarkContainer,
    onSecondaryContainer = Color(0xFFF6DFD6),
    tertiary = HoneyDark,
    onTertiary = Color(0xFF2B230A),
    tertiaryContainer = HoneyDarkContainer,
    onTertiaryContainer = Color(0xFFF1E8CE),
    background = DarkBackground,
    onBackground = CreamInk,
    surface = DarkCard,
    onSurface = CreamInk,
    surfaceVariant = DarkSurface,
    onSurfaceVariant = MutedCreamInk,
    outline = OutlineDark
)

private val CloverTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 21.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        letterSpacing = 0.4.sp
    )
)

private val CloverShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun CloverTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }
    MaterialTheme(
        colorScheme = if (useDark) DarkColors else LightColors,
        typography = CloverTypography,
        shapes = CloverShapes,
        content = content
    )
}
