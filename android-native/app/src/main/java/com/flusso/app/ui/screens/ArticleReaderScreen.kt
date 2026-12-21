package com.flusso.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.flusso.app.data.model.ArticleContentEntity
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.repository.EmbeddedMediaAllowlist
import com.flusso.app.ui.components.InlineAudioPlayer
import com.flusso.app.ui.components.InlineEmbedPlayer
import com.flusso.app.ui.components.InlineVideoPlayer
import com.flusso.app.ui.theme.FlussoColors
import com.flusso.app.util.BrowserHelper
import com.flusso.app.util.ExpressiveArticlePalette
import com.flusso.app.util.FaviconPaletteExtractor
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil

private val ReaderDateFormatter = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ITALIAN)

internal sealed interface ReaderBlock {
    data class Heading(val level: Int, val text: String) : ReaderBlock
    data class Paragraph(val element: Element) : ReaderBlock
    data class Quote(val text: String) : ReaderBlock
    data class Image(val url: String, val caption: String? = null) : ReaderBlock
    data class Video(val url: String, val posterUrl: String? = null) : ReaderBlock
    data class Audio(val url: String) : ReaderBlock
    data class Embed(val url: String, val title: String, val provider: String, val isAudio: Boolean) : ReaderBlock
    data class Code(val code: String) : ReaderBlock
    data class ListItem(val text: String) : ReaderBlock
}

