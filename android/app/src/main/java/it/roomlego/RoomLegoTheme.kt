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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

private val light = lightColorScheme(
    primary = Color(0xFF2049D9),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDEE6FF),
    onPrimaryContainer = Color(0xFF123398),
    secondary = Color(0xFF006651),
    secondaryContainer = Color(0xFFCCF5E8),
    onSecondaryContainer = Color(0xFF075341),
    tertiary = Color(0xFF8F4409),
    tertiaryContainer = Color(0xFFFFE8D6),
    onTertiaryContainer = Color(0xFF703104),
    background = Color(0xFFF4F6FC),
    onBackground = Color(0xFF13213B),
    surface = Color.White,
    onSurface = Color(0xFF13213B),
    surfaceVariant = Color(0xFFE6EBF7),
    onSurfaceVariant = Color(0xFF465471),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF1F4FC),
    surfaceContainerHigh = Color(0xFFEBF0FB),
    surfaceContainerHighest = Color(0xFFE4EAF9),
    outline = Color(0xFF667491),
    outlineVariant = Color(0xFFD6DEEE),
    error = Color(0xFFB3261E)
)

private val dark = darkColorScheme(
    primary = Color(0xFFB7C7FF),
    onPrimary = Color(0xFF002578),
    primaryContainer = Color(0xFF243D85),
    onPrimaryContainer = Color(0xFFE2E9FF),
    secondary = Color(0xFF81DCC5),
    secondaryContainer = Color(0xFF024F43),
    onSecondaryContainer = Color(0xFFBFF7E9),
    tertiary = Color(0xFFFFB980),
    tertiaryContainer = Color(0xFF66330D),
    onTertiaryContainer = Color(0xFFFFE5D0),
    background = Color(0xFF0F1628),
    onBackground = Color(0xFFF1F4FF),
    surface = Color(0xFF182339),
    onSurface = Color(0xFFF1F4FF),
    surfaceVariant = Color(0xFF2B3853),
    onSurfaceVariant = Color(0xFFBBC9E1),
    surfaceContainerLowest = Color(0xFF0D1425),
    surfaceContainerLow = Color(0xFF141D32),
    surfaceContainer = Color(0xFF1D2841),
    surfaceContainerHigh = Color(0xFF25334F),
    surfaceContainerHighest = Color(0xFF2D3C59),
    outline = Color(0xFF92A3C5),
    outlineVariant = Color(0xFF394C6C),
    error = Color(0xFFFFB8AB)
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

private val typography = Typography().let {
    Typography(
        headlineMedium = it.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.9).sp),
        headlineSmall = it.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
        titleLarge = it.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = it.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
        bodyMedium = it.bodyMedium.copy(lineHeight = 21.sp),
        labelLarge = it.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    )
}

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
