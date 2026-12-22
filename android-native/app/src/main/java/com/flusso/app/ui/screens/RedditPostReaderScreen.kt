package com.flusso.app.ui.screens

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.flusso.app.data.model.RedditPostEntity
import com.flusso.app.data.repository.RedditComment
import com.flusso.app.data.repository.RedditRepository
import com.flusso.app.ui.theme.FlussoColors
import com.flusso.app.util.BrowserHelper
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

@Composable
internal fun InlineRedditContent(
    post: RedditPostEntity,
    comments: List<RedditComment>,
    isLoading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onImageClick: (String) -> Unit,
    onCollapse: () -> Unit
) {
    val context = LocalContext.current

    val totalComments = remember(comments) {
        fun countAll(list: List<RedditComment>): Int = list.sumOf { 1 + countAll(it.replies) }
        countAll(comments)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Score & Comment count summary bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(FlussoColors.RedditPurple.copy(alpha = 0.12f))
                .border(1.dp, FlussoColors.RedditPurpleLight.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("↑", color = FlussoColors.RedditPurpleLight, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(post.score.toString(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChatBubbleOutline,
                    contentDescription = null,
                    tint = FlussoColors.RedditPurpleLight,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "${max(post.numComments, totalComments)} Commenti",
                    color = Color(0xFFE5E7EB),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        if (!post.selftextHtml.isNullOrBlank()) {
            val annotatedSelftext = remember(post.selftextHtml, post.imageUrl, post.url) {
                htmlToAnnotatedText(
                    html = post.selftextHtml,
                    heroImageUrl = post.imageUrl,
                    postUrl = post.url,
                    onLinkClick = { url -> BrowserHelper.openInAppBrowser(context, url) }
                )
            }
            if (annotatedSelftext.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.035f))
                        .border(1.dp, FlussoColors.RedditPurpleLight.copy(alpha = 0.2f), RoundedCornerShape(16.dp))
                        .padding(14.dp)
                ) {
                    Text(
                        text = annotatedSelftext,
                        color = Color(0xFFE5E7EB),
                        fontSize = 15.sp,
                        lineHeight = 23.sp
                    )
                }
            }
        }

        HorizontalDivider(color = FlussoColors.RedditPurpleLight.copy(alpha = 0.35f))

        if (isLoading) {
            LinearProgressIndicator(
                color = FlussoColors.RedditPurpleLight,
                trackColor = FlussoColors.RedditPurple.copy(alpha = 0.25f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(CircleShape)
            )
        }

        when {
            isLoading && comments.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = FlussoColors.RedditPurpleLight,
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp
                    )
                }
            }
            error != null -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(text = error, color = FlussoColors.ErrorRed, fontSize = 13.sp)
                    Text(
                        text = "Riprova",
                        color = FlussoColors.RedditPurpleLight,
                        fontSize = 12.sp,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable(onClick = onRetry)
                    )
                }
            }
            comments.isEmpty() -> {
                Text(
                    text = "Nessun commento ancora.",
                    color = FlussoColors.TextMuted,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp)
                )
            }
            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    comments.forEach { comment ->
                        CommentNode(
                            comment = comment,
                            depth = 0,
                            parentAuthor = null,
                            onImageClick = onImageClick,
                            onLinkClick = { BrowserHelper.openInAppBrowser(context, it) }
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = FlussoColors.RedditPurpleLight.copy(alpha = 0.22f))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(FlussoColors.RedditPurple.copy(alpha = 0.22f))
                .border(1.dp, FlussoColors.RedditPurpleLight.copy(alpha = 0.45f), CircleShape)
                .clickable(onClick = onCollapse)
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowUp,
                contentDescription = "Chiudi post",
                tint = Color(0xFFF3E8FF),
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text(
                text = "CHIUDI POST",
                color = Color(0xFFF3E8FF),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            )
        }
    }
}

