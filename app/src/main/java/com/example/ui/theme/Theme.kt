package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import com.example.core.AppLanguage
import com.example.core.LocalAppLanguage
import com.example.core.LocalAppStrings
import com.example.core.stringsFor

private val MyMangaDarkScheme = darkColorScheme(
    primary = ElectricViolet,
    onPrimary = TextPrimary,
    primaryContainer = DeepVioletContainer,
    onPrimaryContainer = SoftViolet,
    secondary = SapphireBlue,
    onSecondary = TextPrimary,
    secondaryContainer = DeepBlueContainer,
    onSecondaryContainer = AuroraCyan,
    tertiary = AuroraCyan,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = TextPrimary,
    surface = VoidCharcoal,
    onSurface = TextPrimary,
    surfaceVariant = ElevatedObsidian,
    onSurfaceVariant = TextSecondary,
    outline = HairlineSlate,
    outlineVariant = CardSlate,
    error = StatusCrimson,
    onError = TextPrimary
)

private val MyMangaShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MyMangaTheme(
    language: AppLanguage = AppLanguage.AR,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalAppLanguage provides language,
        LocalAppStrings provides stringsFor(language),
        LocalLayoutDirection provides language.layoutDirection
    ) {
        MaterialTheme(
            colorScheme = MyMangaDarkScheme,
            typography = MyMangaTypography,
            shapes = MyMangaShapes,
            content = content
        )
    }
}