@Composable
fun ArticleReaderScreen(
    article: ArticleEntity,
    feedName: String,
    feedImageUrl: String?,
    fullContent: ArticleContentEntity?,
    isLoading: Boolean,
    hasPrev: Boolean,
    hasNext: Boolean,
    onClose: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToggleFavorite: () -> Unit,
    onImageClick: (String) -> Unit
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    LaunchedEffect(article.id) {
        scrollState.scrollTo(0)
    }

    val domain = remember(article.link) {
        runCatching { URI(article.link).host }.getOrNull().orEmpty()
    }

    var targetPalette by remember(domain) { mutableStateOf(FaviconPaletteExtractor.cachedOrSeed(domain)) }
    LaunchedEffect(domain) {
        if (domain.isNotBlank()) {
            targetPalette = FaviconPaletteExtractor.extractForDomain(context, domain)
        }
    }

    val surfaceColor by animateColorAsState(targetPalette.surface, tween(450), label = "m3Surface")
    val topBarColor by animateColorAsState(targetPalette.surfaceTopBar, tween(450), label = "m3TopBar")
    val primaryColor by animateColorAsState(targetPalette.primary, tween(450), label = "m3Primary")
    val primaryContainerColor by animateColorAsState(targetPalette.primaryContainer, tween(450), label = "m3PrimaryContainer")
    val onPrimaryContainerColor by animateColorAsState(targetPalette.onPrimaryContainer, tween(450), label = "m3OnPrimaryContainer")
    val secondaryColor by animateColorAsState(targetPalette.secondary, tween(450), label = "m3Secondary")
    val elevatedColor by animateColorAsState(targetPalette.surfaceElevated, tween(450), label = "m3Elevated")
    val outlineColor by animateColorAsState(targetPalette.outline, tween(450), label = "m3Outline")
    val outlineStrongColor by animateColorAsState(targetPalette.outlineStrong, tween(450), label = "m3OutlineStrong")
    val glowPrimaryColor by animateColorAsState(targetPalette.glowPrimary, tween(600), label = "m3GlowPrimary")
    val glowSecondaryColor by animateColorAsState(targetPalette.glowSecondary, tween(600), label = "m3GlowSecondary")
    val linkColor by animateColorAsState(targetPalette.link, tween(450), label = "m3Link")

    val animatedPalette = remember(
        targetPalette.seed,
        surfaceColor,
        topBarColor,
        primaryColor,
        primaryContainerColor,
        onPrimaryContainerColor,
        secondaryColor,
        targetPalette.tertiary,
        elevatedColor,
        outlineColor,
        outlineStrongColor,
        glowPrimaryColor,
        glowSecondaryColor,
        linkColor
    ) {
        ExpressiveArticlePalette(
            seed = targetPalette.seed,
            primary = primaryColor,
            primaryContainer = primaryContainerColor,
            onPrimaryContainer = onPrimaryContainerColor,
            secondary = secondaryColor,
            tertiary = targetPalette.tertiary,
            surface = surfaceColor,
            surfaceTopBar = topBarColor,
            surfaceElevated = elevatedColor,
            outline = outlineColor,
            outlineStrong = outlineStrongColor,
            glowPrimary = glowPrimaryColor,
            glowSecondary = glowSecondaryColor,
            link = linkColor
        )
    }

    val htmlSource = remember(fullContent, article) {
        fullContent?.contentHtml?.takeIf { it.isNotBlank() }
            ?: article.content?.takeIf { it.isNotBlank() }
            ?: ""
    }

    val blocks = remember(htmlSource, article.title) {
        parseReaderBlocks(htmlSource, article.title)
    }

    val heroImageUrl = remember(article, feedImageUrl, blocks) {
        buildList {
            article.imageUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
            blocks.filterIsInstance<ReaderBlock.Image>().forEach { img ->
                if (!contains(img.url)) add(img.url)
            }
            if (isEmpty() && !feedImageUrl.isNullOrBlank() && !feedImageUrl.contains("favicon", true)) {
                add(feedImageUrl)
            }
        }.firstOrNull()
    }

    val bodyBlocks = remember(blocks, heroImageUrl, article.imageUrl) {
        val coverUrls = listOfNotNull(heroImageUrl, article.imageUrl).filter { it.isNotBlank() }
        if (coverUrls.isEmpty()) {
            blocks
        } else {
            blocks.filterNot { block ->
                block is ReaderBlock.Image && coverUrls.any { cov -> isSameImageIdentity(block.url, cov) }
            }
        }
    }

    val wordCount = remember(fullContent, article) {
        val text = fullContent?.textContent?.takeIf { it.isNotBlank() }
            ?: article.contentSnippet
            ?: article.title
        text.trim().split(Regex("\\s+")).size
    }
    val readTimeMin = remember(wordCount) { ceil(wordCount / 200.0).toInt().coerceAtLeast(1) }

    val formattedDate = remember(article.pubDate) {
        ReaderDateFormatter.format(
            Instant.ofEpochMilli(article.pubDate).atZone(ZoneId.systemDefault())
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(surfaceColor)
    ) {
        // Material 3 Expressive ambient radial blooms tinted by the site favicon
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(glowPrimaryColor, Color.Transparent),
                        center = Offset(140f, 0f),
                        radius = 780f
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(glowSecondaryColor, Color.Transparent),
                        center = Offset(920f, 160f),
                        radius = 680f
                    )
                )
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // Sticky Expressive tinted reader top bar (Back + Prev/Next)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(topBarColor)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ReaderCircleButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Close article",
                    enabled = true,
                    containerColor = primaryContainerColor,
                    borderColor = outlineStrongColor,
                    tint = onPrimaryContainerColor,
                    onClick = onClose
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReaderCircleButton(
                        icon = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Previous article",
                        enabled = hasPrev,
                        containerColor = elevatedColor,
                        borderColor = outlineColor,
                        tint = onPrimaryContainerColor,
                        onClick = onPrev
                    )
                    ReaderCircleButton(
                        icon = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Next article",
                        enabled = hasNext,
                        containerColor = elevatedColor,
                        borderColor = outlineColor,
                        tint = onPrimaryContainerColor,
                        onClick = onNext
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = outlineColor)

            // Scrollable Article Body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding()
                    .padding(bottom = 84.dp)
            ) {
                heroImageUrl?.let { heroUrl ->
                    AsyncImage(
                        model = heroUrl,
                        contentDescription = article.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 10f)
                            .heightIn(max = 420.dp)
                            .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
                            .background(Color.Black.copy(alpha = 0.35f))
                            .border(0.75.dp, outlineColor, RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
                            .clickable { onImageClick(heroUrl) }
                    )
                    Spacer(modifier = Modifier.height(26.dp))
                } ?: Spacer(modifier = Modifier.height(18.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Expressive Source pill + Date
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(primaryContainerColor)
                                .border(1.dp, outlineStrongColor, CircleShape)
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (domain.isNotBlank()) {
                                AsyncImage(
                                    model = "https://www.google.com/s2/favicons?domain=$domain&sz=32",
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                )
                            }
                            Text(
                                text = feedName.uppercase(Locale.ROOT),
                                color = onPrimaryContainerColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.1.sp
                            )
                        }

                        Text(
                            text = formattedDate.uppercase(Locale.ITALIAN),
                            color = FlussoColors.TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.8.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Title (tapping opens original link in Custom Tabs)
                    Text(
                        text = article.title,
                        color = Color.White,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Black,
                        lineHeight = 32.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { BrowserHelper.openInAppBrowser(context, article.link) }
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "$readTimeMin MIN READ",
                        color = secondaryColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 2.sp
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    // Expressive Action Pills: Share + Favorite
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(elevatedColor)
                                .border(1.dp, outlineColor, CircleShape)
                                .clickable { BrowserHelper.shareArticle(context, article.title, article.link) }
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share article",
                                tint = onPrimaryContainerColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Condividi",
                                color = onPrimaryContainerColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (article.isFavorite) FlussoColors.SavedAmber.copy(alpha = 0.16f)
                                    else elevatedColor
                                )
                                .border(
                                    1.dp,
                                    if (article.isFavorite) FlussoColors.SavedAmber.copy(alpha = 0.48f)
                                    else outlineColor,
                                    CircleShape
                                )
                                .clickable(onClick = onToggleFavorite)
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (article.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                contentDescription = "Favorite",
                                tint = if (article.isFavorite) FlussoColors.SavedAmber else onPrimaryContainerColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (article.isFavorite) "Salvato" else "Salva",
                                color = if (article.isFavorite) FlussoColors.SavedAmber else onPrimaryContainerColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(22.dp))
                    HorizontalDivider(color = outlineColor)
                    Spacer(modifier = Modifier.height(20.dp))

                    if (isLoading) {
                        LinearProgressIndicator(
                            color = primaryColor,
                            trackColor = primaryContainerColor.copy(alpha = 0.4f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(CircleShape)
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }

                    if (bodyBlocks.isNotEmpty()) {
                        ReaderBlocksColumn(
                            bodyBlocks = bodyBlocks,
                            palette = animatedPalette,
                            onImageClick = onImageClick
                        )
                    } else if (!isLoading) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                tint = primaryColor.copy(alpha = 0.7f),
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = "Non è stato possibile caricare il contenuto completo dell'articolo.",
                                color = FlussoColors.TextSecondary,
                                textAlign = TextAlign.Center,
                                fontSize = 14.sp
                            )
                            Button(
                                onClick = { BrowserHelper.openInAppBrowser(context, article.link) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = primaryContainerColor
                                ),
                                shape = CircleShape
                            ) {
                                Text("Leggi l'articolo originale", color = onPrimaryContainerColor)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun InlineArticleContent(
    article: ArticleEntity,
    feedImageUrl: String?,
    fullContent: ArticleContentEntity?,
    isLoading: Boolean,
    palette: ExpressiveArticlePalette,
    hasCardHeroImage: Boolean,
    onToggleFavorite: () -> Unit,
    onImageClick: (String) -> Unit,
    onCollapse: () -> Unit
) {
    val context = LocalContext.current

    val htmlSource = remember(fullContent, article) {
        fullContent?.contentHtml?.takeIf { it.isNotBlank() }
            ?: article.content?.takeIf { it.isNotBlank() }
            ?: ""
    }

    val blocks = remember(htmlSource, article.title) {
        parseReaderBlocks(htmlSource, article.title)
    }

    val extractedHeroImage = remember(hasCardHeroImage, article, feedImageUrl, blocks) {
        if (hasCardHeroImage) {
            article.imageUrl
        } else {
            buildList {
                article.imageUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
                blocks.filterIsInstance<ReaderBlock.Image>().forEach { img ->
                    if (!contains(img.url)) add(img.url)
                }
                if (isEmpty() && !feedImageUrl.isNullOrBlank() && !feedImageUrl.contains("favicon", true)) {
                    add(feedImageUrl)
                }
            }.firstOrNull()
        }
    }

    val bodyBlocks = remember(blocks, extractedHeroImage, article.imageUrl) {
        val coverUrls = listOfNotNull(extractedHeroImage, article.imageUrl).filter { it.isNotBlank() }
        if (coverUrls.isEmpty()) {
            blocks
        } else {
            blocks.filterNot { block ->
                block is ReaderBlock.Image && coverUrls.any { cov -> isSameImageIdentity(block.url, cov) }
            }
        }
    }

    val wordCount = remember(fullContent, article) {
        val text = fullContent?.textContent?.takeIf { it.isNotBlank() }
            ?: article.contentSnippet
            ?: article.title
        text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.size
    }
    val readTimeMin = remember(wordCount) { ceil(wordCount / 200.0).toInt().coerceAtLeast(1) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Metadata + compact Expressive action pills row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "$readTimeMin MIN READ",
                color = palette.secondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.6.sp
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.surfaceElevated)
                        .border(1.dp, palette.outline, CircleShape)
                        .clickable { BrowserHelper.shareArticle(context, article.title, article.link) }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Condividi",
                        tint = palette.onPrimaryContainer,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Condividi",
                        color = palette.onPrimaryContainer,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (article.isFavorite) FlussoColors.SavedAmber.copy(alpha = 0.16f)
                            else palette.surfaceElevated
                        )
                        .border(
                            1.dp,
                            if (article.isFavorite) FlussoColors.SavedAmber.copy(alpha = 0.48f)
                            else palette.outline,
                            CircleShape
                        )
                        .clickable(onClick = onToggleFavorite)
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (article.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = "Preferito",
                        tint = if (article.isFavorite) FlussoColors.SavedAmber else palette.onPrimaryContainer,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (article.isFavorite) "Salvato" else "Salva",
                        color = if (article.isFavorite) FlussoColors.SavedAmber else palette.onPrimaryContainer,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(palette.surfaceElevated)
                        .border(1.dp, palette.outline, CircleShape)
                        .clickable { BrowserHelper.openInAppBrowser(context, article.link) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "Apri articolo originale",
                        tint = palette.onPrimaryContainer,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        if (!hasCardHeroImage && !extractedHeroImage.isNullOrBlank()) {
            AsyncImage(
                model = extractedHeroImage,
                contentDescription = article.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.3f))
                    .border(0.75.dp, palette.outline, RoundedCornerShape(16.dp))
                    .clickable { onImageClick(extractedHeroImage) }
            )
        }

        HorizontalDivider(color = palette.outlineStrong.copy(alpha = 0.55f))

        if (isLoading) {
            LinearProgressIndicator(
                color = palette.primary,
                trackColor = palette.primaryContainer.copy(alpha = 0.4f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(CircleShape)
            )
        }

        if (bodyBlocks.isNotEmpty()) {
            ReaderBlocksColumn(
                bodyBlocks = bodyBlocks,
                palette = palette,
                onImageClick = onImageClick
            )
        } else if (!isLoading) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Description,
                    contentDescription = null,
                    tint = palette.primary.copy(alpha = 0.7f),
                    modifier = Modifier.size(40.dp)
                )
                Text(
                    text = "Non è stato possibile caricare il contenuto completo dell'articolo.",
                    color = FlussoColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    fontSize = 13.sp
                )
                Button(
                    onClick = { BrowserHelper.openInAppBrowser(context, article.link) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primaryContainer
                    ),
                    shape = CircleShape
                ) {
                    Text(
                        "Leggi l'articolo originale",
                        color = palette.onPrimaryContainer,
                        fontSize = 12.sp
                    )
                }
            }
        }

        HorizontalDivider(color = palette.outline.copy(alpha = 0.6f))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(palette.primaryContainer)
                .border(1.dp, palette.outlineStrong, CircleShape)
                .clickable(onClick = onCollapse)
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowUp,
                contentDescription = "Chiudi articolo",
                tint = palette.onPrimaryContainer,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text(
                text = "CHIUDI ARTICOLO",
                color = palette.onPrimaryContainer,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            )
        }
    }
}

