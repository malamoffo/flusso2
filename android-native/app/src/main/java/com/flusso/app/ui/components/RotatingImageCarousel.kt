package com.flusso.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

@Composable
fun RotatingImageCarousel(
    urls: List<String>,
    intervalMs: Long = 4500L,
    onImageClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val sanitizedUrls = remember(urls) {
        urls.asSequence()
            .map { it.trim() }
            .filter { url ->
                if (url.isEmpty()) return@filter false
                val lower = url.lowercase()
                !lower.contains("favicon") &&
                    !lower.endsWith(".ico") &&
                    !lower.contains("pixel.gif") &&
                    !lower.contains("tracker") &&
                    !lower.contains("/sprite") &&
                    !lower.contains("doubleclick")
            }
            .distinct()
            .toList()
    }

    if (sanitizedUrls.isEmpty()) return

    var index by remember(sanitizedUrls) { mutableIntStateOf(0) }

    LaunchedEffect(sanitizedUrls) {
        if (sanitizedUrls.size <= 1) return@LaunchedEffect
        while (true) {
            delay(intervalMs)
            index = (index + 1) % sanitizedUrls.size
        }
    }

    val currentUrl = sanitizedUrls[index.coerceIn(0, sanitizedUrls.lastIndex)]

    Box(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.3f))
            .clickable { onImageClick(currentUrl) }
    ) {
        AnimatedContent(
            targetState = currentUrl,
            transitionSpec = { fadeIn(tween(600)) togetherWith fadeOut(tween(600)) },
            label = "carouselImage"
        ) { targetUrl ->
            AsyncImage(
                model = targetUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (sanitizedUrls.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                sanitizedUrls.forEachIndexed { i, _ ->
                    val isSelected = i == index
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .scale(if (isSelected) 1.15f else 1f)
                            .clip(CircleShape)
                            .background(if (isSelected) Color.White else Color.White.copy(alpha = 0.3f))
                            .clickable { index = i }
                    )
                }
            }
        }
    }
}
