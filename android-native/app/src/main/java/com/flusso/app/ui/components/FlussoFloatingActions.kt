package com.flusso.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.flusso.app.ui.model.FlussoSection
import com.flusso.app.ui.theme.FlussoColors
// [PODCASTS-MODULE:BEGIN]
import com.flusso.app.features.podcasts.ui.PodcastColors
// [PODCASTS-MODULE:END]

@Composable
fun FlussoFloatingActions(
    activeSection: FlussoSection,
    isSearchOpen: Boolean,
    isRefreshing: Boolean,
    onToggleSearch: () -> Unit,
    onRefreshFeeds: () -> Unit,
    onOpenMarkAllDialog: () -> Unit,
    modifier: Modifier = Modifier,
    hasActiveSearch: Boolean = false,
    showMarkAllRead: Boolean = activeSection != FlussoSection.SAVED
) {
    val spinTransition = rememberInfiniteTransition(label = "refreshSpin")
    val rotation by spinTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "refreshRotation"
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Search Toggle FAB (40.dp)
        Box(modifier = Modifier.size(40.dp)) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .shadow(8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(if (isSearchOpen) FlussoColors.InboxIndigo else FlussoColors.FabDark)
                    .border(
                        width = if (!isSearchOpen && hasActiveSearch) 1.5.dp else 0.dp,
                        color = if (!isSearchOpen && hasActiveSearch) FlussoColors.InboxIndigoLight else Color.Transparent,
                        shape = CircleShape
                    )
                    .clickable(onClick = onToggleSearch),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = if (isSearchOpen) "Close search" else "Open search",
                    tint = if (isSearchOpen) Color.White else FlussoColors.InboxIndigoLight,
                    modifier = Modifier.size(20.dp)
                )
            }
            if (!isSearchOpen && hasActiveSearch) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(FlussoColors.InboxIndigoLight)
                        .border(1.5.dp, FlussoColors.FabDark, CircleShape)
                )
            }
        }

        // 2. Refresh / Abort FAB (INBOX and REDDIT, 40.dp)
        AnimatedVisibility(
            visible = activeSection != FlussoSection.SAVED,
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut()
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .shadow(8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(if (isRefreshing) FlussoColors.ErrorRedBg else FlussoColors.FabDark)
                    .border(
                        width = 1.dp,
                        color = if (isRefreshing) FlussoColors.ErrorRedBorder else Color.Transparent,
                        shape = CircleShape
                    )
                    .clickable(onClick = onRefreshFeeds),
                contentAlignment = Alignment.Center
            ) {
                if (isRefreshing) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = FlussoColors.ErrorRed.copy(alpha = 0.3f),
                        modifier = Modifier
                            .size(20.dp)
                            .rotate(rotation)
                    )
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Interrompi aggiornamento",
                        tint = FlussoColors.ErrorRed,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = if (activeSection == FlussoSection.REDDIT) "Aggiorna Reddit" else "Aggiorna feed",
                        tint = FlussoColors.InboxIndigoLight,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // 3. Mark All Read FAB (shown in Inbox, Podcasts, and Reddit)
        AnimatedVisibility(
            visible = showMarkAllRead,
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut()
        ) {
            val primaryColor = when (activeSection) {
                FlussoSection.REDDIT -> FlussoColors.RedditPurpleDeep
                // [PODCASTS-MODULE:BEGIN]
                FlussoSection.PODCASTS -> PodcastColors.Deep
                // [PODCASTS-MODULE:END]
                else -> FlussoColors.InboxBlueDeep
            }

            Box(
                modifier = Modifier
                    .size(56.dp)
                    .shadow(
                        elevation = 12.dp,
                        shape = CircleShape,
                        ambientColor = primaryColor.copy(alpha = 0.4f),
                        spotColor = primaryColor.copy(alpha = 0.4f)
                    )
                    .clip(CircleShape)
                    .background(primaryColor)
                    .clickable(onClick = onOpenMarkAllDialog),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Mark all as read",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
fun MarkAllReadDialog(
    activeSection: FlussoSection,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val confirmColor = when (activeSection) {
        FlussoSection.REDDIT -> FlussoColors.RedditPurpleDeep
        // [PODCASTS-MODULE:BEGIN]
        FlussoSection.PODCASTS -> PodcastColors.Deep
        // [PODCASTS-MODULE:END]
        FlussoSection.SAVED -> Color(0xFFCA8A04)
        FlussoSection.INBOX -> FlussoColors.InboxBlueDeep
    }
    // [PODCASTS-MODULE:BEGIN]
    val dialogTitle = if (activeSection == FlussoSection.PODCASTS) {
        "Segna tutti come Read?"
    } else "Mark all as read?"
    val dialogBody = if (activeSection == FlussoSection.PODCASTS) {
        "Tutti gli episodi podcast nella vista New saranno segnati come letti (i preferiti restano in Saved)."
    } else "This will mark all articles in the current view as read."
    val confirmLabel = if (activeSection == FlussoSection.PODCASTS) {
        "Segna Read"
    } else "Mark All"
    // [PODCASTS-MODULE:END]

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(FlussoColors.DialogGlass)
                .border(1.dp, FlussoColors.CardGlassBorder, RoundedCornerShape(24.dp))
                .padding(24.dp)
        ) {
            Text(
                text = dialogTitle,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = FlussoColors.TextPrimary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = dialogBody,
                fontSize = 14.sp,
                color = FlussoColors.TextSecondary
            )
            Spacer(modifier = Modifier.height(24.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FlussoColors.FabDark,
                        contentColor = FlussoColors.TextPrimary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel", fontWeight = FontWeight.Medium)
                }

                Button(
                    onClick = onConfirm,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = confirmColor,
                        contentColor = Color.White
                    ),
                    shape = CircleShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(confirmLabel, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}
