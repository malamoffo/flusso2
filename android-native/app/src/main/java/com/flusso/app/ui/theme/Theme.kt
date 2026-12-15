package com.flusso.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
fun FlussoTheme(
    pureBlack: Boolean = true,
    accentColor: Color = FlussoColors.InboxIndigo,
    content: @Composable () -> Unit
) {
    val background = if (pureBlack) FlussoColors.PureBlack else FlussoColors.DeepNight

    val colorScheme = darkColorScheme(
        primary = accentColor,
        onPrimary = Color.White,
        secondary = FlussoColors.InboxBlue,
        tertiary = FlussoColors.RedditPurple,
        background = background,
        surface = background,
        surfaceVariant = FlussoColors.CardGlass,
        onBackground = FlussoColors.TextPrimary,
        onSurface = FlussoColors.TextPrimary,
        onSurfaceVariant = FlussoColors.TextSecondary,
        outline = FlussoColors.CardGlassBorder
    )

    MaterialTheme(
        colorScheme = colorScheme,
        typography = FlussoTypography,
        content = content
    )
}
