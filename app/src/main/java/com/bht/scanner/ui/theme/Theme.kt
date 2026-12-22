package com.bht.scanner.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

val BhtTealPrimary = Color(0xFF00897B)
val BhtTealDark = Color(0xFF00695C)
val BhtTealDeep = Color(0xFF004D40)
val BhtMintAccent = Color(0xFF1DE9B6)
val BhtMintContainer = Color(0xFFD7F5F0)
val BhtBgLight = Color(0xFFF4F7F7)
val BhtSurfaceLight = Color(0xFFFFFFFF)
val BhtTextPrimaryLight = Color(0xFF102A2E)
val BhtTextSecondaryLight = Color(0xFF546E7A)

val BhtCoffeeAmber = Color(0xFFD97706)
val BhtCoffeeBrown = Color(0xFF6D4C41)
val BhtCoffeeCream = Color(0xFFFFF8E1)
val BhtCoffeeGold = Color(0xFFF59E0B)

val BhtBgDark = Color(0xFF0F1718)
val BhtSurfaceDark = Color(0xFF162224)
val BhtSurfaceVariantDark = Color(0xFF1E2D30)
val BhtTextPrimaryDark = Color(0xFFE6F2F0)
val BhtTextSecondaryDark = Color(0xFF9EB5B2)

private val LightColors = lightColorScheme(
    primary = BhtTealPrimary,
    onPrimary = Color.White,
    primaryContainer = BhtMintContainer,
    onPrimaryContainer = BhtTealDeep,
    secondary = BhtCoffeeAmber,
    onSecondary = Color.White,
    secondaryContainer = BhtCoffeeCream,
    onSecondaryContainer = BhtCoffeeBrown,
    background = BhtBgLight,
    onBackground = BhtTextPrimaryLight,
    surface = BhtSurfaceLight,
    onSurface = BhtTextPrimaryLight,
    surfaceVariant = Color(0xFFE8F0F0),
    onSurfaceVariant = BhtTextSecondaryLight,
    error = Color(0xFFD32F2F),
    onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF26A69A),
    onPrimary = Color(0xFF00251A),
    primaryContainer = Color(0xFF004D40),
    onPrimaryContainer = Color(0xFFA7FFEB),
    secondary = BhtCoffeeGold,
    onSecondary = Color(0xFF3E2723),
    secondaryContainer = Color(0xFF4E342E),
    onSecondaryContainer = Color(0xFFFFECB3),
    background = BhtBgDark,
    onBackground = BhtTextPrimaryDark,
    surface = BhtSurfaceDark,
    onSurface = BhtTextPrimaryDark,
    surfaceVariant = BhtSurfaceVariantDark,
    onSurfaceVariant = BhtTextSecondaryDark,
    error = Color(0xFFEF5350),
    onError = Color.Black
)

@Composable
fun BhtScannerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
