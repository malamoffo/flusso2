package com.flusso.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.model.EvidenzaLevel
import com.flusso.app.ui.theme.FlussoColors
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val FavoriteBorderYellow = Color(0xFFFACC15)

@Composable
fun RssArticleCard(
    article: ArticleEntity,
    feedName: String,
    isSavedSection: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val holdProgress = remember(article.id) { Animatable(0f) }
    var longPressHandled by remember(article.id) { mutableStateOf(false) }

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

    val domain = remember(article.link) {
        runCatching { URI(article.link).host?.removePrefix("www.") }.getOrNull()
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 3.dp)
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
            .drawWithContent {
                drawContent()
                val progress = holdProgress.value
                if (progress > 0f) {
                    val strokePx = 3.5.dp.toPx()
                    val halfStroke = strokePx / 2f
                    val cornerPx = (24.dp.toPx() - halfStroke).coerceAtLeast(0f)
                    val borderPath = Path().apply {
                        addRoundRect(
                            RoundRect(
                                rect = Rect(
                                    left = halfStroke,
                                    top = halfStroke,
                                    right = size.width - halfStroke,
                                    bottom = size.height - halfStroke
                                ),
                                cornerRadius = CornerRadius(cornerPx, cornerPx)
                            )
                        )
                    }
                    val pathMeasure = PathMeasure()
                    pathMeasure.setPath(borderPath, false)
                    val segmentPath = Path()
                    pathMeasure.getSegment(
                        startDistance = 0f,
                        stopDistance = pathMeasure.length * progress.coerceIn(0f, 1f),
                        destination = segmentPath,
                        startWithMoveTo = true
                    )
                    drawPath(
                        path = segmentPath,
                        color = FavoriteBorderYellow.copy(alpha = 0.35f),
                        style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawPath(
                        path = segmentPath,
                        color = FavoriteBorderYellow,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }
            .pointerInput(article.id) {
                coroutineScope {
                    detectTapGestures(
                        onPress = {
                            longPressHandled = false
                            val holdJob = launch {
                                delay(70L)
                                holdProgress.snapTo(0f)
                                holdProgress.animateTo(
                                    targetValue = 1f,
                                    animationSpec = tween(durationMillis = 580, easing = LinearEasing)
                                )
                                longPressHandled = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onToggleFavorite()
                            }
                            tryAwaitRelease()
                            holdJob.cancel()
                            launch {
                                holdProgress.animateTo(
                                    targetValue = 0f,
                                    animationSpec = tween(durationMillis = 180)
                                )
                            }
                        },
                        onTap = {
                            if (!longPressHandled) {
                                onClick()
                            }
                        }
                    )
                }
            }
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

            // Title (default Large typography)
            Text(
                text = article.title,
                color = FlussoColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 23.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )

            // Snippet (default Large typography)
            if (!article.contentSnippet.isNullOrBlank()) {
                Text(
                    text = article.contentSnippet,
                    color = FlussoColors.TextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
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
