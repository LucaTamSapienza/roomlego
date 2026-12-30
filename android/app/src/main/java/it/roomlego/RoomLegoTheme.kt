package it.roomlego

import android.app.Activity
import android.content.Context
import androidx.compose.material3.MaterialTheme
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
    primary = Color(0xFF006B55),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD4F3E7),
    onPrimaryContainer = Color(0xFF004D3D),
    secondary = Color(0xFF315D80),
    secondaryContainer = Color(0xFFDDEEFF),
    onSecondaryContainer = Color(0xFF214A69),
    tertiary = Color(0xFF815300),
    tertiaryContainer = Color(0xFFFFEBC9),
    onTertiaryContainer = Color(0xFF674100),
    background = Color(0xFFF4F7F6),
    onBackground = Color(0xFF162E30),
    surface = Color.White,
    onSurface = Color(0xFF162E30),
    surfaceVariant = Color(0xFFE5EEEB),
    onSurfaceVariant = Color(0xFF4A6262),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF1F6F4),
    surfaceContainer = Color(0xFFEAF1EF),
    surfaceContainerHigh = Color(0xFFE4EDEA),
    surfaceContainerHighest = Color(0xFFDBE7E4),
    outline = Color(0xFF687F7D),
    outlineVariant = Color(0xFFD0DEDA),
    error = Color(0xFFAD2C26)
)

private val dark = darkColorScheme(
    primary = Color(0xFF80E4C0),
    onPrimary = Color(0xFF073929),
    primaryContainer = Color(0xFF174A3C),
    onPrimaryContainer = Color(0xFFB4F5DB),
    secondary = Color(0xFFB6D8FF),
    secondaryContainer = Color(0xFF243F55),
    onSecondaryContainer = Color(0xFFD6EAFF),
    tertiary = Color(0xFFFFD18B),
    tertiaryContainer = Color(0xFF523B1A),
    onTertiaryContainer = Color(0xFFFFE6B9),
    background = Color(0xFF101D20),
    onBackground = Color(0xFFF0F7F5),
    surface = Color(0xFF192C30),
    onSurface = Color(0xFFF0F7F5),
    surfaceVariant = Color(0xFF304549),
    onSurfaceVariant = Color(0xFFB8CDC9),
    surfaceContainerLowest = Color(0xFF0D191C),
    surfaceContainerLow = Color(0xFF162629),
    surfaceContainer = Color(0xFF1F3336),
    surfaceContainerHigh = Color(0xFF263B3F),
    surfaceContainerHighest = Color(0xFF304549),
    outline = Color(0xFF92ABA7),
    outlineVariant = Color(0xFF3B5456),
    error = Color(0xFFFFB8AB)
)

private val typography = Typography().let {
    Typography(
        headlineMedium = it.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineSmall = it.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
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
    MaterialTheme(colorScheme = if (darkMode) dark else light, typography = typography) {
        content(darkMode) { enabled ->
            darkMode = enabled
            preferences.edit().putBoolean("dark", enabled).apply()
        }
    }
}
