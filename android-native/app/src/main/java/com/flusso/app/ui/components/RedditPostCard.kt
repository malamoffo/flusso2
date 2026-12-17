package com.flusso.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Precision
import com.flusso.app.data.model.RedditPostEntity
import com.flusso.app.ui.theme.FlussoColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val RedditCardShape = RoundedCornerShape(24.dp)
private val RedditImageShape = RoundedCornerShape(16.dp)
private val RedditCardBg = Color(0xFF1A0E28).copy(alpha = 0.78f)
private val RedditTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN)
private val RedditDateFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ITALIAN)

@Composable
fun RedditPostCard(
    post: RedditPostEntity,
    fontSize: String = "large",
    onClick: () -> Unit,
    onImageClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val platformContext = LocalPlatformContext.current
    val isUnread = !post.isRead
    val enterProgress = remember(post.id) { Animatable(0f) }

    LaunchedEffect(post.id) {
        enterProgress.snapTo(0f)
        enterProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
        )
    }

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
                .size(800, 450)
                .precision(Precision.INEXACT)
                .build()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val p = enterProgress.value
                alpha = 0.45f + (0.55f * p)
                translationY = (1f - p) * 14.dp.toPx()
            }
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RedditCardShape)
                .background(RedditCardBg)
                .border(
                    width = if (isUnread) 2.dp else 1.dp,
                    color = if (isUnread) {
                        FlussoColors.RedditPurpleLight.copy(alpha = 0.8f)
                    } else {
                        FlussoColors.RedditPurpleLight.copy(alpha = 0.25f)
                    },
                    shape = RedditCardShape
                )
                .clickable(onClick = onClick)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (imageRequest != null && post.imageUrl != null) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .heightIn(min = 180.dp, max = 320.dp)
                        .clip(RedditImageShape)
                        .background(Color.Black.copy(alpha = 0.3f))
                        .border(1.dp, Color.White.copy(alpha = 0.1f), RedditImageShape)
                        .clickable { onImageClick(post.imageUrl) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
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

                Text(
                    text = formattedTime,
                    color = FlussoColors.TextMuted,
                    fontSize = 10.sp
                )
            }

            Text(
                text = post.title,
                color = FlussoColors.TextPrimary,
                fontSize = if (fontSize == "large") 18.sp else 16.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 23.sp
            )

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

        if (isUnread) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 16.dp)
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