@Composable
internal fun ReaderBlocksColumn(
    bodyBlocks: List<ReaderBlock>,
    palette: ExpressiveArticlePalette,
    onImageClick: (String) -> Unit
) {
    val context = LocalContext.current
    val bodySize = 16.sp
    val bodyLineHeight = 27.sp

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        bodyBlocks.forEach { block ->
            when (block) {
                is ReaderBlock.Heading -> {
                    Text(
                        text = block.text,
                        color = Color.White,
                        fontSize = when (block.level) {
                            1 -> 22.sp
                            2 -> 19.sp
                            else -> 17.sp
                        },
                        fontWeight = FontWeight.Black,
                        lineHeight = 25.sp,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                is ReaderBlock.Paragraph -> {
                    val annotated = remember(block.element, palette.link, palette.primary) {
                        buildAnnotatedParagraph(
                            element = block.element,
                            linkColor = palette.link,
                            codeColor = palette.primary
                        ) { url ->
                            BrowserHelper.openInAppBrowser(context, url)
                        }
                    }
                    if (annotated.text.any { !it.isWhitespace() }) {
                        Text(
                            text = annotated,
                            color = Color(0xFFEAECEF),
                            fontSize = bodySize,
                            lineHeight = bodyLineHeight
                        )
                    }
                }
                is ReaderBlock.Quote -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp))
                            .background(palette.primaryContainer)
                            .border(
                                width = 3.dp,
                                color = palette.primary,
                                shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = block.text,
                            color = palette.onPrimaryContainer,
                            fontSize = 16.sp,
                            fontStyle = FontStyle.Italic,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 25.sp
                        )
                    }
                }
                is ReaderBlock.Image -> {
                    AsyncImage(
                        model = block.url,
                        contentDescription = block.caption,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.3f))
                            .clickable { onImageClick(block.url) }
                    )
                }
                is ReaderBlock.Video -> {
                    InlineVideoPlayer(
                        videoUrl = block.url,
                        posterUrl = block.posterUrl,
                        palette = palette
                    )
                }
                is ReaderBlock.Audio -> {
                    InlineAudioPlayer(
                        audioUrl = block.url,
                        palette = palette
                    )
                }
                is ReaderBlock.Embed -> {
                    InlineEmbedPlayer(
                        embedUrl = block.url,
                        title = block.title,
                        provider = block.provider,
                        isAudio = block.isAudio,
                        palette = palette
                    )
                }
                is ReaderBlock.Code -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(1.dp, palette.outline, RoundedCornerShape(16.dp))
                            .padding(14.dp)
                    ) {
                        Text(
                            text = block.code,
                            color = palette.onPrimaryContainer,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            lineHeight = 20.sp
                        )
                    }
                }
                is ReaderBlock.ListItem -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("•", color = palette.primary, fontSize = bodySize)
                        Text(
                            text = block.text,
                            color = Color(0xFFEAECEF),
                            fontSize = bodySize,
                            lineHeight = bodyLineHeight
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderCircleButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    containerColor: Color,
    borderColor: Color,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .alpha(if (enabled) 1f else 0.3f)
            .shadow(8.dp, CircleShape)
            .clip(CircleShape)
            .background(containerColor)
            .border(1.dp, borderColor, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
    }
}

