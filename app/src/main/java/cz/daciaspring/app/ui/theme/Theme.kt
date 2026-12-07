package cz.daciaspring.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Dacia khaki + electric lime EV palette
val DaciaKhakiDark = Color(0xFF1E2D24)
val DaciaKhaki = Color(0xFF334D3C)
val DaciaKhakiLight = Color(0xFF54735E)
val ElectricLime = Color(0xFF84CC16)
val ElectricLimeBright = Color(0xFFA3E635)
val ChargingGreen = Color(0xFF16A34A)
val ChargingGreenBright = Color(0xFF4ADE80)
val WarningAmber = Color(0xFFD97706)
val ErrorRed = Color(0xFFDC2626)

private val LightColorScheme = lightColorScheme(
    primary = DaciaKhaki,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCECE1),
    onPrimaryContainer = Color(0xFF112418),
    secondary = Color(0xFF4E6354),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD4E8D9),
    onSecondaryContainer = Color(0xFF122117),
    tertiary = Color(0xFF4D7C0F),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFECFCCB),
    onTertiaryContainer = Color(0xFF1A2E05),
    background = Color(0xFFF5F7F5),
    onBackground = Color(0xFF181D1A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF181D1A),
    surfaceVariant = Color(0xFFE7EDE8),
    onSurfaceVariant = Color(0xFF444F47),
    outline = Color(0xFFBAC5BD),
    error = ErrorRed,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

private val DarkColorScheme = darkColorScheme(
    primary = ElectricLimeBright,
    onPrimary = Color(0xFF132205),
    primaryContainer = Color(0xFF283E2F),
    onPrimaryContainer = Color(0xFFD9F99D),
    secondary = Color(0xFFA7C4B0),
    onSecondary = Color(0xFF15291C),
    secondaryContainer = Color(0xFF2B3E31),
    onSecondaryContainer = Color(0xFFD2E8D8),
    tertiary = Color(0xFF86EFAC),
    onTertiary = Color(0xFF052E16),
    tertiaryContainer = Color(0xFF14532D),
    onTertiaryContainer = Color(0xFFDCFCE7),
    background = Color(0xFF111613),
    onBackground = Color(0xFFE6ECE7),
    surface = Color(0xFF19211C),
    onSurface = Color(0xFFE6ECE7),
    surfaceVariant = Color(0xFF253129),
    onSurfaceVariant = Color(0xFFB5C4B9),
    outline = Color(0xFF4A5B4F),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

@Composable
fun SpringControlTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        content = content
    )
}
