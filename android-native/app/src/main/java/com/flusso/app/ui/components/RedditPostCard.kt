package com.flusso.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Precision
import com.flusso.app.data.model.RedditPostEntity
import com.flusso.app.data.repository.RedditComment
import com.flusso.app.ui.screens.InlineRedditContent
import com.flusso.app.ui.theme.FlussoColors
import com.flusso.app.util.BrowserHelper
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val RedditCardShape = RoundedCornerShape(24.dp)
private val RedditImageShape = RoundedCornerShape(16.dp)
private val RedditCardBg = Color(0xFF1A0E28).copy(alpha = 0.78f)
private val RedditCardExpandedBg = Color(0xFF1F1033).copy(alpha = 0.94f)
private val RedditGlowPrimary = Color(0xFFA855F7).copy(alpha = 0.34f)
private val RedditGlowSecondary = Color(0xFFE879F9).copy(alpha = 0.22f)
private val RedditTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN)
private val RedditDateFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ITALIAN)

@Composable
fun RedditPostCard(
    post: RedditPostEntity,
    onClick: () -> Unit,
    onImageClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    isExpanded: Boolean = false,
    instantCollapse: Boolean = false,
    comments: List<RedditComment> = emptyList(),
    isCommentsLoading: Boolean = false,
    commentsError: String? = null,
    onCollapse: () -> Unit = {},
    onRetry: () -> Unit = {}
) {
    val context = LocalContext.current
    val platformContext = LocalPlatformContext.current
    val hostView = LocalView.current
    val isUnread = !post.isRead
    var imageCenterY by remember(post.id) { mutableFloatStateOf(0f) }
    var imageHeightPx by remember(post.id) { mutableFloatStateOf(0f) }

    val surfaceColor by animateColorAsState(
        targetValue = if (isExpanded) RedditCardExpandedBg else RedditCardBg,
        animationSpec = tween(420),
        label = "redditCardSurface"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isExpanded -> FlussoColors.RedditPurpleLight.copy(alpha = 0.65f)
            isUnread -> FlussoColors.RedditPurpleLight.copy(alpha = 0.8f)
            else -> FlussoColors.RedditPurpleLight.copy(alpha = 0.25f)
        },
        animationSpec = tween(420),
        label = "redditCardBorder"
    )

    val formattedTime = remember(post.createdUtc) {
        val zone = ZoneId.systemDefault()
        val zdt = Instant.ofEpochMilli(post.createdUtc).atZone(zone)
        if (zdt.toLocalDate() == LocalDate.now(zone)) {
            RedditTimeFormatter.format(zdt)
        } else {
            RedditDateFormatter.format(zdt)
        }
    }
    val imageRequest = remember(post.imageUrl, platformContext) {
        post.imageUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(platformContext)
                .data(url)
                .precision(Precision.INEXACT)
                .build()
        }
    }

    Box(
        modifier = modifier.fillMaxWidth()
    ) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RedditCardShape)
            .drawBehind {
                drawRect(color = surfaceColor)
            }
            .border(
                width = if (!isExpanded && isUnread) 2.dp else 1.25.dp,
                color = borderColor,
                shape = RedditCardShape
            )
            .then(if (!isExpanded) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        // Ambient radial glow cached on GPU when expanded
        if (isExpanded) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .drawWithCache {
                        val primaryBrush = Brush.radialGradient(
                            colors = listOf(RedditGlowPrimary, Color.Transparent),
                            center = Offset(size.width * 0.14f, 0f),
                            radius = size.width * 0.72f
                        )
                        val secondaryBrush = Brush.radialGradient(
                            colors = listOf(RedditGlowSecondary, Color.Transparent),
                            center = Offset(size.width * 0.88f, size.height * 0.35f),
                            radius = size.width * 0.62f
                        )
                        onDrawBehind {
                            drawRect(brush = primaryBrush)
                            drawRect(brush = secondaryBrush)
                        }
                    }
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (imageRequest != null && post.imageUrl != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight()
                        .clip(RedditImageShape)
                        .background(Color.Black.copy(alpha = 0.3f))
                        .border(1.dp, Color.White.copy(alpha = 0.1f), RedditImageShape)
                        .then(if (isExpanded) Modifier.clickable { onImageClick(post.imageUrl) } else Modifier)
                        .onGloballyPositioned { coords ->
                            val height = coords.size.height.toFloat()
                            imageHeightPx = height
                            imageCenterY = coords.positionInRoot().y + height * 0.5f
                        }
                ) {
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = null,
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentHeight()
                            .graphicsLayer {
                                val viewportH = hostView.height.toFloat().coerceAtLeast(1f)
                                val travelRange = ((viewportH + imageHeightPx) * 0.5f).coerceAtLeast(1f)
                                val progress = ((imageCenterY - viewportH * 0.5f) / travelRange)
                                    .coerceIn(-1f, 1f)
                                // 12.5% max drift paired with 1.28x scale (+14% bleed) gives strong smooth parallax with zero gaps
                                val maxShift = imageHeightPx * 0.125f
                                scaleX = 1.28f
                                scaleY = 1.28f
                                translationY = -progress * maxShift
                            }
                    )
                }
            }

            // Header area (clickable to collapse when expanded)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = tween(durationMillis = 260))
                    .then(if (isExpanded) Modifier.clickable(onClick = onClick) else Modifier),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f, fill = !isExpanded)
                            .then(
                                if (isExpanded) {
                                    Modifier
                                        .clip(CircleShape)
                                        .background(FlussoColors.RedditPurple.copy(alpha = 0.22f))
                                        .border(1.dp, FlussoColors.RedditPurpleLight.copy(alpha = 0.45f), CircleShape)
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                } else {
                                    Modifier
                                }
                            ),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "r/${post.subredditName}",
                            color = FlussoColors.RedditPurpleLight,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "u/${post.author}",
                            color = FlussoColors.TextSecondary,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = formattedTime,
                            color = FlussoColors.TextMuted,
                            fontSize = 10.sp
                        )
                        if (isExpanded) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(FlussoColors.RedditPurple.copy(alpha = 0.22f))
                                    .border(1.dp, FlussoColors.RedditPurpleLight.copy(alpha = 0.45f), CircleShape)
                                    .clickable(onClick = onCollapse),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowUp,
                                    contentDescription = "Chiudi post",
                                    tint = Color(0xFFF3E8FF),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                Text(
                    text = post.title,
                    color = if (isExpanded) Color.White else FlussoColors.TextPrimary,
                    fontSize = if (isExpanded) 21.sp else 18.sp,
                    fontWeight = if (isExpanded) FontWeight.Black else FontWeight.SemiBold,
                    lineHeight = if (isExpanded) 26.sp else 23.sp,
                    modifier = if (isExpanded) {
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { BrowserHelper.openInAppBrowser(context, post.url) }
                    } else {
                        Modifier
                    }
                )
            }

            if (!isExpanded) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "↑",
                            color = FlussoColors.RedditPurpleLight,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = post.score.toString(),
                            color = FlussoColors.TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChatBubbleOutline,
                            contentDescription = null,
                            tint = FlussoColors.RedditPurpleLight,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = post.numComments.toString(),
                            color = FlussoColors.TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically(tween(340)) + fadeIn(tween(260)),
                exit = if (instantCollapse) ExitTransition.None else shrinkVertically(tween(220)) + fadeOut(tween(160))
            ) {
                InlineRedditContent(
                    post = post,
                    comments = comments,
                    isLoading = isCommentsLoading,
                    error = commentsError,
                    onRetry = onRetry,
                    onImageClick = onImageClick,
                    onCollapse = onCollapse
                )
            }
        }
    }

        if (!isExpanded && isUnread) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 16.dp)
                    .clip(CircleShape)
                    .background(FlussoColors.RedditPurpleDeep.copy(alpha = 0.92f))
                    .border(1.dp, FlussoColors.RedditPurpleLight, CircleShape)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "NEW",
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.2.sp
                )
            }
        }
    }
}
