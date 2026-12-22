package com.flusso.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
// [PODCASTS-MODULE:BEGIN]
import androidx.compose.material.icons.rounded.Headphones
// [PODCASTS-MODULE:END]
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flusso.app.ui.model.FlussoSection
import com.flusso.app.ui.theme.FlussoColors
// [PODCASTS-MODULE:BEGIN]
import com.flusso.app.features.podcasts.ui.PodcastColors
// [PODCASTS-MODULE:END]

@Composable
fun FlussoBottomBar(
    activeSection: FlussoSection,
    isSettingsOpen: Boolean,
    savedCount: Int,
    unreadCount: Int,
    // [PODCASTS-MODULE:BEGIN]
    podcastsUnreadCount: Int = 0,
    // [PODCASTS-MODULE:END]
    redditUnreadCount: Int,
    themeAccentColor: Color = FlussoColors.InboxIndigo,
    onSelectSection: (FlussoSection) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val barBg by animateColorAsState(
        targetValue = when {
            isSettingsOpen -> FlussoColors.SettingsBarGlass
            activeSection == FlussoSection.SAVED -> FlussoColors.SavedBarGlass
            activeSection == FlussoSection.INBOX -> FlussoColors.InboxBarGlass
            // [PODCASTS-MODULE:BEGIN]
            activeSection == FlussoSection.PODCASTS -> PodcastColors.BarGlass
            // [PODCASTS-MODULE:END]
            else -> FlussoColors.RedditBarGlass
        },
        animationSpec = tween(280),
        label = "bottomBarBg"
    )
    val barBorder by animateColorAsState(
        targetValue = when {
            isSettingsOpen -> FlussoColors.SettingsBarBorder
            activeSection == FlussoSection.SAVED -> FlussoColors.SavedBarBorder
            activeSection == FlussoSection.INBOX -> FlussoColors.InboxBarBorder
            // [PODCASTS-MODULE:BEGIN]
            activeSection == FlussoSection.PODCASTS -> PodcastColors.BarBorder
            // [PODCASTS-MODULE:END]
            else -> FlussoColors.RedditBarBorder
        },
        animationSpec = tween(280),
        label = "bottomBarBorder"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(barBg)
            .border(1.dp, barBorder, RoundedCornerShape(32.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        BottomNavTab(
            icon = Icons.Rounded.StarOutline,
            contentDescription = "Saved articles",
            isSelected = !isSettingsOpen && activeSection == FlussoSection.SAVED,
            activeColor = FlussoColors.SavedAmber,
            badgeRingColor = barBg,
            badgeCount = savedCount,
            badgeTextColor = Color.Black,
            onClick = { onSelectSection(FlussoSection.SAVED) }
        )

        BottomNavTab(
            icon = Icons.Rounded.Inbox,
            contentDescription = "Inbox",
            isSelected = !isSettingsOpen && activeSection == FlussoSection.INBOX,
            activeColor = FlussoColors.InboxBlue,
            badgeRingColor = barBg,
            badgeCount = unreadCount,
            badgeTextColor = Color.White,
            onClick = { onSelectSection(FlussoSection.INBOX) }
        )

        // [PODCASTS-MODULE:BEGIN]
        BottomNavTab(
            icon = Icons.Rounded.Headphones,
            contentDescription = "Podcasts",
            isSelected = !isSettingsOpen && activeSection == FlussoSection.PODCASTS,
            activeColor = PodcastColors.Primary,
            badgeRingColor = barBg,
            badgeCount = podcastsUnreadCount,
            badgeTextColor = Color.White,
            onClick = { onSelectSection(FlussoSection.PODCASTS) }
        )
        // [PODCASTS-MODULE:END]

        BottomNavTab(
            icon = Icons.Rounded.ChatBubbleOutline,
            contentDescription = "Reddit",
            isSelected = !isSettingsOpen && activeSection == FlussoSection.REDDIT,
            activeColor = FlussoColors.RedditPurple,
            badgeRingColor = barBg,
            badgeCount = redditUnreadCount,
            badgeTextColor = Color.White,
            onClick = { onSelectSection(FlussoSection.REDDIT) }
        )

        BottomNavTab(
            icon = Icons.Rounded.Settings,
            contentDescription = "Settings",
            isSelected = isSettingsOpen,
            activeColor = themeAccentColor,
            badgeRingColor = barBg,
            badgeCount = 0,
            badgeTextColor = Color.White,
            onClick = onOpenSettings
        )
    }
}

@Composable
private fun BottomNavTab(
    icon: ImageVector,
    contentDescription: String,
    isSelected: Boolean,
    activeColor: Color,
    badgeRingColor: Color,
    badgeCount: Int,
    badgeTextColor: Color,
    onClick: () -> Unit
) {
    val iconTint by animateColorAsState(
        targetValue = if (isSelected) activeColor else FlussoColors.TextMuted,
        label = "navIconTint"
    )
    val scale by animateFloatAsState(
        targetValue = if (isSelected) 1.06f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.72f),
        label = "navIconScale"
    )
    val pillAlpha by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.8f),
        label = "navPillAlpha"
    )

    Box(
        modifier = Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .then(
                    if (isSelected) {
                        Modifier
                            .shadow(
                                elevation = 12.dp,
                                shape = CircleShape,
                                ambientColor = activeColor.copy(alpha = 0.35f),
                                spotColor = activeColor.copy(alpha = 0.35f)
                            )
                            .background(activeColor.copy(alpha = 0.15f * pillAlpha), CircleShape)
                            .border(1.dp, activeColor.copy(alpha = 0.30f * pillAlpha), CircleShape)
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier
                    .size(24.dp)
                    .scale(scale)
            )
        }

        if (badgeCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp)
                    .clip(CircleShape)
                    .background(activeColor)
                    .border(2.dp, badgeRingColor, CircleShape)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                    color = badgeTextColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 12.sp
                )
            }
        }
    }
}