private val ReaderDirtyCharsRegex = Regex(
    """[\u200B-\u200F\u202A-\u202E\u2066-\u2069\uFEFF\u00AD\uFFFC\uFFFD\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]"""
)
private val ReaderUnicodeSpacesRegex = Regex("""[\u00A0\u1680\u2000-\u200A\u202F\u205F\u3000]""")
private val ReaderWhitespaceRunRegex = Regex("""\s+""")

private fun cleanReaderText(raw: String): String = raw
    .replace(ReaderDirtyCharsRegex, "")
    .replace(ReaderUnicodeSpacesRegex, " ")
    .replace(ReaderWhitespaceRunRegex, " ")
    .trim()

private fun cleanInlineSegment(raw: String): String = raw
    .replace(ReaderDirtyCharsRegex, "")
    .replace(ReaderUnicodeSpacesRegex, " ")
    .replace(ReaderWhitespaceRunRegex, " ")

private fun cleanCodeText(raw: String): String = raw
    .replace(ReaderDirtyCharsRegex, "")
    .replace(ReaderUnicodeSpacesRegex, " ")
    .trim('\r', '\n', ' ', '\t')

private fun isHttpUrl(url: String): Boolean =
    url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

internal fun parseReaderBlocks(html: String, articleTitle: String): List<ReaderBlock> {
    if (html.isBlank()) return emptyList()
    val doc = Jsoup.parseBodyFragment(html)
    doc.select("script, style, svg, button, input, select, textarea, nav, aside, footer, header, [hidden], [aria-hidden=true], .sr-only, .visually-hidden").remove()

    val normalizedTitle = cleanReaderText(articleTitle)
    val blocks = mutableListOf<ReaderBlock>()

    fun emitMedia(el: Element): Boolean {
        return when (el.tagName().lowercase(Locale.ROOT)) {
            "video" -> {
                val src = el.attr("src").trim().ifEmpty { el.selectFirst("source[src]")?.attr("src")?.trim().orEmpty() }
                if (isHttpUrl(src)) {
                    val poster = el.attr("poster").trim().takeIf { isHttpUrl(it) }
                    blocks += ReaderBlock.Video(src, poster)
                    true
                } else false
            }
            "audio" -> {
                val src = el.attr("src").trim().ifEmpty { el.selectFirst("source[src]")?.attr("src")?.trim().orEmpty() }
                if (isHttpUrl(src)) {
                    blocks += ReaderBlock.Audio(src)
                    true
                } else false
            }
            "iframe" -> {
                val rawSrc = el.attr("src").trim()
                val embed = EmbeddedMediaAllowlist.normalize(rawSrc) ?: return false
                val title = cleanReaderText(el.attr("title"))
                blocks += ReaderBlock.Embed(
                    url = embed.src,
                    title = title,
                    provider = el.attr("data-embed-provider").ifBlank { embed.provider },
                    isAudio = embed.kind == "audio"
                )
                true
            }
            else -> false
        }
    }

    fun walk(element: Element) {
        for (child in element.children()) {
            val tag = child.tagName().lowercase(Locale.ROOT)
            when (tag) {
                "h1" -> cleanReaderText(child.text())
                    .takeIf { it.isNotEmpty() && !it.equals(normalizedTitle, ignoreCase = true) }
                    ?.let { blocks += ReaderBlock.Heading(1, it) }
                "h2" -> cleanReaderText(child.text())
                    .takeIf { it.isNotEmpty() && !it.equals(normalizedTitle, ignoreCase = true) }
                    ?.let { blocks += ReaderBlock.Heading(2, it) }
                "h3", "h4" -> cleanReaderText(child.text())
                    .takeIf { it.isNotEmpty() }
                    ?.let { blocks += ReaderBlock.Heading(3, it) }
                "blockquote" -> cleanReaderText(child.text())
                    .takeIf { it.isNotEmpty() }
                    ?.let { blocks += ReaderBlock.Quote(it) }
                "pre" -> cleanCodeText(child.wholeText())
                    .takeIf { it.isNotEmpty() }
                    ?.let { blocks += ReaderBlock.Code(it) }
                "video", "audio", "iframe" -> emitMedia(child)
                "img" -> {
                    val src = child.attr("src").trim()
                    if (isHttpUrl(src)) {
                        blocks += ReaderBlock.Image(src, cleanReaderText(child.attr("alt")).ifEmpty { null })
                    }
                }
                "figure" -> {
                    val mediaEl = child.selectFirst("video, audio, iframe")
                    if (mediaEl != null) {
                        emitMedia(mediaEl)
                    } else {
                        val img = child.selectFirst("img")
                        val src = img?.attr("src")?.trim().orEmpty()
                        if (isHttpUrl(src)) {
                            val cap = child.selectFirst("figcaption")?.text()?.let(::cleanReaderText)?.ifEmpty { null }
                            blocks += ReaderBlock.Image(src, cap)
                        }
                    }
                }
                "li" -> {
                    child.select("img").forEach { img ->
                        val src = img.attr("src").trim()
                        if (isHttpUrl(src)) blocks += ReaderBlock.Image(src, cleanReaderText(img.attr("alt")).ifEmpty { null })
                    }
                    child.select("video, audio, iframe").forEach(::emitMedia)
                    val text = cleanReaderText(child.text())
                    val isOnlyNoise = text.isEmpty() || (text.length <= 2 && text.all { !it.isLetterOrDigit() })
                    if (!isOnlyNoise) {
                        blocks += ReaderBlock.ListItem(text)
                    }
                }
                "p" -> {
                    child.select("img").forEach { img ->
                        val src = img.attr("src").trim()
                        if (isHttpUrl(src)) blocks += ReaderBlock.Image(src, cleanReaderText(img.attr("alt")).ifEmpty { null })
                    }
                    child.select("video, audio, iframe").forEach(::emitMedia)
                    if (cleanReaderText(child.text()).isNotEmpty()) {
                        blocks += ReaderBlock.Paragraph(child)
                    }
                }
                else -> walk(child)
            }
        }
    }

    walk(doc.body())
    if (blocks.isEmpty()) {
        val plain = cleanReaderText(doc.body().text())
        if (plain.isNotEmpty()) {
            blocks += ReaderBlock.Paragraph(doc.body())
        }
    }
    return blocks
}

