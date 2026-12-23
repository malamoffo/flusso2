package com.flusso.app.ui.components

import android.annotation.SuppressLint
import android.app.Activity
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import com.flusso.app.util.BrowserHelper
import com.flusso.app.util.ExpressiveArticlePalette
import kotlinx.coroutines.delay
import java.util.Locale

private fun formatMillis(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

@Composable
fun InlineAudioPlayer(
    audioUrl: String,
    palette: ExpressiveArticlePalette,
    modifier: Modifier = Modifier
) {
    var mediaPlayer by remember(audioUrl) { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(audioUrl) { mutableStateOf(false) }
    var isPreparing by remember(audioUrl) { mutableStateOf(false) }
    var isPlaying by remember(audioUrl) { mutableStateOf(false) }
    var hasError by remember(audioUrl) { mutableStateOf(false) }
    var positionMs by remember(audioUrl) { mutableIntStateOf(0) }
    var durationMs by remember(audioUrl) { mutableIntStateOf(0) }

    DisposableEffect(audioUrl) {
        onDispose {
            runCatching {
                mediaPlayer?.stop()
                mediaPlayer?.release()
            }
            mediaPlayer = null
        }
    }

    LaunchedEffect(isPlaying, mediaPlayer) {
        while (isPlaying && mediaPlayer != null) {
            runCatching {
                positionMs = mediaPlayer?.currentPosition ?: 0
            }
            delay(350L)
        }
    }

    fun startOrToggle() {
        val current = mediaPlayer
        if (current != null && isPrepared) {
            if (isPlaying) {
                runCatching { current.pause() }
                isPlaying = false
            } else {
                runCatching { current.start() }
                isPlaying = true
            }
            return
        }
        if (isPreparing) return
        hasError = false
        isPreparing = true
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(audioUrl)
                setOnPreparedListener { player ->
                    isPreparing = false
                    isPrepared = true
                    durationMs = player.duration.coerceAtLeast(0)
                    player.start()
                    isPlaying = true
                }
                setOnCompletionListener {
                    isPlaying = false
                    positionMs = 0
                    runCatching { it.seekTo(0) }
                }
                setOnErrorListener { _, _, _ ->
                    isPreparing = false
                    isPlaying = false
                    hasError = true
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
        }.onFailure {
            isPreparing = false
            hasError = true
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(palette.primaryContainer)
            .border(1.dp, palette.outlineStrong, RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(palette.primary)
                    .clickable(onClick = ::startOrToggle),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isPreparing -> CircularProgressIndicator(
                        color = Color(0xFF0A0F1F),
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    isPlaying -> Icon(
                        imageVector = Icons.Rounded.Pause,
                        contentDescription = "Pausa",
                        tint = Color(0xFF0A0F1F),
                        modifier = Modifier.size(24.dp)
                    )
                    else -> Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Riproduci audio",
                        tint = Color(0xFF0A0F1F),
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = palette.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (hasError) "Impossibile riprodurre l'audio" else "Audio embedded",
                        color = palette.onPrimaryContainer,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (durationMs > 0) {
                        "${formatMillis(positionMs)} / ${formatMillis(durationMs)}"
                    } else if (isPreparing) {
                        "Caricamento..."
                    } else {
                        "Tocca per ascoltare"
                    },
                    color = palette.onPrimaryContainer.copy(alpha = 0.72f),
                    fontSize = 11.sp
                )
            }
        }

        if (isPrepared && durationMs > 0) {
            Slider(
                value = positionMs.coerceIn(0, durationMs).toFloat(),
                onValueChange = { pos ->
                    positionMs = pos.toInt()
                    runCatching { mediaPlayer?.seekTo(positionMs) }
                },
                valueRange = 0f..durationMs.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = palette.primary,
                    activeTrackColor = palette.primary,
                    inactiveTrackColor = palette.onPrimaryContainer.copy(alpha = 0.2f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun InlineVideoPlayer(
    videoUrl: String,
    posterUrl: String?,
    palette: ExpressiveArticlePalette,
    modifier: Modifier = Modifier
) {
    var activated by remember(videoUrl) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black)
            .border(1.dp, palette.outline, RoundedCornerShape(20.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (!activated) {
            if (!posterUrl.isNullOrBlank()) {
                AsyncImage(
                    model = posterUrl,
                    contentDescription = "Anteprima video",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.40f))
                    .clickable { activated = true },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(palette.primaryContainer)
                        .border(1.5.dp, palette.primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Riproduci video",
                        tint = palette.onPrimaryContainer,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
        } else {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        val controller = MediaController(ctx)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        setVideoURI(Uri.parse(videoUrl))
                        setOnPreparedListener { mp ->
                            mp.isLooping = false
                            start()
                        }
                    }
                },
                onRelease = { videoView ->
                    runCatching { videoView.stopPlayback() }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InlineEmbedPlayer(
    embedUrl: String,
    title: String,
    provider: String,
    isAudio: Boolean,
    palette: ExpressiveArticlePalette,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val youtubeVideoId = remember(embedUrl) { extractYouTubeVideoId(embedUrl) }
    val normalizedEmbedUrl = remember(embedUrl, youtubeVideoId) {
        if (youtubeVideoId != null) {
            "https://www.youtube-nocookie.com/embed/$youtubeVideoId?rel=0&playsinline=1&modestbranding=1&autoplay=0"
        } else {
            embedUrl
        }
    }
    val iframeHtml = remember(normalizedEmbedUrl, title, youtubeVideoId) {
        if (youtubeVideoId != null) {
            val safeTitle = title
                .replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
            """
            <!DOCTYPE html>
            <html>
            <head>
              <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
              <meta name="referrer" content="strict-origin-when-cross-origin">
              <style>
                html, body { margin: 0; padding: 0; width: 100%; height: 100%; background: #000; overflow: hidden; }
                iframe { width: 100%; height: 100%; border: 0; display: block; }
              </style>
            </head>
            <body>
              <iframe
                src="$normalizedEmbedUrl"
                title="$safeTitle"
                referrerpolicy="strict-origin-when-cross-origin"
                allow="accelerometer; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share; fullscreen"
                allowfullscreen>
              </iframe>
            </body>
            </html>
            """.trimIndent()
        } else {
            null
        }
    }

    val frameModifier = if (isAudio) {
        modifier
            .fillMaxWidth()
            .height(168.dp)
    } else {
        modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
    }

    Box(
        modifier = frameModifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black)
            .border(1.dp, palette.outlineStrong, RoundedCornerShape(20.dp)),
        contentAlignment = Alignment.Center
    ) {
        var webViewRef by remember { mutableStateOf<WebView?>(null) }
        var customView by remember { mutableStateOf<View?>(null) }
        var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

        DisposableEffect(normalizedEmbedUrl) {
            onDispose {
                runCatching {
                    customView?.let { view ->
                        (activity?.window?.decorView as? FrameLayout)?.removeView(view)
                    }
                    customViewCallback?.onCustomViewHidden()
                    webViewRef?.apply {
                        stopLoading()
                        onPause()
                        destroy()
                    }
                }
                webViewRef = null
            }
        }

        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(android.graphics.Color.BLACK)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            if (request?.isForMainFrame != true) return false
                            val targetUrl = request.url?.toString().orEmpty()
                            val targetHost = request.url?.host?.lowercase(Locale.ROOT).orEmpty()
                            val embedHost = runCatching { Uri.parse(normalizedEmbedUrl).host?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
                            val isSameEmbedHost = targetHost.isNotEmpty() && (
                                targetHost == embedHost ||
                                    targetHost == "flusso.app" ||
                                    targetHost.endsWith("youtube-nocookie.com") ||
                                    targetHost.endsWith("youtube.com")
                            )
                            if (isSameEmbedHost) {
                                return false
                            }
                            if (targetUrl.startsWith("https://") || targetUrl.startsWith("http://")) {
                                BrowserHelper.openInAppBrowser(ctx, targetUrl)
                            }
                            return true
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                            val decor = activity?.window?.decorView as? FrameLayout ?: return
                            if (customView != null) {
                                callback?.onCustomViewHidden()
                                return
                            }
                            customView = view
                            customViewCallback = callback
                            decor.addView(
                                view,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            )
                        }

                        override fun onHideCustomView() {
                            val decor = activity?.window?.decorView as? FrameLayout ?: return
                            customView?.let { decor.removeView(it) }
                            customView = null
                            customViewCallback?.onCustomViewHidden()
                            customViewCallback = null
                        }
                    }
                    if (iframeHtml != null) {
                        loadDataWithBaseURL("https://flusso.app/", iframeHtml, "text/html", "UTF-8", null)
                    } else {
                        loadUrl(normalizedEmbedUrl, mapOf("Referer" to "https://flusso.app/"))
                    }
                    webViewRef = this
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

private fun extractYouTubeVideoId(rawUrl: String): String? {
    val regex = Regex(
        """(?:youtube(?:-nocookie)?\.com/(?:embed/|v/|watch\?v=|shorts/)|youtu\.be/)([a-zA-Z0-9_-]{11})""",
        RegexOption.IGNORE_CASE
    )
    return regex.find(rawUrl)?.groupValues?.getOrNull(1)
}
