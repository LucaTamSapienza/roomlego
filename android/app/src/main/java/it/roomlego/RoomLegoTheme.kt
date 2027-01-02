package it.roomlego

import android.app.Activity
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

private val light = lightColorScheme(
    primary = Color(0xFF090909), onPrimary = Color.White,
    primaryContainer = Color(0xFFEDEDED), onPrimaryContainer = Color(0xFF101010),
    secondary = Color(0xFF245BEC), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8EFFF), onSecondaryContainer = Color(0xFF10388A),
    tertiary = Color(0xFF086948), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDCFAEF), onTertiaryContainer = Color(0xFF064B33),
    background = Color.White, onBackground = Color(0xFF090909),
    surface = Color.White, onSurface = Color(0xFF090909),
    surfaceVariant = Color(0xFFF1F1F1), onSurfaceVariant = Color(0xFF5C5D60),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFEEEFEc),
    surfaceContainer = Color(0xFFF3F3F2), surfaceContainerHigh = Color(0xFFF7F7F6),
    surfaceContainerHighest = Color(0xFFE8E8E7), surfaceTint = Color.Transparent,
    outline = Color(0xFF747578), outlineVariant = Color(0xFFD4D4D3),
    error = Color(0xFFB22422), onError = Color.White,
    errorContainer = Color(0xFFFFEDEB), onErrorContainer = Color(0xFF861A18)
)

private val dark = darkColorScheme(
    primary = Color.White, onPrimary = Color(0xFF101010),
    primaryContainer = Color(0xFF303030), onPrimaryContainer = Color.White,
    secondary = Color(0xFF92B6FF), onSecondary = Color(0xFF00153E),
    secondaryContainer = Color(0xFF233F6E), onSecondaryContainer = Color(0xFFDBE8FF),
    tertiary = Color(0xFF82DABB), onTertiary = Color(0xFF073525),
    tertiaryContainer = Color(0xFF0A4736), onTertiaryContainer = Color(0xFFB2F5DA),
    background = Color(0xFF101010), onBackground = Color.White,
    surface = Color(0xFF141414), onSurface = Color.White,
    surfaceVariant = Color(0xFF2D2D2E), onSurfaceVariant = Color(0xFFC9C9C9),
    surfaceContainerLowest = Color(0xFF0D0D0D), surfaceContainerLow = Color(0xFF212221),
    surfaceContainer = Color(0xFF292929), surfaceContainerHigh = Color(0xFF323232),
    surfaceContainerHighest = Color(0xFF3B3B3B), surfaceTint = Color.Transparent,
    outline = Color(0xFFA8A8A8), outlineVariant = Color(0xFF606060),
    error = Color(0xFFFFB8AB), errorContainer = Color(0xFF542020),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

private val figtree = FontFamily(
    Font(R.font.figtree_400, FontWeight.Normal),
    Font(R.font.figtree_500, FontWeight.Medium),
    Font(R.font.figtree_600, FontWeight.SemiBold),
    Font(R.font.figtree_700, FontWeight.Bold)
)

private fun type(size: Int, line: Int, weight: FontWeight, tracking: Double) =
    androidx.compose.ui.text.TextStyle(
        fontFamily = figtree, fontWeight = weight, fontSize = size.sp,
        lineHeight = line.sp, letterSpacing = tracking.sp
    )

private val typography = Typography(
    displayLarge = type(54, 60, FontWeight.Bold, -1.6),
    displayMedium = type(44, 49, FontWeight.Bold, -1.4),
    displaySmall = type(38, 42, FontWeight.Bold, -1.25),
    headlineLarge = type(34, 39, FontWeight.Bold, -1.1),
    headlineMedium = type(30, 34, FontWeight.Bold, -1.0),
    headlineSmall = type(27, 31, FontWeight.Bold, -.85),
    titleLarge = type(21, 25, FontWeight.Bold, -.48),
    titleMedium = type(18, 22, FontWeight.SemiBold, -.32),
    titleSmall = type(15, 20, FontWeight.SemiBold, -.22),
    bodyLarge = type(16, 22, FontWeight.Medium, -.18),
    bodyMedium = type(15, 20, FontWeight.Medium, -.12),
    bodySmall = type(13, 17, FontWeight.Medium, 0.0),
    labelLarge = type(16, 21, FontWeight.SemiBold, -.2),
    labelMedium = type(14, 18, FontWeight.SemiBold, -.1),
    labelSmall = type(12, 16, FontWeight.SemiBold, 0.0)
)

@Composable
internal fun RoomLegoTheme(content: @Composable (Boolean, (Boolean) -> Unit) -> Unit) {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("roomlego_appearance", Context.MODE_PRIVATE)
    }
    var darkMode by remember(preferences) { mutableStateOf(preferences.getBoolean("dark", false)) }
    val view = LocalView.current
    val activity = context as? Activity
    if (activity != null && !view.isInEditMode) {
        SideEffect {
            val bars = WindowCompat.getInsetsController(activity.window, view)
            bars.isAppearanceLightStatusBars = !darkMode
            bars.isAppearanceLightNavigationBars = !darkMode
        }
    }
    MaterialTheme(colorScheme = if (darkMode) dark else light, typography = typography, shapes = shapes) {
        content(darkMode) { enabled ->
            darkMode = enabled
            preferences.edit().putBoolean("dark", enabled).apply()
        }
    }
}
