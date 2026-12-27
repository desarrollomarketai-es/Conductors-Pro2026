package com.example.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = MarginalOrange,
    onPrimary = NightNavy,
    primaryContainer = Color(0xFF7C4A03),
    onPrimaryContainer = Color(0xFFFFE0B2),
    secondary = Slate700,
    onSecondary = Color.White,
    background = SurfaceDark,
    surface = CardBackgroundDark,
    onBackground = Color.White,
    onSurface = Color.White,
    error = UnprofitableRed,
    onError = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFFD97706),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE0B2),
    onPrimaryContainer = Color(0xFF7C2D12),
    secondary = Slate600,
    onSecondary = Color.White,
    background = Slate50,
    surface = Color.White,
    onBackground = Slate900,
    onSurface = Slate900,
    error = UnprofitableRed,
    onError = Color.White
)

@Composable
fun CalculadoraConductorTheme(
    darkTheme: Boolean = true, // Default to sleek driver dark theme for low eye strain
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val insetsController = WindowCompat.getInsetsController(window, view)
                insetsController.isAppearanceLightStatusBars = !darkTheme
                insetsController.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}

// HUB palette: navy foundation with amber primary actions.