internal fun buildAnnotatedParagraph(
    element: Element,
    linkColor: Color,
    codeColor: Color,
    onLinkClick: (String) -> Unit
) = buildAnnotatedString {
    var hasEmittedContent = false
    var pendingSpace = false
    var pendingNewline = false

    fun flushPending(forNewline: Boolean) {
        if (!hasEmittedContent) {
            pendingSpace = false
            pendingNewline = false
            return
        }
        if (forNewline) {
            append('\n')
            pendingNewline = false
            pendingSpace = false
        } else if (pendingNewline) {
            append('\n')
            pendingNewline = false
            pendingSpace = false
        } else if (pendingSpace) {
            append(' ')
            pendingSpace = false
        }
    }

    fun appendCleanedText(raw: String) {
        val normalized = cleanInlineSegment(raw)
        if (normalized.isEmpty()) return
        val startsWithSpace = normalized.first() == ' '
        val endsWithSpace = normalized.last() == ' '
        val core = normalized.trim()
        if (core.isEmpty()) {
            if (hasEmittedContent && !pendingNewline) pendingSpace = true
            return
        }
        if (startsWithSpace && hasEmittedContent && !pendingNewline) {
            pendingSpace = true
        }
        flushPending(forNewline = false)
        append(core)
        hasEmittedContent = true
        if (endsWithSpace) {
            pendingSpace = true
        }
    }

    fun appendNode(node: Node) {
        when (node) {
            is TextNode -> appendCleanedText(node.wholeText)
            is Element -> {
                when (node.tagName().lowercase(Locale.ROOT)) {
                    "img", "video", "audio", "iframe", "script", "style", "svg", "button", "input", "noscript" -> Unit
                    "a" -> {
                        val href = node.attr("href").trim()
                        val linkHasVisibleText = cleanReaderText(node.text()).isNotEmpty()
                        if (isHttpUrl(href) && linkHasVisibleText) {
                            withLink(
                                LinkAnnotation.Clickable(
                                    tag = href,
                                    styles = TextLinkStyles(
                                        style = SpanStyle(
                                            color = linkColor,
                                            textDecoration = TextDecoration.Underline
                                        )
                                    ),
                                    linkInteractionListener = { onLinkClick(href) }
                                )
                            ) {
                                node.childNodes().forEach(::appendNode)
                            }
                        } else if (linkHasVisibleText) {
                            node.childNodes().forEach(::appendNode)
                        }
                    }
                    "strong", "b" -> withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Color.White)) {
                        node.childNodes().forEach(::appendNode)
                    }
                    "em", "i" -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        node.childNodes().forEach(::appendNode)
                    }
                    "code" -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = codeColor)) {
                        node.childNodes().forEach(::appendNode)
                    }
                    "br" -> {
                        if (hasEmittedContent) {
                            pendingNewline = true
                            pendingSpace = false
                        }
                    }
                    else -> node.childNodes().forEach(::appendNode)
                }
            }
        }
    }

    element.childNodes().forEach(::appendNode)
}

private fun imageSignature(rawUrl: String): Triple<String, String, String> {
    val exact = rawUrl.trim().lowercase(Locale.ROOT)
    return runCatching {
        val uri = URI(rawUrl.trim())
        val host = (uri.host ?: "").lowercase(Locale.ROOT).removePrefix("www.")
        val path = (uri.path ?: "").lowercase(Locale.ROOT).trimEnd('/')
        val base = path.substringAfterLast('/')
        val stem = base
            .replace(Regex("""-\d+x\d+(?=\.[a-z0-9]+$)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\.[a-z0-9]+$""", RegexOption.IGNORE_CASE), "")
        val genericStems = setOf("image", "photo", "cover", "thumb", "thumbnail", "default", "banner", "featured")
        val normalizedStem = if (stem.length >= 10 && stem !in genericStems) stem else ""
        Triple(exact, "$host$path", normalizedStem)
    }.getOrElse { Triple(exact, exact, "") }
}

internal fun isSameImageIdentity(a: String, b: String): Boolean {
    val (ea, pa, sa) = imageSignature(a)
    val (eb, pb, sb) = imageSignature(b)
    return ea == eb || (pa.isNotEmpty() && pa == pb) || (sa.isNotEmpty() && sa == sb)
}
