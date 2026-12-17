package com.flusso.app.ui.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.flusso.app.ui.model.FlussoSection
import com.flusso.app.ui.theme.FlussoColors

/**
 * Mirrors Flusso2's ambient SectionGlow + background atmospheric blobs
 * using GPU-accelerated cached radial gradients and RenderEffect blur on Android 12+.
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

    val gpuBlurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(radius = 56.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }

    Spacer(
        modifier = modifier
            .fillMaxSize()
            .then(gpuBlurModifier)
            .drawWithCache {
                val w = size.width
                val h = size.height
                val topCenter = Offset(w * 0.5f, h * 0.08f)
                val topBrush = Brush.radialGradient(
                    colors = listOf(primaryColor, Color.Transparent),
                    center = topCenter,
                    radius = w * 0.85f
                )
                val midCenter = if (activeSection == FlussoSection.INBOX) {
                    Offset(w * 0.05f, h * 0.42f)
                } else {
                    Offset(w * 0.92f, h * 0.36f)
                }
                val midBrush = Brush.radialGradient(
                    colors = listOf(secondaryColor, Color.Transparent),
                    center = midCenter,
                    radius = w * 0.7f
                )
                val bottomCenter = if (activeSection == FlussoSection.INBOX) {
                    Offset(w * 0.88f, h * 0.88f)
                } else {
                    Offset(w * 0.12f, h * 0.88f)
                }
                val bottomBrush = Brush.radialGradient(
                    colors = listOf(tertiaryColor, Color.Transparent),
                    center = bottomCenter,
                    radius = w * 0.7f
                )
                onDrawBehind {
                    drawCircle(brush = topBrush, radius = w * 0.85f, center = topCenter)
                    drawCircle(brush = midBrush, radius = w * 0.7f, center = midCenter)
                    drawCircle(brush = bottomBrush, radius = w * 0.7f, center = bottomCenter)
                }
            }
    )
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

    val gpuBlurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(radius = 48.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }

    Spacer(
        modifier = modifier
            .fillMaxSize()
            .then(gpuBlurModifier)
            .drawWithCache {
                val w = size.width
                val h = size.height
                val topCenter = Offset(w * 0.5f, h * 0.04f)
                val topBrush = Brush.radialGradient(
                    colors = listOf(topGlow, Color.Transparent),
                    center = topCenter,
                    radius = w * 0.75f
                )
                val sideCenter = Offset(w * 0.85f, h * 0.35f)
                val sideBrush = Brush.radialGradient(
                    colors = listOf(sideGlow, Color.Transparent),
                    center = sideCenter,
                    radius = w * 0.55f
                )
                onDrawBehind {
                    drawCircle(brush = topBrush, radius = w * 0.75f, center = topCenter)
                    drawCircle(brush = sideBrush, radius = w * 0.55f, center = sideCenter)
                }
            }
    )
}
