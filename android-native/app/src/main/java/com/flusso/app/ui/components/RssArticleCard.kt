package com.flusso.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.model.EvidenzaLevel
import com.flusso.app.data.model.SwipeAction
import com.flusso.app.ui.theme.FlussoColors
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RssArticleCard(
    article: ArticleEntity,
    feedName: String,
    isSavedSection: Boolean,
    swipeLeftAction: SwipeAction = SwipeAction.TOGGLE_FAVORITE,
    swipeRightAction: SwipeAction = SwipeAction.NONE,
    fontSize: String = "large",
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRemoveFromSaved: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var dragOffsetX by remember(article.id) { mutableFloatStateOf(0f) }
    val animatedOffsetX by animateFloatAsState(
        targetValue = dragOffsetX,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.8f),
        label = "swipeOffset"
    )

    val canDragLeft = isSavedSection || swipeLeftAction != SwipeAction.NONE
    val canDragRight = isSavedSection || swipeRightAction != SwipeAction.NONE
    val thresholdPx = 220f

    val pulseTransition = rememberInfiniteTransition(label = "newPulse")
    val newPulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
        label = "newPulseAlpha"
    )

    val unreadBorderColor = when (article.evidenza) {
        EvidenzaLevel.ALTA -> FlussoColors.InboxBlueLight.copy(alpha = 0.80f * newPulseAlpha)
        EvidenzaLevel.MEDIA -> FlussoColors.InboxCyan.copy(alpha = 0.70f * newPulseAlpha)
        EvidenzaLevel.BASSA -> Color(0xFF94A3B8).copy(alpha = 0.50f * newPulseAlpha)
    }

    val cardBorderColor = if (!article.isRead && !isSavedSection) {
        unreadBorderColor
    } else {
        FlussoColors.InboxBlueLight.copy(alpha = 0.25f)
    }

    val sectionShadowColor = if (isSavedSection) {
        FlussoColors.SavedAmber.copy(alpha = 0.22f)
    } else {
        FlussoColors.InboxBlue.copy(alpha = 0.22f)
    }

    val revealBgColor by animateColorAsState(
        targetValue = when {
            isSavedSection && abs(animatedOffsetX) > 20f -> Color.White.copy(alpha = 0.08f)
            animatedOffsetX > 20f && swipeRightAction == SwipeAction.TOGGLE_FAVORITE ->
                FlussoColors.SavedAmber.copy(alpha = 0.75f)
            animatedOffsetX < -20f && swipeLeftAction == SwipeAction.TOGGLE_FAVORITE ->
                FlussoColors.SavedAmber.copy(alpha = 0.75f)
            else -> Color.Transparent
        },
        label = "swipeBg"
    )

    val domain = remember(article.link) {
        runCatching { URI(article.link).host?.removePrefix("www.") }.getOrNull()
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(24.dp))
    ) {
        // Swipe background & action icons
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(revealBgColor, RoundedCornerShape(24.dp))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(24.dp))
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val leftAlpha = ((animatedOffsetX - 30f) / 100f).coerceIn(0f, 1f)
                Icon(
                    imageVector = if (isSavedSection) Icons.Rounded.DeleteOutline else Icons.Rounded.Star,
                    contentDescription = null,
                    tint = if (isSavedSection) FlussoColors.ErrorRed else FlussoColors.SavedAmber,
                    modifier = Modifier
                        .size(24.dp)
                        .alpha(leftAlpha)
                        .scale(0.6f + 0.4f * leftAlpha)
                )

                val rightAlpha = ((-animatedOffsetX - 30f) / 100f).coerceIn(0f, 1f)
                Icon(
                    imageVector = if (isSavedSection) Icons.Rounded.DeleteOutline else Icons.Rounded.Star,
                    contentDescription = null,
                    tint = if (isSavedSection) FlussoColors.ErrorRed else FlussoColors.SavedAmber,
                    modifier = Modifier
                        .size(24.dp)
                        .alpha(rightAlpha)
                        .scale(0.6f + 0.4f * rightAlpha)
                )
            }
        }

        // Foreground Glass Card
        Box(
            modifier = Modifier
                .offset { IntOffset(animatedOffsetX.roundToInt(), 0) }
                .fillMaxWidth()
                .shadow(
                    elevation = 16.dp,
                    shape = RoundedCornerShape(24.dp),
                    ambientColor = sectionShadowColor,
                    spotColor = sectionShadowColor
                )
                .clip(RoundedCornerShape(24.dp))
                .background(FlussoColors.CardGlass)
                .border(
                    width = if (!article.isRead && !isSavedSection) 2.dp else 1.dp,
                    color = cardBorderColor,
                    shape = RoundedCornerShape(24.dp)
                )
                .draggable(
                    orientation = Orientation.Horizontal,
                    enabled = canDragLeft || canDragRight,
                    state = rememberDraggableState { delta ->
                        val next = dragOffsetX + delta
                        dragOffsetX = when {
                            next > 0f && !canDragRight -> 0f
                            next < 0f && !canDragLeft -> 0f
                            else -> next.coerceIn(-360f, 360f)
                        }
                    },
                    onDragStopped = {
                        val triggeredRight = dragOffsetX > thresholdPx && canDragRight
                        val triggeredLeft = dragOffsetX < -thresholdPx && canDragLeft
                        if (triggeredRight || triggeredLeft) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            if (isSavedSection) {
                                onRemoveFromSaved()
                            } else {
                                onToggleFavorite()
                            }
                        }
                        dragOffsetX = 0f
                    }
                )
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleFavorite()
                    }
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Hero 16:9 image
                if (!article.imageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = article.imageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .heightIn(min = 160.dp, max = 320.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.35f))
                            .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                    )
                }

                // Feed metadata row: Favicon + Scrolling feed name + Star + Date
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!domain.isNullOrBlank()) {
                            AsyncImage(
                                model = "https://www.google.com/s2/favicons?domain=$domain&sz=64",
                                contentDescription = null,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        }
                        Text(
                            text = feedName.uppercase(Locale.ROOT),
                            color = FlussoColors.InboxBlue,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee()
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (article.isFavorite) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = "Favorite",
                                tint = FlussoColors.SavedAmber,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Text(
                            text = formatArticleDate(article.pubDate),
                            color = FlussoColors.TextSecondary,
                            fontSize = 10.sp
                        )
                    }
                }

                // Title
                Text(
                    text = article.title,
                    color = FlussoColors.TextPrimary,
                    fontSize = if (fontSize == "large") 18.sp else 16.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = if (fontSize == "large") 23.sp else 21.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )

                // Snippet
                if (!article.contentSnippet.isNullOrBlank()) {
                    Text(
                        text = article.contentSnippet,
                        color = FlussoColors.TextSecondary,
                        fontSize = if (fontSize == "large") 14.sp else 12.sp,
                        lineHeight = if (fontSize == "large") 19.sp else 17.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Floating NEW pill for unread Inbox articles
            if (!article.isRead && !isSavedSection) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 6.dp, end = 16.dp)
                        .shadow(12.dp, CircleShape, ambientColor = FlussoColors.InboxBlue, spotColor = FlussoColors.InboxBlue)
                        .clip(CircleShape)
                        .background(FlussoColors.InboxBlueDeep.copy(alpha = 0.92f))
                        .border(1.dp, FlussoColors.InboxBlueLight, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .alpha(newPulseAlpha)
                            .clip(CircleShape)
                            .background(Color(0xFF67E8F9))
                    )
                    Text(
                        text = "NEW",
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.4.sp
                    )
                }
            }
        }
    }
}

private fun formatArticleDate(timestamp: Long): String {
    val calItem = Calendar.getInstance().apply { timeInMillis = timestamp }
    val calNow = Calendar.getInstance()
    val isToday = calItem.get(Calendar.YEAR) == calNow.get(Calendar.YEAR) &&
        calItem.get(Calendar.DAY_OF_YEAR) == calNow.get(Calendar.DAY_OF_YEAR)

    return if (isToday) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))
    } else {
        SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(timestamp))
    }
}
