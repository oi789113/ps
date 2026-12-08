package com.purestream.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val CoralPrimaryDark = Color(0xFFFF6B6B)
private val CoralContainerDark = Color(0xFF5C191B)
private val OnCoralContainerDark = Color(0xFFFFDAD9)

private val CoralPrimaryLight = Color(0xFFC62828)
private val CoralContainerLight = Color(0xFFFFDAD8)
private val OnCoralContainerLight = Color(0xFF410006)

private val DarkColors = darkColorScheme(
    primary = CoralPrimaryDark,
    onPrimary = Color(0xFF3B0004),
    primaryContainer = CoralContainerDark,
    onPrimaryContainer = OnCoralContainerDark,
    secondary = Color(0xFFE7BDBB),
    secondaryContainer = Color(0xFF3A2D2D),
    background = Color(0xFF111318),
    surface = Color(0xFF181B22),
    surfaceVariant = Color(0xFF252934)
)

private val LightColors = lightColorScheme(
    primary = CoralPrimaryLight,
    onPrimary = Color.White,
    primaryContainer = CoralContainerLight,
    onPrimaryContainer = OnCoralContainerLight,
    secondary = Color(0xFF775655),
    secondaryContainer = Color(0xFFFFDAD8),
    background = Color(0xFFF9F9FC),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFECEEF4)
)

@Composable
fun PureStreamTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