@Composable
private fun CommentNode(
    comment: RedditComment,
    depth: Int,
    parentAuthor: String?,
    onImageClick: (String) -> Unit,
    onLinkClick: (String) -> Unit
) {
    val formattedTime = remember(comment.createdUtc) {
        SimpleDateFormat("HH:mm dd/MM/yy", Locale.ITALIAN).format(Date(comment.createdUtc))
    }

    val bodyText = remember(comment.bodyHtml) {
        htmlToAnnotatedText(html = comment.bodyHtml, onLinkClick = onLinkClick)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp))
                .background(Color.White.copy(alpha = 0.025f))
                .border(
                    width = 1.dp,
                    color = FlussoColors.RedditPurple.copy(alpha = if (depth == 0) 0.35f else 0.2f),
                    shape = RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp)
                )
                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "u/${comment.author}",
                    color = FlussoColors.RedditPurpleLight,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (parentAuthor != null && depth >= 3) {
                    Text(
                        text = "(→ u/$parentAuthor)",
                        color = FlussoColors.RedditPurpleLight.copy(alpha = 0.7f),
                        fontSize = 10.sp
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(FlussoColors.RedditPurple.copy(alpha = 0.15f))
                            .border(1.dp, FlussoColors.RedditPurple.copy(alpha = 0.3f), CircleShape)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "Livello ${depth + 1}",
                            color = FlussoColors.RedditPurpleLight,
                            fontSize = 9.sp
                        )
                    }
                }

                Text(
                    text = "• $formattedTime • ↑ ${comment.score}",
                    color = FlussoColors.TextMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }

            if (bodyText.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = bodyText,
                    color = Color(0xFFD1D5DB),
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            }

            if (comment.mediaUrls.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    comment.mediaUrls.forEach { url ->
                        AsyncImage(
                            model = url,
                            contentDescription = "Comment attachment",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 280.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black.copy(alpha = 0.3f))
                                .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                                .clickable { onImageClick(url) }
                        )
                    }
                }
            }
        }

        // Visual indentation capped at depth 4 (depth < 4 indents with continuous purple tree guide line)
        if (comment.replies.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (depth < 4) {
                            Modifier
                                .padding(start = 8.dp)
                                .drawBehind {
                                    drawLine(
                                        color = FlussoColors.RedditPurple.copy(alpha = 0.35f),
                                        start = Offset(0f, 0f),
                                        end = Offset(0f, size.height),
                                        strokeWidth = 2.dp.toPx()
                                    )
                                }
                                .padding(start = 12.dp)
                        } else Modifier
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                comment.replies.forEach { reply ->
                    CommentNode(
                        comment = reply,
                        depth = depth + 1,
                        parentAuthor = comment.author,
                        onImageClick = onImageClick,
                        onLinkClick = onLinkClick
                    )
                }
            }
        }
    }
}

private fun htmlToAnnotatedText(
    html: String,
    heroImageUrl: String? = null,
    postUrl: String? = null,
    onLinkClick: (String) -> Unit
) = buildAnnotatedString {
    val cleanedHtml = RedditRepository.cleanRedditSelftextHtml(html, heroImageUrl, postUrl) ?: return@buildAnnotatedString
    val doc = Jsoup.parseBodyFragment(cleanedHtml)
    fun walk(node: Node) {
        when (node) {
            is TextNode -> append(node.text())
            is Element -> {
                when (node.tagName().lowercase(Locale.ROOT)) {
                    "a" -> {
                        val href = node.attr("href")
                        if (href.startsWith("http")) {
                            withLink(
                                LinkAnnotation.Clickable(
                                    tag = href,
                                    styles = TextLinkStyles(
                                        style = SpanStyle(
                                            color = FlussoColors.RedditPurpleLight,
                                            textDecoration = TextDecoration.Underline
                                        )
                                    ),
                                    linkInteractionListener = { onLinkClick(href) }
                                )
                            ) {
                                node.childNodes().forEach(::walk)
                            }
                        } else {
                            node.childNodes().forEach(::walk)
                        }
                    }
                    "p", "div" -> {
                        if (node.text().isBlank() && node.selectFirst("br") == null) return
                        if (length > 0 && !toString().endsWith("\n")) append("\n\n")
                        node.childNodes().forEach(::walk)
                    }
                    "br" -> if (length > 0 && !toString().endsWith("\n\n")) append("\n")
                    else -> node.childNodes().forEach(::walk)
                }
            }
        }
    }
    doc.body().childNodes().forEach(::walk)
}
