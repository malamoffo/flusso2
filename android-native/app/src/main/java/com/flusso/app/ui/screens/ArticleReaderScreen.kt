package com.flusso.app.ui.screens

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
import com.flusso.app.ui.theme.FlussoColors
import com.flusso.app.util.BrowserHelper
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

private sealed interface ReaderBlock {
    data class Heading(val level: Int, val text: String) : ReaderBlock
    data class Paragraph(val element: Element) : ReaderBlock
    data class Quote(val text: String) : ReaderBlock
    data class Image(val url: String, val caption: String? = null) : ReaderBlock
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
    fontSize: String = "large",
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
            .background(Color(0xF50E182E))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Sticky opaque sapphire glass reader top bar (Back + Prev/Next)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xF5101C36))
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ReaderCircleButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Close article",
                    enabled = true,
                    onClick = onClose
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReaderCircleButton(
                        icon = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Previous article",
                        enabled = hasPrev,
                        onClick = onPrev
                    )
                    ReaderCircleButton(
                        icon = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Next article",
                        enabled = hasNext,
                        onClick = onNext
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = FlussoColors.InboxBlueLight.copy(alpha = 0.20f))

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
                            .background(Color.Black.copy(alpha = 0.35f))
                            .border(0.5.dp, FlussoColors.InboxBlue.copy(alpha = 0.25f))
                            .clickable { onImageClick(heroUrl) }
                    )
                    Spacer(modifier = Modifier.height(28.dp))
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Source pill + Date
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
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
                                color = FlussoColors.InboxIndigoLight,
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
                        fontSize = if (fontSize == "large") 28.sp else 24.sp,
                        fontWeight = FontWeight.Black,
                        lineHeight = if (fontSize == "large") 32.sp else 28.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { BrowserHelper.openInAppBrowser(context, article.link) }
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "$readTimeMin MIN READ",
                        color = FlussoColors.TextMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 2.sp
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    // Action icons: Share + Favorite
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(32.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Share article",
                            tint = FlussoColors.TextMuted,
                            modifier = Modifier
                                .size(22.dp)
                                .clickable { BrowserHelper.shareArticle(context, article.title, article.link) }
                        )
                        Icon(
                            imageVector = if (article.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = "Favorite",
                            tint = if (article.isFavorite) FlussoColors.SavedAmber else FlussoColors.TextMuted,
                            modifier = Modifier
                                .size(24.dp)
                                .clickable(onClick = onToggleFavorite)
                        )
                    }

                    Spacer(modifier = Modifier.height(22.dp))
                    HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                    Spacer(modifier = Modifier.height(20.dp))

                    if (isLoading) {
                        LinearProgressIndicator(
                            color = FlussoColors.InboxIndigo,
                            trackColor = Color.White.copy(alpha = 0.06f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(CircleShape)
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }

                    if (bodyBlocks.isNotEmpty()) {
                        val bodySize = if (fontSize == "large") 17.sp else 15.sp
                        val bodyLineHeight = if (fontSize == "large") 30.sp else 26.sp

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            bodyBlocks.forEach { block ->
                                when (block) {
                                    is ReaderBlock.Heading -> {
                                        Text(
                                            text = block.text,
                                            color = Color.White,
                                            fontSize = when (block.level) {
                                                1 -> 24.sp
                                                2 -> 21.sp
                                                else -> 18.sp
                                            },
                                            fontWeight = FontWeight.Black,
                                            lineHeight = 28.sp,
                                            modifier = Modifier.padding(top = 8.dp)
                                        )
                                    }
                                    is ReaderBlock.Paragraph -> {
                                        val annotated = remember(block.element) {
                                            buildAnnotatedParagraph(block.element) { url ->
                                                BrowserHelper.openInAppBrowser(context, url)
                                            }
                                        }
                                        if (annotated.text.any { !it.isWhitespace() }) {
                                            Text(
                                                text = annotated,
                                                color = Color(0xFFE5E7EB),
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
                                                .background(Color.White.copy(alpha = 0.04f))
                                                .border(
                                                    width = 4.dp,
                                                    color = FlussoColors.InboxIndigo,
                                                    shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
                                                )
                                                .padding(horizontal = 20.dp, vertical = 18.dp)
                                        ) {
                                            Text(
                                                text = block.text,
                                                color = FlussoColors.TextPrimary,
                                                fontSize = 18.sp,
                                                fontStyle = FontStyle.Italic,
                                                fontWeight = FontWeight.Medium,
                                                lineHeight = 28.sp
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
                                                .heightIn(max = 460.dp)
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(Color.Black.copy(alpha = 0.3f))
                                                .clickable { onImageClick(block.url) }
                                        )
                                    }
                                    is ReaderBlock.Code -> {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(Color.White.copy(alpha = 0.05f))
                                                .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                                                .padding(14.dp)
                                        ) {
                                            Text(
                                                text = block.code,
                                                color = Color(0xFFD1D5DB),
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
                                            Text("•", color = FlussoColors.InboxIndigoLight, fontSize = bodySize)
                                            Text(
                                                text = block.text,
                                                color = Color(0xFFE5E7EB),
                                                fontSize = bodySize,
                                                lineHeight = bodyLineHeight
                                            )
                                        }
                                    }
                                }
                            }
                        }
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
                                tint = FlussoColors.TextMuted,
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
                                    containerColor = FlussoColors.InboxIndigo.copy(alpha = 0.3f)
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Leggi l'articolo originale", color = FlussoColors.InboxIndigoLight)
                            }
                        }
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
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .alpha(if (enabled) 1f else 0.3f)
            .shadow(8.dp, CircleShape)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color(0xFFE5E7EB),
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

private fun parseReaderBlocks(html: String, articleTitle: String): List<ReaderBlock> {
    if (html.isBlank()) return emptyList()
    val doc = Jsoup.parseBodyFragment(html)
    doc.select("script, style, svg, button, input, select, textarea, nav, aside, footer, header, [hidden], [aria-hidden=true], .sr-only, .visually-hidden").remove()

    val normalizedTitle = cleanReaderText(articleTitle)
    val blocks = mutableListOf<ReaderBlock>()

    fun walk(element: Element) {
        for (child in element.children()) {
            when (child.tagName().lowercase(Locale.ROOT)) {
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
                "img" -> {
                    val src = child.attr("src").trim()
                    if (src.startsWith("http")) {
                        blocks += ReaderBlock.Image(src, cleanReaderText(child.attr("alt")).ifEmpty { null })
                    }
                }
                "figure" -> {
                    val img = child.selectFirst("img")
                    val src = img?.attr("src")?.trim().orEmpty()
                    if (src.startsWith("http")) {
                        val cap = child.selectFirst("figcaption")?.text()?.let(::cleanReaderText)?.ifEmpty { null }
                        blocks += ReaderBlock.Image(src, cap)
                    }
                }
                "li" -> {
                    child.select("img").forEach { img ->
                        val src = img.attr("src").trim()
                        if (src.startsWith("http")) blocks += ReaderBlock.Image(src, cleanReaderText(img.attr("alt")).ifEmpty { null })
                    }
                    val text = cleanReaderText(child.text())
                    val isOnlyNoise = text.isEmpty() || (text.length <= 2 && text.all { !it.isLetterOrDigit() })
                    if (!isOnlyNoise) {
                        blocks += ReaderBlock.ListItem(text)
                    }
                }
                "p" -> {
                    child.select("img").forEach { img ->
                        val src = img.attr("src").trim()
                        if (src.startsWith("http")) blocks += ReaderBlock.Image(src, cleanReaderText(img.attr("alt")).ifEmpty { null })
                    }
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

private fun buildAnnotatedParagraph(element: Element, onLinkClick: (String) -> Unit) = buildAnnotatedString {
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
                    "img", "script", "style", "svg", "button", "input", "noscript" -> Unit
                    "a" -> {
                        val href = node.attr("href").trim()
                        val linkHasVisibleText = cleanReaderText(node.text()).isNotEmpty()
                        if (href.startsWith("http") && linkHasVisibleText) {
                            withLink(
                                LinkAnnotation.Clickable(
                                    tag = href,
                                    styles = TextLinkStyles(
                                        style = SpanStyle(
                                            color = FlussoColors.InboxBlue,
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
                    "code" -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = FlussoColors.InboxIndigoLight)) {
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

private fun isSameImageIdentity(a: String, b: String): Boolean {
    val (ea, pa, sa) = imageSignature(a)
    val (eb, pb, sb) = imageSignature(b)
    return ea == eb || (pa.isNotEmpty() && pa == pb) || (sa.isNotEmpty() && sa == sb)
}
