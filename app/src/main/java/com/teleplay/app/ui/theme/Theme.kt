package com.teleplay.app.ui.theme

import android.graphics.BitmapFactory
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import com.teleplay.app.R
import com.teleplay.app.data.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

val VazirmatnFontFamily = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_regular, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.SemiBold),
    Font(R.font.vazirmatn_bold, FontWeight.Bold)
)

// Noir Glass Palette
val TeleBlue = Color(0xFF64D2FF)
val TeleAccent = Color(0xFF30D158)

// Every container role is set, otherwise Material fills menus, sheets and chips with its purple defaults.
private val DarkColors = darkColorScheme(
    primary = TeleBlue,
    onPrimary = Color(0xFF00202E),
    primaryContainer = Color(0xFF0F3A4F),
    onPrimaryContainer = Color(0xFFC5ECFF),
    secondary = TeleBlue,
    onSecondary = Color(0xFF00202E),
    secondaryContainer = Color(0xFF173445),
    onSecondaryContainer = Color(0xFFC5ECFF),
    background = Color(0xFF08090C),
    onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF08090C),
    onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF1A1D24),
    onSurfaceVariant = Color(0xFF9A9DA8),
    surfaceContainerLowest = Color(0xFF08090C),
    surfaceContainerLow = Color(0xFF111318),
    surfaceContainer = Color(0xFF15171D),
    surfaceContainerHigh = Color(0xFF1A1D24),
    surfaceContainerHighest = Color(0xFF232731),
    outline = Color(0xFF3A3E4A),
    outlineVariant = Color(0xFF262A33),
    error = Color(0xFFFF6961),
    onError = Color(0xFF2D0000)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0068C9),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD4EBFF),
    onPrimaryContainer = Color(0xFF001D33),
    secondary = Color(0xFF0068C9),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9EDFF),
    onSecondaryContainer = Color(0xFF00325C),
    background = Color(0xFFF8F9FB),
    onBackground = Color(0xFF111114),
    surface = Color(0xFFF8F9FB),
    onSurface = Color(0xFF111114),
    surfaceVariant = Color(0xFFECEEF3),
    onSurfaceVariant = Color(0xFF5F636E),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFF0F2F6),
    surfaceContainerHighest = Color(0xFFE6E9EF),
    outline = Color(0xFFC4C8D2),
    outlineVariant = Color(0xFFE1E4EA),
    error = Color(0xFFD92D20),
    onError = Color.White
)

private val TelePlayTypography = Typography(
    displaySmall = TextStyle(fontFamily = VazirmatnFontFamily, fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = VazirmatnFontFamily, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = (-0.4).sp),
    headlineSmall = TextStyle(fontFamily = VazirmatnFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = VazirmatnFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 19.sp),
    titleMedium = TextStyle(fontFamily = VazirmatnFontFamily, fontWeight = FontWeight.Medium, fontSize = 16.sp),
    titleSmall = TextStyle(fontFamily = VazirmatnFontFamily, fontWeight = FontWeight.Medium, fontSize = 15.sp),
    bodyLarge = TextStyle(fontFamily = VazirmatnFontFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp),
    bodyMedium = TextStyle(fontFamily = VazirmatnFontFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp),
    bodySmall = TextStyle(fontFamily = VazirmatnFontFamily, fontWeight = FontWeight.Normal, fontSize = 12.5.sp),
    labelLarge = TextStyle(fontFamily = VazirmatnFontFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp),
    labelMedium = TextStyle(fontFamily = VazirmatnFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp),
    labelSmall = TextStyle(fontFamily = VazirmatnFontFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp)
)

@Composable
fun TelePlayTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (useDark) DarkColors else LightColors,
        typography = TelePlayTypography,
        content = content
    )
}

suspend fun extractAccentColor(artworkPath: String?, fallback: Color = Color(0xFF2C3E50)): Color =
    withContext(Dispatchers.IO) {
        if (artworkPath.isNullOrBlank()) return@withContext fallback
        runCatching {
            val file = File(artworkPath)
            if (!file.exists()) return@withContext fallback
            val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return@withContext fallback
            val palette = Palette.from(bmp).generate()
            bmp.recycle()
            val rgb = palette.getVibrantColor(
                palette.getMutedColor(
                    palette.getDominantColor(0)
                )
            )
            if (rgb != 0) Color(rgb) else fallback
        }.getOrDefault(fallback)
    }
