package com.flusso.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Precision
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.model.EvidenzaLevel
import com.flusso.app.ui.theme.FlussoColors
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val FavoriteBorderYellow = Color(0xFFFACC15)
private val CardShape = RoundedCornerShape(24.dp)
private val ImageShape = RoundedCornerShape(16.dp)
private val FaviconShape = RoundedCornerShape(3.dp)
private val NewDotColor = Color(0xFF67E8F9)
private val BassaBorderColor = Color(0xFF94A3B8)
private val TimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
private val DateFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.getDefault())

@Composable
fun RssArticleCard(
    article: ArticleEntity,
    feedName: String,
    isSavedSection: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    pulseAlphaProvider: () -> Float = { 1f }
) {
    val platformContext = LocalPlatformContext.current
    val haptics = LocalHapticFeedback.current
    val hostView = LocalView.current
    val holdProgress = remember(article.id) { Animatable(0f) }
    var longPressHandled by remember(article.id) { mutableStateOf(false) }
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnToggleFavorite by rememberUpdatedState(onToggleFavorite)
    var imageCenterY by remember(article.id) { mutableFloatStateOf(0f) }
    var imageHeightPx by remember(article.id) { mutableFloatStateOf(0f) }

    val borderPath = remember { Path() }
    val segmentPath = remember { Path() }
    val pathMeasure = remember { PathMeasure() }

    val isUnreadInInbox = !article.isRead && !isSavedSection

    val domain = remember(article.link) {
        runCatching { URI(article.link).host?.removePrefix("www.") }.getOrNull()
    }
    val formattedDate = remember(article.pubDate) {
        formatArticleDate(article.pubDate)
    }
    val upperFeedName = remember(feedName) {
        feedName.uppercase(Locale.ROOT)
    }
    val heroImageRequest = remember(article.imageUrl, platformContext) {
        article.imageUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(platformContext)
                .data(url)
                .precision(Precision.INEXACT)
                .build()
        }
    }
    val faviconRequest = remember(domain, platformContext) {
        domain?.takeIf { it.isNotBlank() }?.let { host ->
            ImageRequest.Builder(platformContext)
                .data("https://www.google.com/s2/favicons?domain=$host&sz=64")
                .size(64, 64)
                .precision(Precision.INEXACT)
                .build()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(if (isSavedSection) FlussoColors.SavedCardGlass else FlussoColors.InboxCardGlass)
            .drawWithContent {
                drawContent()

                val cornerPx = 24.dp.toPx()
                val borderWidthPx = if (isUnreadInInbox) 2.dp.toPx() else 1.dp.toPx()
                val halfBorder = borderWidthPx / 2f
                val borderColor = if (isUnreadInInbox) {
                    val alphaPulse = pulseAlphaProvider()
                    when (article.evidenza) {
                        EvidenzaLevel.ALTA -> FlussoColors.InboxBlueLight.copy(alpha = 0.80f * alphaPulse)
                        EvidenzaLevel.MEDIA -> FlussoColors.InboxCyan.copy(alpha = 0.70f * alphaPulse)
                        EvidenzaLevel.BASSA -> BassaBorderColor.copy(alpha = 0.50f * alphaPulse)
                    }
                } else if (isSavedSection) {
                    FlussoColors.SavedAmberWarm.copy(alpha = 0.28f)
                } else {
                    FlussoColors.InboxBlueLight.copy(alpha = 0.25f)
                }

                val insetCorner = (cornerPx - halfBorder).coerceAtLeast(0f)
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(halfBorder, halfBorder),
                    size = Size(size.width - borderWidthPx, size.height - borderWidthPx),
                    cornerRadius = CornerRadius(insetCorner, insetCorner),
                    style = Stroke(width = borderWidthPx)
                )

                val progress = holdProgress.value
                if (progress > 0f) {
                    val strokePx = 3.5.dp.toPx()
                    val halfStroke = strokePx / 2f
                    val progressCorner = (cornerPx - halfStroke).coerceAtLeast(0f)
                    borderPath.reset()
                    borderPath.addRoundRect(
                        RoundRect(
                            rect = Rect(
                                left = halfStroke,
                                top = halfStroke,
                                right = size.width - halfStroke,
                                bottom = size.height - halfStroke
                            ),
                            cornerRadius = CornerRadius(progressCorner, progressCorner)
                        )
                    )
                    pathMeasure.setPath(borderPath, false)
                    segmentPath.reset()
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
                                currentOnToggleFavorite()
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
                                currentOnClick()
                            }
                        }
                    )
                }
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Full uncropped hero image with subtle scroll parallax
            if (heroImageRequest != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight()
                        .clip(ImageShape)
                        .background(Color.Black.copy(alpha = 0.35f))
                        .border(1.dp, Color.White.copy(alpha = 0.1f), ImageShape)
                        .onGloballyPositioned { coords ->
                            val height = coords.size.height.toFloat()
                            imageHeightPx = height
                            imageCenterY = coords.positionInRoot().y + height * 0.5f
                        }
                ) {
                    AsyncImage(
                        model = heroImageRequest,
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
                                // 7.5% max drift paired with 1.17x scale (+8.5% bleed) gives visible smooth parallax with zero gaps
                                val maxShift = imageHeightPx * 0.075f
                                scaleX = 1.17f
                                scaleY = 1.17f
                                translationY = -progress * maxShift
                            }
                    )
                }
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
                    if (faviconRequest != null) {
                        AsyncImage(
                            model = faviconRequest,
                            contentDescription = null,
                            modifier = Modifier
                                .size(14.dp)
                                .clip(FaviconShape)
                        )
                    }
                    Text(
                        text = upperFeedName,
                        color = if (isSavedSection) FlussoColors.SavedAmberWarm else FlussoColors.InboxBlue,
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
                        text = formattedDate,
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
        if (isUnreadInInbox) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 16.dp)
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
                        .graphicsLayer { alpha = pulseAlphaProvider() }
                        .clip(CircleShape)
                        .background(NewDotColor)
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
    val zone = ZoneId.systemDefault()
    val zdt = Instant.ofEpochMilli(timestamp).atZone(zone)
    val isToday = zdt.toLocalDate() == LocalDate.now(zone)
    return if (isToday) TimeFormatter.format(zdt) else DateFormatter.format(zdt)
}
