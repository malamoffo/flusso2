package com.flusso.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.flusso.app.data.model.RedditPostEntity
import com.flusso.app.data.repository.RedditComment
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
fun RedditPostReaderScreen(
    post: RedditPostEntity,
    comments: List<RedditComment>,
    isLoading: Boolean,
    error: String?,
    hasPrev: Boolean,
    hasNext: Boolean,
    onClose: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onRetry: () -> Unit,
    onImageClick: (String) -> Unit
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    LaunchedEffect(post.id) {
        scrollState.scrollTo(0)
    }

    val formattedDate = remember(post.createdUtc) {
        SimpleDateFormat("HH:mm dd/MM/yy", Locale.ITALIAN).format(Date(post.createdUtc))
    }

    val totalComments = remember(comments) {
        fun countAll(list: List<RedditComment>): Int = list.sumOf { 1 + countAll(it.replies) }
        countAll(comments)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF110B18).copy(alpha = 0.96f))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Sticky frosted reader top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0xFF110B18).copy(alpha = 0.95f),
                                Color(0xFF110B18).copy(alpha = 0.72f),
                                Color.Transparent
                            )
                        )
                    )
                    .border(0.5.dp, Color.White.copy(alpha = 0.08f))
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                RedditCircleButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Close post",
                    enabled = true,
                    onClick = onClose
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RedditCircleButton(
                        icon = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Previous post",
                        enabled = hasPrev,
                        onClick = onPrev
                    )
                    RedditCircleButton(
                        icon = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Next post",
                        enabled = hasNext,
                        onClick = onNext
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 12.dp, bottom = 96.dp)
            ) {
                // Subreddit + author + time
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "r/${post.subredditName}",
                        color = FlussoColors.RedditPurpleLight,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "• u/${post.author}",
                        color = FlussoColors.TextMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "• $formattedDate",
                        color = FlussoColors.TextMuted,
                        fontSize = 12.sp
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = post.title,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 29.sp,
                    modifier = Modifier.clickable {
                        BrowserHelper.openInAppBrowser(context, post.url)
                    }
                )

                if (!post.imageUrl.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(18.dp))
                    AsyncImage(
                        model = post.imageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.3f))
                            .border(1.dp, FlussoColors.RedditPurpleLight.copy(alpha = 0.2f), RoundedCornerShape(16.dp))
                            .clickable { onImageClick(post.imageUrl) }
                    )
                }

                if (!post.selftextHtml.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(18.dp))
                    val annotatedSelftext = remember(post.selftextHtml) {
                        htmlToAnnotatedText(post.selftextHtml) { url ->
                            BrowserHelper.openInAppBrowser(context, url)
                        }
                    }
                    if (annotatedSelftext.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.03f))
                                .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                                .padding(16.dp)
                        ) {
                            Text(
                                text = annotatedSelftext,
                                color = Color(0xFFD1D5DB),
                                fontSize = 15.sp,
                                lineHeight = 23.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Score & Comment count summary bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.04f))
                        .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("↑", color = FlussoColors.RedditPurpleLight, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(post.score.toString(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChatBubbleOutline,
                            contentDescription = null,
                            tint = FlussoColors.RedditPurpleLight,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${max(post.numComments, totalComments)} Comments",
                            color = Color(0xFFD1D5DB),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                when {
                    isLoading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = FlussoColors.RedditPurple,
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 2.5.dp
                            )
                        }
                    }
                    error != null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(text = error, color = FlussoColors.ErrorRed, fontSize = 14.sp)
                            Text(
                                text = "Retry",
                                color = FlussoColors.RedditPurpleLight,
                                fontSize = 13.sp,
                                textDecoration = TextDecoration.Underline,
                                modifier = Modifier.clickable(onClick = onRetry)
                            )
                        }
                    }
                    comments.isEmpty() -> {
                        Text(
                            text = "No comments yet.",
                            color = FlussoColors.TextMuted,
                            fontSize = 14.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp)
                        )
                    }
                    else -> {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
            }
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
    var isCollapsed by remember(comment.id) { mutableStateOf(false) }

    val formattedTime = remember(comment.createdUtc) {
        SimpleDateFormat("HH:mm dd/MM/yy", Locale.ITALIAN).format(Date(comment.createdUtc))
    }

    val bodyText = remember(comment.bodyHtml) {
        htmlToAnnotatedText(comment.bodyHtml, onLinkClick)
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
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isCollapsed = !isCollapsed },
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

                Text(
                    text = if (isCollapsed) "[+]" else "[-]",
                    color = FlussoColors.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }

            if (!isCollapsed) {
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
        }

        // Visual indentation capped at depth 3 (depth < 3 indents with purple guide bar)
        if (!isCollapsed && comment.replies.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                if (depth < 3) {
                    Box(
                        modifier = Modifier
                            .padding(start = 6.dp, end = 10.dp)
                            .size(width = 2.dp, height = 24.dp)
                            .background(FlussoColors.RedditPurple.copy(alpha = 0.35f))
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (depth < 3) {
                                Modifier.padding(start = 2.dp)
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
}

@Composable
private fun RedditCircleButton(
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
            tint = Color.White,
            modifier = Modifier.size(20.dp)
        )
    }
}

private fun htmlToAnnotatedText(html: String, onLinkClick: (String) -> Unit) = buildAnnotatedString {
    val doc = Jsoup.parseBodyFragment(html)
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
                        if (length > 0 && !toString().endsWith("\n")) append("\n")
                        node.childNodes().forEach(::walk)
                        if (!toString().endsWith("\n")) append("\n")
                    }
                    "br" -> append("\n")
                    else -> node.childNodes().forEach(::walk)
                }
            }
        }
    }
    doc.body().childNodes().forEach(::walk)
}
