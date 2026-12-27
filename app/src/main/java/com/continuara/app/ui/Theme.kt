package com.continuara.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.continuara.app.R

/** Las tintas de imprenta llevan el significado: magenta imprescindible, cian opcional, amarillo en tu estantería. */
@Immutable
data class Inks(val main: Color, val tie: Color, val owned: Color, val rail: Color)

val LocalInks = staticCompositionLocalOf { LightInks }
val LightInks = Inks(Color(0xFFC8005F), Color(0xFF00749C), Color(0xFFFFC400), Color(0xFFD3D7E0))
val DarkInks = Inks(Color(0xFFFF6FA8), Color(0xFF4CC3EA), Color(0xFFFFD23F), Color(0xFF3A3F4D))

/** Cada etapa de la línea tiene su luz: rosa, ámbar, violeta, azul, turquesa y verde. Si hay más etapas, se repiten. */
val LightStages = listOf(0xFFC8005F, 0xFFA85400, 0xFF6B3FD0, 0xFF1F62C9, 0xFF00756B, 0xFF3B761F).map { Color(it) }
val DarkStages = listOf(0xFFFF6FA8, 0xFFFFB05C, 0xFFB79BFF, 0xFF6FB0FF, 0xFF45D9C8, 0xFF86E070).map { Color(it) }

val LightScheme = lightColorScheme(
    primary = Color(0xFF15171E), onPrimary = Color.White,
    inverseSurface = Color(0xFF15171E), inverseOnSurface = Color.White, inversePrimary = Color(0xFFFFD23F),
    secondaryContainer = Color(0xFFE1E5EE), onSecondaryContainer = Color(0xFF15171E),
    background = Color(0xFFF5F6F9), onBackground = Color(0xFF15171E),
    surface = Color(0xFFF5F6F9), onSurface = Color(0xFF15171E),
    surfaceContainer = Color.White, surfaceContainerHighest = Color(0xFFE7EAF1),
    surfaceVariant = Color(0xFFE7EAF1), onSurfaceVariant = Color(0xFF555B69),
    outline = Color(0xFF7C8291), outlineVariant = Color(0xFFD3D7E0),
)
val DarkScheme = darkColorScheme(
    primary = Color(0xFFF1F2F6), onPrimary = Color(0xFF15171E),
    inverseSurface = Color(0xFFF1F2F6), inverseOnSurface = Color(0xFF15171E), inversePrimary = Color(0xFFC8005F),
    secondaryContainer = Color(0xFF323746), onSecondaryContainer = Color(0xFFF1F2F6),
    background = Color(0xFF111319), onBackground = Color(0xFFF1F2F6),
    surface = Color(0xFF111319), onSurface = Color(0xFFF1F2F6),
    surfaceContainer = Color(0xFF1B1E27), surfaceContainerHighest = Color(0xFF282C38),
    surfaceVariant = Color(0xFF282C38), onSurfaceVariant = Color(0xFFABB1C0),
    outline = Color(0xFF7F8596), outlineVariant = Color(0xFF3A3F4D),
)

val Condensed = FontFamily(
    Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_condensed_bold, FontWeight.Bold),
)

private val Type = Typography().run {
    fun TextStyle.c(size: Int, line: Int) = copy(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = line.sp, letterSpacing = 0.sp)
    copy(
        displaySmall = displaySmall.c(44, 48),
        headlineLarge = headlineLarge.c(38, 40),
        headlineMedium = headlineMedium.c(32, 32),
        titleLarge = titleLarge.c(24, 24),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.sp),
        bodyLarge = bodyLarge.copy(letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(lineHeight = 24.sp, letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(lineHeight = 24.sp),
    )
}

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalInks provides if (dark) DarkInks else LightInks) {
        MaterialTheme(if (dark) DarkScheme else LightScheme, typography = Type, content = content)
    }
}
