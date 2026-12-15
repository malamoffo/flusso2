package com.flusso.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.flusso.app.ui.model.FlussoSection
import com.flusso.app.ui.theme.FlussoColors

/**
 * Mirrors Flusso's ambient SectionGlow + background atmospheric blobs
 * using GPU-accelerated radial gradients in Compose Canvas.
 */
@Composable
fun FlussoAmbientBackground(
    activeSection: FlussoSection,
    themeAccentColor: Color = FlussoColors.InboxBlue,
    modifier: Modifier = Modifier
) {
    val primaryColor by animateColorAsState(
        targetValue = when (activeSection) {
            FlussoSection.SAVED -> FlussoColors.SavedAmberWarm.copy(alpha = 0.24f)
            FlussoSection.INBOX -> themeAccentColor.copy(alpha = 0.24f)
            FlussoSection.REDDIT -> FlussoColors.RedditPurple.copy(alpha = 0.24f)
        },
        animationSpec = tween(durationMillis = 700),
        label = "ambientPrimary"
    )

    val secondaryColor by animateColorAsState(
        targetValue = when (activeSection) {
            FlussoSection.SAVED -> FlussoColors.SavedAmber.copy(alpha = 0.16f)
            FlussoSection.INBOX -> FlussoColors.InboxBlue.copy(alpha = 0.16f)
            FlussoSection.REDDIT -> FlussoColors.RedditFlame.copy(alpha = 0.18f)
        },
        animationSpec = tween(durationMillis = 700),
        label = "ambientSecondary"
    )

    val tertiaryColor by animateColorAsState(
        targetValue = when (activeSection) {
            FlussoSection.SAVED -> FlussoColors.SavedAmberDeep.copy(alpha = 0.14f)
            FlussoSection.INBOX -> Color(0xFF6366F1).copy(alpha = 0.15f)
            FlussoSection.REDDIT -> FlussoColors.RedditFuchsia.copy(alpha = 0.15f)
        },
        animationSpec = tween(durationMillis = 700),
        label = "ambientTertiary"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // Top central radial bloom
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryColor, Color.Transparent),
                center = Offset(w * 0.5f, h * 0.08f),
                radius = w * 0.85f
            ),
            radius = w * 0.85f,
            center = Offset(w * 0.5f, h * 0.08f)
        )

        // Mid lateral glow
        val midCenter = if (activeSection == FlussoSection.INBOX) {
            Offset(w * 0.05f, h * 0.42f)
        } else {
            Offset(w * 0.92f, h * 0.36f)
        }
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondaryColor, Color.Transparent),
                center = midCenter,
                radius = w * 0.7f
            ),
            radius = w * 0.7f,
            center = midCenter
        )

        // Bottom grounding aurora
        val bottomCenter = if (activeSection == FlussoSection.INBOX) {
            Offset(w * 0.88f, h * 0.88f)
        } else {
            Offset(w * 0.12f, h * 0.88f)
        }
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tertiaryColor, Color.Transparent),
                center = bottomCenter,
                radius = w * 0.7f
            ),
            radius = w * 0.7f,
            center = bottomCenter
        )
    }
}

@Composable
fun SectionGlowOverlay(
    variant: FlussoSection,
    themeAccentColor: Color = FlussoColors.InboxBlue,
    modifier: Modifier = Modifier
) {
    val topGlow = when (variant) {
        FlussoSection.SAVED -> FlussoColors.SavedAmberWarm.copy(alpha = 0.18f)
        FlussoSection.INBOX -> themeAccentColor.copy(alpha = 0.20f)
        FlussoSection.REDDIT -> FlussoColors.RedditPurple.copy(alpha = 0.20f)
    }
    val sideGlow = when (variant) {
        FlussoSection.SAVED -> FlussoColors.SavedAmber.copy(alpha = 0.12f)
        FlussoSection.INBOX -> FlussoColors.InboxIndigo.copy(alpha = 0.12f)
        FlussoSection.REDDIT -> FlussoColors.RedditFlame.copy(alpha = 0.14f)
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(topGlow, Color.Transparent),
                center = Offset(w * 0.5f, h * 0.04f),
                radius = w * 0.75f
            ),
            radius = w * 0.75f,
            center = Offset(w * 0.5f, h * 0.04f)
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(sideGlow, Color.Transparent),
                center = Offset(w * 0.85f, h * 0.35f),
                radius = w * 0.55f
            ),
            radius = w * 0.55f,
            center = Offset(w * 0.85f, h * 0.35f)
        )
    }
}
