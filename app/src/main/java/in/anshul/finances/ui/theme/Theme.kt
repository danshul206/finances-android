package `in`.anshul.finances.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.anshul.finances.R

val GoogleSans = FontFamily(
    Font(R.font.google_sans_regular, FontWeight.Normal),
    Font(R.font.google_sans_medium, FontWeight.Medium),
    Font(R.font.google_sans_semibold, FontWeight.SemiBold),
    Font(R.font.google_sans_bold, FontWeight.Bold),
)

private val base = Typography()

private fun TextStyle.gs(weight: FontWeight? = null, tracking: Float? = null) =
    copy(fontFamily = GoogleSans, fontWeight = weight ?: fontWeight, letterSpacing = tracking?.sp ?: letterSpacing)

val AppTypography = Typography(
    displayLarge = base.displayLarge.gs(FontWeight.Normal, -0.5f),
    displayMedium = base.displayMedium.gs(FontWeight.Normal, -0.25f),
    displaySmall = base.displaySmall.gs(FontWeight.Normal, 0f),
    headlineLarge = base.headlineLarge.gs(FontWeight.Normal),
    headlineMedium = base.headlineMedium.gs(FontWeight.Normal),
    headlineSmall = base.headlineSmall.gs(FontWeight.Normal),
    titleLarge = base.titleLarge.gs(FontWeight.Normal),
    titleMedium = base.titleMedium.gs(FontWeight.Medium, 0.1f),
    titleSmall = base.titleSmall.gs(FontWeight.Medium, 0.1f),
    bodyLarge = base.bodyLarge.gs(FontWeight.Normal, 0.1f),
    bodyMedium = base.bodyMedium.gs(FontWeight.Normal, 0.1f),
    bodySmall = base.bodySmall.gs(FontWeight.Normal, 0.2f),
    labelLarge = base.labelLarge.gs(FontWeight.Medium, 0.1f),
    labelMedium = base.labelMedium.gs(FontWeight.Medium, 0.3f),
    labelSmall = base.labelSmall.gs(FontWeight.Medium, 0.4f),
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

// Google Material 3 baseline (blue), used when wallpaper colours are off or not available.
private val Light = lightColorScheme(
    primary = Color(0xFF0B57D0), onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E3FD), onPrimaryContainer = Color(0xFF041E49),
    secondary = Color(0xFF00639B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFC2E7FF), onSecondaryContainer = Color(0xFF001D35),
    tertiary = Color(0xFF146C2E), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFC4EED0), onTertiaryContainer = Color(0xFF072711),
    error = Color(0xFFB3261E), onError = Color.White,
    errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFF8FAFD), onBackground = Color(0xFF1F1F1F),
    surface = Color(0xFFF8FAFD), onSurface = Color(0xFF1F1F1F),
    surfaceVariant = Color(0xFFE1E3E1), onSurfaceVariant = Color(0xFF444746),
    outline = Color(0xFF747775), outlineVariant = Color(0xFFC4C7C5),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF8FAFD),
    surfaceContainer = Color(0xFFF0F4F9), surfaceContainerHigh = Color(0xFFE9EEF6),
    surfaceContainerHighest = Color(0xFFDDE3EA), inverseSurface = Color(0xFF303030),
    inverseOnSurface = Color(0xFFF2F2F2), inversePrimary = Color(0xFFA8C7FA),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA8C7FA), onPrimary = Color(0xFF062E6F),
    primaryContainer = Color(0xFF0842A0), onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFF7FCFFF), onSecondary = Color(0xFF003355),
    secondaryContainer = Color(0xFF004A77), onSecondaryContainer = Color(0xFFC2E7FF),
    tertiary = Color(0xFF6DD58C), onTertiary = Color(0xFF0A3818),
    tertiaryContainer = Color(0xFF0F5223), onTertiaryContainer = Color(0xFFC4EED0),
    error = Color(0xFFF2B8B5), onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18), onErrorContainer = Color(0xFFF9DEDC),
    background = Color(0xFF131314), onBackground = Color(0xFFE3E3E3),
    surface = Color(0xFF131314), onSurface = Color(0xFFE3E3E3),
    surfaceVariant = Color(0xFF444746), onSurfaceVariant = Color(0xFFC4C7C5),
    outline = Color(0xFF8E918F), outlineVariant = Color(0xFF444746),
    surfaceContainerLowest = Color(0xFF0E0E0E), surfaceContainerLow = Color(0xFF1B1B1B),
    surfaceContainer = Color(0xFF1E1F20), surfaceContainerHigh = Color(0xFF282A2C),
    surfaceContainerHighest = Color(0xFF333537), inverseSurface = Color(0xFFE3E3E3),
    inverseOnSurface = Color(0xFF303030), inversePrimary = Color(0xFF0B57D0),
)

/** Colours for money moving in and out, kept apart from the brand colours. */
@Immutable
data class MoneyColors(val positive: Color, val positiveContainer: Color, val warning: Color, val warningContainer: Color)

val LocalMoneyColors = staticCompositionLocalOf {
    MoneyColors(Color(0xFF146C2E), Color(0xFFC4EED0), Color(0xFF8A5100), Color(0xFFFFDDB3))
}

@Composable
fun FinancesTheme(dynamic: Boolean = true, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme: ColorScheme = when {
        dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    val money = if (dark) MoneyColors(Color(0xFF6DD58C), Color(0xFF0F5223), Color(0xFFFFB95C), Color(0xFF653E00))
    else MoneyColors(Color(0xFF146C2E), Color(0xFFC4EED0), Color(0xFF8A5100), Color(0xFFFFDDB3))
    androidx.compose.runtime.CompositionLocalProvider(LocalMoneyColors provides money) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes, content = content)
    }
}
