package pe.kucho.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColorScheme = lightColorScheme(
    primary = KuchoIndigo,
    onPrimary = Color.White,
    secondary = OrangePrimary,
    onSecondary = Color.White,
    tertiary = KuchoGreen,
    error = KuchoRed,
    background = KuchoSurface,
    surface = Color.White,
    onSurface = KuchoTextDark,
    onSurfaceVariant = Color(0xFF475569),
    onBackground = KuchoTextDark,
    outline = KuchoBorder,
    surfaceVariant = Color(0xFFF1F5F9)
)

private val DarkColorScheme = darkColorScheme(
    primary = KuchoIndigo,
    onPrimary = Color.White,
    secondary = OrangePrimary,
    onSecondary = Color.White,
    tertiary = KuchoGreen,
    error = KuchoRed,
    background = Color(0xFF0F172A),
    surface = Color(0xFF1E293B),
    onSurface = Color(0xFFF8FAFC),
    onSurfaceVariant = Color(0xFFCBD5E1),
    onBackground = Color(0xFFF8FAFC),
    outline = Color(0xFF334155),
    surfaceVariant = Color(0xFF334155)
)

@Composable
fun KuchoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography(),
        content = content
    )
}
