package com.flusso.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil3.compose.AsyncImage
import com.flusso.app.BuildConfig
import com.flusso.app.data.model.FeedEntity
import com.flusso.app.data.model.RefreshLogEntity
import com.flusso.app.data.model.SettingsEntity
import com.flusso.app.data.model.SubredditEntity
import com.flusso.app.data.repository.UpdateCheckResult
import com.flusso.app.ui.model.RefreshProgress
import com.flusso.app.ui.theme.FlussoColors
import com.flusso.app.util.BrowserHelper
import com.flusso.app.util.FeedNotificationManager
import com.flusso.app.worker.BackgroundSyncScheduler
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SettingsTab {
    MAIN, GENERAL, SUBSCRIPTIONS, ABOUT
}

private enum class ImportFlowState {
    NONE, MENU, MODE_OPML, MODE_JSON
}

@Composable
fun SettingsSheet(
    settings: SettingsEntity,
    feeds: List<FeedEntity>,
    subreddits: List<SubredditEntity>,
    articleCountByFeed: Map<String, Int>,
    latestPubDateByFeed: Map<String, Long>,
    progress: RefreshProgress?,
    errorLogs: List<RefreshLogEntity>,
    updateCheckResult: UpdateCheckResult?,
    isCheckingUpdates: Boolean,
    xmlViewerContent: String?,
    isXmlLoading: Boolean,
    xmlViewerError: String?,
    statusNotice: String?,
    onDismiss: () -> Unit,
    onUpdateSettings: ((SettingsEntity) -> SettingsEntity) -> Unit,
    onOpenAddFeed: () -> Unit,
    onOpenAddSubreddit: () -> Unit,
    onUpdateFeed: (String, String, String) -> Unit,
    onRemoveFeed: (String) -> Unit,
    onRemoveSubreddit: (String) -> Unit,
    onLoadFeedXml: (String) -> Unit,
    onClearFeedXml: () -> Unit,
    onBuildOpmlExport: suspend () -> String,
    onBuildJsonBackupExport: suspend () -> String,
    onImportOpml: (String, Boolean) -> Unit,
    onImportJsonBackup: (String, Boolean) -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenConsoleLogs: () -> Unit,
    onClearErrorLogs: () -> Unit,
    onClearStatusNotice: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeTab by remember { mutableStateOf(SettingsTab.MAIN) }
    var selectedFeedId by remember { mutableStateOf<String?>(null) }
    var editTitle by remember { mutableStateOf("") }
    var editUrl by remember { mutableStateOf("") }
    var showXml by remember { mutableStateOf(false) }
    var isConfirmingDelete by remember { mutableStateOf(false) }
    var expandArticles by remember { mutableStateOf(false) }
    var expandSubreddits by remember { mutableStateOf(false) }
    var importFlow by remember { mutableStateOf(ImportFlowState.NONE) }
    var showExportMenu by remember { mutableStateOf(false) }
    var pendingReplaceImport by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val opmlOpenLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (!content.isNullOrBlank()) {
                onImportOpml(content, pendingReplaceImport)
            }
        }
        importFlow = ImportFlowState.NONE
    }

    val jsonOpenLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (!content.isNullOrBlank()) {
                onImportJsonBackup(content, pendingReplaceImport)
            }
        }
        importFlow = ImportFlowState.NONE
    }

    val opmlSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/xml")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val xml = onBuildOpmlExport()
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(xml) }
            }
        }
        showExportMenu = false
    }

    val jsonSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = onBuildJsonBackupExport()
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
            }
        }
        showExportMenu = false
    }

    LaunchedEffect(statusNotice) {
        if (statusNotice != null) {
            delay(3200)
            onClearStatusNotice()
        }
    }

    val selectedFeed = remember(feeds, selectedFeedId) { feeds.find { it.id == selectedFeedId } }
    val sortedFeeds = remember(feeds) { feeds.sortedBy { it.title.lowercase() } }
    val sortedSubreddits = remember(subreddits) { subreddits.sortedBy { it.name.lowercase() } }
    val accentColor = FlussoColors.InboxIndigo

    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val sheetHeightFraction by animateFloatAsState(
        targetValue = if (isImeVisible) 0.94f else 0.58f,
        animationSpec = tween(durationMillis = 220),
        label = "settingsSheetHeightFraction"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(onClick = onDismiss)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .statusBarsPadding()
                .imePadding()
                .fillMaxWidth()
                .fillMaxHeight(sheetHeightFraction)
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(Color(0xFF09090B).copy(alpha = 0.97f))
                .border(
                    width = 1.dp,
                    color = Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                )
                .clickable(enabled = false, onClick = {})
                .windowInsetsPadding(WindowInsets.navigationBars.exclude(WindowInsets.ime))
        ) {
            // Sticky Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (activeTab != SettingsTab.MAIN || selectedFeed != null) {
                        IconButton(
                            onClick = {
                                when {
                                    showXml -> {
                                        showXml = false
                                        onClearFeedXml()
                                    }
                                    selectedFeed != null -> {
                                        selectedFeedId = null
                                        isConfirmingDelete = false
                                    }
                                    else -> activeTab = SettingsTab.MAIN
                                }
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Indietro",
                                tint = Color(0xFFD1D5DB)
                            )
                        }
                    }

                    val headerTitle = when {
                        selectedFeed != null && showXml -> "Feed XML Code"
                        selectedFeed != null -> "Feed Details"
                        activeTab == SettingsTab.MAIN -> "Settings"
                        activeTab == SettingsTab.GENERAL -> "General"
                        activeTab == SettingsTab.SUBSCRIPTIONS -> "Subscriptions"
                        else -> "About Flusso2"
                    }
                    Text(
                        text = headerTitle,
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                IconButton(
                    onClick = {
                        if (showXml) {
                            showXml = false
                            onClearFeedXml()
                        } else if (selectedFeed != null) {
                            selectedFeedId = null
                        } else {
                            onDismiss()
                        }
                    },
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1F2937))
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Chiudi", tint = Color(0xFFD1D5DB))
                }
            }

            if (statusNotice != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(accentColor.copy(alpha = 0.18f))
                        .border(1.dp, accentColor.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = statusNotice,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (progress != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF312E81).copy(alpha = 0.25f))
                        .border(1.dp, Color(0xFF3730A3), RoundedCornerShape(16.dp))
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = progress.status,
                            color = Color(0xFFA5B4FC),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        val pct = if (progress.total > 0) (progress.current * 100 / progress.total) else 0
                        Text(
                            text = "$pct%",
                            color = Color(0xFFA5B4FC),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = {
                            if (progress.total > 0) progress.current.toFloat() / progress.total else 0f
                        },
                        color = accentColor,
                        trackColor = Color(0xFF1E1B4B),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                    )
                }
            }

            // Content Area
            when {
                selectedFeed != null && showXml -> {
                    FeedXmlViewerPanel(
                        xmlContent = xmlViewerContent,
                        isLoading = isXmlLoading,
                        error = xmlViewerError,
                        onRetry = { onLoadFeedXml(editUrl.ifBlank { selectedFeed.feedUrl }) },
                        onBack = {
                            showXml = false
                            onClearFeedXml()
                        }
                    )
                }

                selectedFeed != null -> {
                    FeedDetailsPanel(
                        feed = selectedFeed,
                        articleCount = articleCountByFeed[selectedFeed.id] ?: 0,
                        latestPubDate = latestPubDateByFeed[selectedFeed.id] ?: selectedFeed.lastArticleDate,
                        editTitle = editTitle,
                        editUrl = editUrl,
                        isConfirmingDelete = isConfirmingDelete,
                        accentColor = accentColor,
                        onTitleChange = { editTitle = it },
                        onUrlChange = { editUrl = it },
                        onViewXml = {
                            showXml = true
                            onLoadFeedXml(editUrl.ifBlank { selectedFeed.feedUrl })
                        },
                        onSave = {
                            onUpdateFeed(selectedFeed.id, editTitle, editUrl)
                            selectedFeedId = null
                        },
                        onOpenSource = {
                            BrowserHelper.openInCustomTab(context, selectedFeed.link, accentColor)
                        },
                        onRemoveClick = {
                            if (isConfirmingDelete) {
                                onRemoveFeed(selectedFeed.id)
                                selectedFeedId = null
                                isConfirmingDelete = false
                            } else {
                                isConfirmingDelete = true
                            }
                        }
                    )
                }

                activeTab == SettingsTab.MAIN -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MainSettingsNavCard(
                            icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                            title = "Subscriptions",
                            subtitle = "${feeds.size} feed RSS · ${subreddits.size} subreddit · OPML/JSON",
                            accentColor = accentColor,
                            onClick = {
                                expandArticles = false
                                expandSubreddits = false
                                activeTab = SettingsTab.SUBSCRIPTIONS
                            }
                        )
                        MainSettingsNavCard(
                            icon = Icons.Rounded.Tune,
                            title = "General",
                            subtitle = "Sincronizzazione automatica in background",
                            accentColor = accentColor,
                            onClick = { activeTab = SettingsTab.GENERAL }
                        )
                        MainSettingsNavCard(
                            icon = Icons.Rounded.Info,
                            title = "About Flusso2",
                            subtitle = "Versione ${BuildConfig.VERSION_NAME}, aggiornamenti e log",
                            accentColor = accentColor,
                            onClick = { activeTab = SettingsTab.ABOUT }
                        )
                    }
                }

                activeTab == SettingsTab.GENERAL -> {
                    GeneralSettingsPanel(
                        settings = settings,
                        accentColor = accentColor,
                        onUpdateSettings = { updater ->
                            onUpdateSettings { current ->
                                val next = updater(current)
                                if (next.refreshIntervalMinutes > 0 &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                next
                            }
                        }
                    )
                }

                activeTab == SettingsTab.SUBSCRIPTIONS -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onOpenAddFeed,
                                colors = ButtonDefaults.buttonColors(containerColor = FlussoColors.InboxBlueDeep),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(" Feed RSS", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = onOpenAddSubreddit,
                                colors = ButtonDefaults.buttonColors(containerColor = FlussoColors.RedditPurpleDeep),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(" Subreddit", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        // Articles Accordion
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .border(1.dp, Color(0xFF1F2937), RoundedCornerShape(18.dp))
                                .background(Color.Black)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF111827).copy(alpha = 0.65f))
                                    .clickable { expandArticles = !expandArticles }
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.Description, contentDescription = null, tint = Color(0xFFD1D5DB), modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "ARTICLES (${sortedFeeds.size})",
                                        color = Color(0xFFD1D5DB),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.8.sp
                                    )
                                }
                                Icon(
                                    imageVector = if (expandArticles) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = Color(0xFF6B7280)
                                )
                            }

                            AnimatedVisibility(visible = expandArticles) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    if (sortedFeeds.isEmpty()) {
                                        Text(
                                            text = "Nessun feed RSS aggiunto.",
                                            color = Color(0xFF6B7280),
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(14.dp)
                                        )
                                    } else {
                                        sortedFeeds.forEach { feed ->
                                            val health = computeFeedHealth(
                                                feed = feed,
                                                articleCount = articleCountByFeed[feed.id] ?: 0,
                                                latestDate = latestPubDateByFeed[feed.id] ?: feed.lastArticleDate
                                            )
                                            FeedSubscriptionRow(
                                                feed = feed,
                                                health = health,
                                                onClick = {
                                                    selectedFeedId = feed.id
                                                    editTitle = feed.title
                                                    editUrl = feed.feedUrl
                                                    isConfirmingDelete = false
                                                    showXml = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Subreddits Accordion
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .border(1.dp, Color(0xFF1F2937), RoundedCornerShape(18.dp))
                                .background(Color.Black)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF111827).copy(alpha = 0.65f))
                                    .clickable { expandSubreddits = !expandSubreddits }
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.Storage, contentDescription = null, tint = Color(0xFFC084FC), modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "SUBREDDITS (${sortedSubreddits.size})",
                                        color = Color(0xFFD1D5DB),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.8.sp
                                    )
                                }
                                Icon(
                                    imageVector = if (expandSubreddits) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = Color(0xFF6B7280)
                                )
                            }

                            AnimatedVisibility(visible = expandSubreddits) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    if (sortedSubreddits.isEmpty()) {
                                        Text(
                                            text = "No subreddits added yet.",
                                            color = Color(0xFF6B7280),
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(14.dp)
                                        )
                                    } else {
                                        sortedSubreddits.forEach { sub ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .clickable {
                                                        BrowserHelper.openInCustomTab(
                                                            context,
                                                            "https://www.reddit.com/r/${sub.name}",
                                                            FlussoColors.RedditPurple
                                                        )
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    if (!sub.iconUrl.isNullOrBlank()) {
                                                        AsyncImage(
                                                            model = sub.iconUrl,
                                                            contentDescription = null,
                                                            modifier = Modifier
                                                                .size(26.dp)
                                                                .clip(CircleShape)
                                                        )
                                                    } else {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(26.dp)
                                                                .clip(CircleShape)
                                                                .background(FlussoColors.RedditPurple.copy(alpha = 0.2f)),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Text("r/", color = FlussoColors.RedditPurpleLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                        }
                                                    }
                                                    Text("r/${sub.name}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                                }
                                                IconButton(onClick = { onRemoveSubreddit(sub.id) }) {
                                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Rimuovi", tint = Color(0xFF6B7280))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Import Subscriptions
                        when (importFlow) {
                            ImportFlowState.NONE -> {
                                BackupActionBannerButton(
                                    icon = Icons.Rounded.Upload,
                                    label = "Import Subscriptions",
                                    accentColor = accentColor,
                                    onClick = { importFlow = ImportFlowState.MENU }
                                )
                            }

                            ImportFlowState.MENU -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(accentColor.copy(alpha = 0.1f))
                                        .border(1.dp, accentColor.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Choose import format:",
                                        color = Color(0xFFE0E7FF),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        BackupFormatTile(
                                            icon = Icons.Rounded.Description,
                                            title = "OPML\n(Only RSS)",
                                            accentColor = accentColor,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            if (feeds.isNotEmpty()) {
                                                importFlow = ImportFlowState.MODE_OPML
                                            } else {
                                                pendingReplaceImport = false
                                                opmlOpenLauncher.launch(arrayOf("*/*"))
                                            }
                                        }
                                        BackupFormatTile(
                                            icon = Icons.Rounded.Storage,
                                            title = "JSON\n(Everything)",
                                            accentColor = accentColor,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            if (feeds.isNotEmpty() || subreddits.isNotEmpty()) {
                                                importFlow = ImportFlowState.MODE_JSON
                                            } else {
                                                pendingReplaceImport = false
                                                jsonOpenLauncher.launch(arrayOf("application/json", "*/*"))
                                            }
                                        }
                                    }
                                    Text(
                                        text = "Cancel",
                                        color = Color(0xFF9CA3AF),
                                        fontSize = 12.sp,
                                        modifier = Modifier
                                            .align(Alignment.CenterHorizontally)
                                            .clickable { importFlow = ImportFlowState.NONE }
                                            .padding(4.dp)
                                    )
                                }
                            }

                            ImportFlowState.MODE_OPML, ImportFlowState.MODE_JSON -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(accentColor.copy(alpha = 0.1f))
                                        .border(1.dp, accentColor.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "You have existing subscriptions.",
                                        color = Color(0xFFE0E7FF),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        BackupFormatTile(
                                            icon = Icons.Rounded.DeleteOutline,
                                            title = "Replace All",
                                            accentColor = FlussoColors.ErrorRed,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            pendingReplaceImport = true
                                            if (importFlow == ImportFlowState.MODE_OPML) {
                                                opmlOpenLauncher.launch(arrayOf("*/*"))
                                            } else {
                                                jsonOpenLauncher.launch(arrayOf("application/json", "*/*"))
                                            }
                                        }
                                        BackupFormatTile(
                                            icon = Icons.Rounded.Add,
                                            title = "Add to List",
                                            accentColor = accentColor,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            pendingReplaceImport = false
                                            if (importFlow == ImportFlowState.MODE_OPML) {
                                                opmlOpenLauncher.launch(arrayOf("*/*"))
                                            } else {
                                                jsonOpenLauncher.launch(arrayOf("application/json", "*/*"))
                                            }
                                        }
                                    }
                                    Text(
                                        text = "Back",
                                        color = Color(0xFF9CA3AF),
                                        fontSize = 12.sp,
                                        modifier = Modifier
                                            .align(Alignment.CenterHorizontally)
                                            .clickable { importFlow = ImportFlowState.MENU }
                                            .padding(4.dp)
                                    )
                                }
                            }
                        }

                        // Export Subscriptions
                        if (!showExportMenu) {
                            BackupActionBannerButton(
                                icon = Icons.Rounded.Download,
                                label = "Export Subscriptions",
                                accentColor = accentColor,
                                onClick = { showExportMenu = true }
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(accentColor.copy(alpha = 0.1f))
                                    .border(1.dp, accentColor.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Choose export format:",
                                    color = Color(0xFFE0E7FF),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    BackupFormatTile(
                                        icon = Icons.Rounded.Description,
                                        title = "OPML\n(Only RSS)",
                                        accentColor = accentColor,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        opmlSaveLauncher.launch("flusso2-subscriptions.opml")
                                    }
                                    BackupFormatTile(
                                        icon = Icons.Rounded.Storage,
                                        title = "JSON\n(Everything)",
                                        accentColor = accentColor,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        jsonSaveLauncher.launch("flusso2-backup.json")
                                    }
                                }
                                Text(
                                    text = "Cancel",
                                    color = Color(0xFF9CA3AF),
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .align(Alignment.CenterHorizontally)
                                        .clickable { showExportMenu = false }
                                        .padding(4.dp)
                                )
                            }
                        }
                    }
                }

                activeTab == SettingsTab.ABOUT -> {
                    AboutSettingsPanel(
                        accentColor = accentColor,
                        updateCheckResult = updateCheckResult,
                        isCheckingUpdates = isCheckingUpdates,
                        errorLogs = errorLogs,
                        onCheckUpdates = onCheckUpdates,
                        onOpenReleaseUrl = { url -> BrowserHelper.openInCustomTab(context, url, accentColor) },
                        onOpenConsoleLogs = onOpenConsoleLogs,
                        onClearErrorLogs = onClearErrorLogs,
                        onOpenGithub = {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/malamoffo/flusso2"))
                            )
                        }
                    )
                }
            }
        }
    }
}

private data class FeedHealthUi(
    val dotColor: Color,
    val latestPubDate: Long?,
    val isError: Boolean,
    val motivation: String?
)

private fun computeFeedHealth(feed: FeedEntity, articleCount: Int, latestDate: Long?): FeedHealthUi {
    val isUnreachable = feed.lastRefreshStatus == "error" || !feed.error.isNullOrBlank()
    if (isUnreachable) {
        return FeedHealthUi(
            dotColor = Color(0xFFEF4444),
            latestPubDate = latestDate,
            isError = true,
            motivation = feed.error ?: "Il feed non è raggiungibile o ha generato un errore durante l'aggiornamento."
        )
    }
    if (articleCount == 0 && latestDate == null) {
        return FeedHealthUi(
            dotColor = Color(0xFFEF4444),
            latestPubDate = null,
            isError = true,
            motivation = "Nessun articolo trovato per questo feed."
        )
    }
    if (latestDate != null) {
        val weekAgo = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        return if (latestDate >= weekAgo) {
            FeedHealthUi(Color(0xFF22C55E), latestDate, false, null)
        } else {
            FeedHealthUi(Color(0xFFEAB308), latestDate, false, "Il feed non viene aggiornato da più di una settimana.")
        }
    }
    return FeedHealthUi(Color(0xFFEF4444), null, true, "Nessun dato registrato per questo feed.")
}

@Composable
private fun MainSettingsNavCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF1F2937).copy(alpha = 0.85f))
            .clickable(onClick = onClick)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(24.dp))
            Column {
                Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = Color(0xFF9CA3AF), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Color(0xFF6B7280))
    }
}

@Composable
private fun GeneralSettingsPanel(
    settings: SettingsEntity,
    accentColor: Color,
    onUpdateSettings: ((SettingsEntity) -> SettingsEntity) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val intervals = listOf(0 to "Manuale", 60 to "Ogni ora", 120 to "Ogni 2 ore", 240 to "Ogni 4 ore", 720 to "Ogni 12 ore", 1440 to "Ogni 24 ore")
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    var notificationsEnabled by remember { mutableStateOf(FeedNotificationManager.isEnabled(context)) }
    var hasNotifPermission by remember { mutableStateOf(FeedNotificationManager.hasNotificationPermission(context)) }
    var isIgnoringBatteryOpt by remember {
        mutableStateOf(
            runCatching {
                val pm = context.getSystemService(PowerManager::class.java)
                pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
            }.getOrDefault(true)
        )
    }
    var lastSyncTime by remember { mutableStateOf(FeedNotificationManager.getLastSyncTime(context)) }
    var lastSyncStatus by remember { mutableStateOf(FeedNotificationManager.getLastSyncStatus(context)) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        hasNotifPermission = FeedNotificationManager.hasNotificationPermission(context)
        if (hasNotifPermission) {
            notificationsEnabled = true
            FeedNotificationManager.setEnabled(context, true)
            feedbackMessage = "Notifiche abilitate!"
        } else {
            feedbackMessage = "Autorizzazione notifiche negata."
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotifPermission = FeedNotificationManager.hasNotificationPermission(context)
                isIgnoringBatteryOpt = runCatching {
                    val pm = context.getSystemService(PowerManager::class.java)
                    pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
                }.getOrDefault(true)
                lastSyncTime = FeedNotificationManager.getLastSyncTime(context)
                lastSyncStatus = FeedNotificationManager.getLastSyncStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(feedbackMessage) {
        if (feedbackMessage != null) {
            delay(3200)
            feedbackMessage = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        if (feedbackMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(accentColor.copy(alpha = 0.2f))
                    .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(feedbackMessage.orEmpty(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }

        // Background Sync
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("BACKGROUND SYNC (WORKMANAGER)", color = Color(0xFF9CA3AF), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                intervals.chunked(3).forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowItems.forEach { (mins, label) ->
                            ChoiceChipBox(
                                label = label,
                                selected = settings.refreshIntervalMinutes == mins,
                                accentColor = accentColor,
                                modifier = Modifier.weight(1f)
                            ) {
                                onUpdateSettings { it.copy(refreshIntervalMinutes = mins) }
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF111827))
                    .border(1.dp, Color(0xFF1F2937), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ultimo sync in background", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (lastSyncTime > 0L) dateFmt.format(Date(lastSyncTime)) else "Mai eseguito",
                            color = Color(0xFF9CA3AF),
                            fontSize = 11.sp
                        )
                        if (!lastSyncStatus.isNullOrBlank()) {
                            Text(
                                text = lastSyncStatus.orEmpty(),
                                color = if (lastSyncStatus?.startsWith("Errore") == true) Color(0xFFF87171) else Color(0xFF93C5FD),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
                Button(
                    onClick = {
                        BackgroundSyncScheduler.runNow(context)
                        feedbackMessage = "Sincronizzazione in background avviata…"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Text(" Sincronizza ora in background", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Notifications
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("NOTIFICHE NUOVI FEED", color = Color(0xFF9CA3AF), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF111827))
                    .border(1.dp, Color(0xFF1F2937), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Avvisa per nuovi articoli e post", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = if (hasNotifPermission) "Autorizzazione concessa" else "Autorizzazione mancante",
                            color = if (hasNotifPermission) Color(0xFF4ADE80) else Color(0xFFFACC15),
                            fontSize = 11.sp
                        )
                    }
                    Switch(
                        checked = notificationsEnabled && hasNotifPermission,
                        onCheckedChange = { checked ->
                            if (checked && !hasNotifPermission) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    }
                                    runCatching { context.startActivity(intent) }
                                }
                            } else {
                                notificationsEnabled = checked
                                FeedNotificationManager.setEnabled(context, checked)
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = accentColor
                        )
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            if (!hasNotifPermission) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    }
                                    runCatching { context.startActivity(intent) }
                                }
                            } else {
                                val sent = FeedNotificationManager.showTestNotification(context)
                                feedbackMessage = if (sent) "Notifica di test inviata!" else "Impossibile inviare la notifica."
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2937)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (hasNotifPermission) "Test notifica" else "Concedi permesso",
                            color = Color(0xFFE5E7EB),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Button(
                        onClick = {
                            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            }
                            runCatching { context.startActivity(intent) }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2937)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Impostazioni", color = Color(0xFFE5E7EB), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Battery optimization guidance for reliable background sync
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("OTTIMIZZAZIONE BATTERIA", color = Color(0xFF9CA3AF), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF111827))
                    .border(
                        1.dp,
                        if (isIgnoringBatteryOpt) Color(0xFF1F2937) else Color(0xFFEAB308).copy(alpha = 0.35f),
                        RoundedCornerShape(16.dp)
                    )
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (isIgnoringBatteryOpt) {
                        "Batteria senza restrizioni: il sync in background può essere eseguito regolarmente."
                    } else {
                        "L'ottimizzazione batteria è attiva: il telefono potrebbe sospendere o ritardare l'aggiornamento dei feed."
                    },
                    color = if (isIgnoringBatteryOpt) Color(0xFF9CA3AF) else Color(0xFFFEF08A),
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                Button(
                    onClick = {
                        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        runCatching { context.startActivity(intent) }
                            .onFailure {
                                val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                runCatching { context.startActivity(fallback) }
                            }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2937)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isIgnoringBatteryOpt) "Apri impostazioni batteria" else "Disattiva restrizioni batteria",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun FeedSubscriptionRow(
    feed: FeedEntity,
    health: FeedHealthUi,
    onClick: () -> Unit
) {
    val host = remember(feed.link) {
        runCatching { Uri.parse(feed.link).host?.removePrefix("www.") }.getOrNull().orEmpty()
    }
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (host.isNotBlank()) {
                AsyncImage(
                    model = "https://icons.duckduckgo.com/ip3/$host.ico",
                    contentDescription = null,
                    modifier = Modifier
                        .size(18.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(feed.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (health.latestPubDate != null) {
                    Text(
                        text = "Last update: ${dateFmt.format(Date(health.latestPubDate))}",
                        color = Color(0xFF9CA3AF),
                        fontSize = 11.sp
                    )
                } else {
                    Text("No articles found", color = Color(0xFFF87171), fontSize = 11.sp)
                }
            }
        }
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(health.dotColor)
        )
    }
}

@Composable
private fun FeedDetailsPanel(
    feed: FeedEntity,
    articleCount: Int,
    latestPubDate: Long?,
    editTitle: String,
    editUrl: String,
    isConfirmingDelete: Boolean,
    accentColor: Color,
    onTitleChange: (String) -> Unit,
    onUrlChange: (String) -> Unit,
    onViewXml: () -> Unit,
    onSave: () -> Unit,
    onOpenSource: () -> Unit,
    onRemoveClick: () -> Unit
) {
    val health = remember(feed, articleCount, latestPubDate) { computeFeedHealth(feed, articleCount, latestPubDate) }
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(health.dotColor))
                Text(feed.title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
            if (health.latestPubDate != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Last update: ${dateFmt.format(Date(health.latestPubDate))}",
                        color = accentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        if (health.motivation != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (health.isError) Color(0xFFEF4444).copy(alpha = 0.1f) else Color(0xFFEAB308).copy(alpha = 0.1f))
                    .border(
                        1.dp,
                        if (health.isError) Color(0xFFEF4444).copy(alpha = 0.25f) else Color(0xFFEAB308).copy(alpha = 0.25f),
                        RoundedCornerShape(16.dp)
                    )
                    .padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = if (health.isError) Color(0xFFF87171) else Color(0xFFFACC15),
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = if (health.isError) "STATO: ERRORE" else "STATO: ATTENZIONE",
                        color = if (health.isError) Color(0xFFFECACA) else Color(0xFFFEF08A),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = health.motivation,
                        color = Color(0xFFD1D5DB),
                        fontSize = 12.sp
                    )
                }
            }
        }

        OutlinedTextField(
            value = editTitle,
            onValueChange = onTitleChange,
            label = { Text("Title", color = Color(0xFF9CA3AF)) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = accentColor,
                unfocusedBorderColor = Color(0xFF374151)
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = editUrl,
            onValueChange = onUrlChange,
            label = { Text("URL", color = Color(0xFF9CA3AF)) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = accentColor,
                unfocusedBorderColor = Color(0xFF374151)
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = onViewXml,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2937)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.Code, contentDescription = null, tint = Color(0xFFA5B4FC), modifier = Modifier.size(18.dp))
            Text(" Visualizza XML del feed", color = Color(0xFFA5B4FC), fontWeight = FontWeight.SemiBold)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onSave,
                colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Save Changes", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            IconButton(
                onClick = onOpenSource,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF1F2937))
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Apri sito", tint = Color.White)
            }
        }

        Button(
            onClick = onRemoveClick,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isConfirmingDelete) Color(0xFFDC2626) else Color(0xFFEF4444).copy(alpha = 0.14f)
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                Icons.Rounded.DeleteOutline,
                contentDescription = null,
                tint = if (isConfirmingDelete) Color.White else Color(0xFFF87171),
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = if (isConfirmingDelete) " Confirm Removal" else " Remove Feed",
                color = if (isConfirmingDelete) Color.White else Color(0xFFF87171),
                fontWeight = FontWeight.SemiBold
            )
        }
        if (isConfirmingDelete) {
            Text(
                text = "TAP AGAIN TO PERMANENTLY DELETE",
                color = Color(0xFFF87171),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun FeedXmlViewerPanel(
    xmlContent: String?,
    isLoading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onBack: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var search by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }

    when {
        isLoading -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(color = FlussoColors.InboxIndigo)
                Spacer(modifier = Modifier.height(12.dp))
                Text("Caricamento del file XML del feed...", color = Color(0xFF9CA3AF), fontSize = 13.sp)
            }
        }

        error != null -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFFEF4444).copy(alpha = 0.08f))
                    .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.25f), RoundedCornerShape(18.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(32.dp))
                Text("Errore di caricamento", color = Color(0xFFFECACA), fontWeight = FontWeight.SemiBold)
                Text(error, color = Color(0xFF9CA3AF), fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onRetry, colors = ButtonDefaults.buttonColors(containerColor = FlussoColors.InboxIndigo)) {
                        Text("Riprova", color = Color.White, fontSize = 12.sp)
                    }
                    Button(onClick = onBack, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2937))) {
                        Text("Torna indietro", color = Color(0xFFD1D5DB), fontSize = 12.sp)
                    }
                }
            }
        }

        else -> {
            val lines = remember(xmlContent) { (xmlContent ?: "").split("\n") }
            val q = search.trim()
            val matches = remember(lines, q) {
                if (q.isEmpty()) 0 else lines.count { it.contains(q, ignoreCase = true) }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = Color(0xFF6B7280)) },
                        placeholder = { Text("Cerca nel codice XML...", color = Color(0xFF6B7280), fontSize = 12.sp) },
                        suffix = {
                            if (q.isNotEmpty()) {
                                Text("$matches", color = Color(0xFFA5B4FC), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = FlussoColors.InboxIndigo,
                            unfocusedBorderColor = Color(0xFF1F2937)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            clipboard.setText(AnnotatedString(xmlContent ?: ""))
                            copied = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = if (copied) Color(0xFF4ADE80) else Color(0xFF818CF8), modifier = Modifier.size(16.dp))
                        Text(if (copied) " Copiato!" else " Copia", color = Color.White, fontSize = 12.sp)
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF030712))
                        .border(1.dp, Color(0xFF1F2937), RoundedCornerShape(16.dp))
                        .padding(10.dp)
                ) {
                    itemsIndexed(lines) { index, line ->
                        val hit = q.isNotEmpty() && line.contains(q, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (hit) FlussoColors.InboxIndigo.copy(alpha = 0.2f) else Color.Transparent)
                                .horizontalScroll(rememberScrollState())
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "${index + 1}".padStart(4, ' '),
                                color = Color(0xFF4B5563),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                            Text(
                                text = line,
                                color = if (hit) Color.White else Color(0xFF9CA3AF),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutSettingsPanel(
    accentColor: Color,
    updateCheckResult: UpdateCheckResult?,
    isCheckingUpdates: Boolean,
    errorLogs: List<RefreshLogEntity>,
    onCheckUpdates: () -> Unit,
    onOpenReleaseUrl: (String) -> Unit,
    onOpenConsoleLogs: () -> Unit,
    onClearErrorLogs: () -> Unit,
    onOpenGithub: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(accentColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text("Flusso2", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "VERSION ${BuildConfig.VERSION_NAME}",
                color = Color(0xFF9CA3AF),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
        }

        if (updateCheckResult?.hasUpdate == true) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(accentColor)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Update Available (${updateCheckResult.latestVersion})", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (!updateCheckResult.releaseNotes.isNullOrBlank()) {
                    Text(updateCheckResult.releaseNotes, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = { onOpenReleaseUrl(updateCheckResult.releaseUrl) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, tint = accentColor, modifier = Modifier.size(16.dp))
                    Text(" Download Update", color = accentColor, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF1F2937))
                    .clickable(enabled = !isCheckingUpdates, onClick = onCheckUpdates)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isCheckingUpdates) {
                        CircularProgressIndicator(color = accentColor, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = if (updateCheckResult != null) Icons.Rounded.CheckCircle else Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = if (updateCheckResult != null) Color(0xFF22C55E) else Color(0xFF6B7280),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = when {
                            isCheckingUpdates -> "Checking for updates..."
                            updateCheckResult != null -> "App is up to date"
                            else -> "Check for updates"
                        },
                        color = Color.White,
                        fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    text = if (updateCheckResult != null) "Checked" else "Manual",
                    color = Color(0xFF9CA3AF),
                    fontSize = 12.sp
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF1F2937))
                .border(1.dp, Color(0xFF374151), RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("App Information", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(
                text = "Flusso2 è un lettore RSS & Reddit nativo progettato per velocità, OLED Pure Black e Reader Mode completo con supporto OPML, JSON e WorkManager.",
                color = Color(0xFF9CA3AF),
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
            Button(
                onClick = onOpenConsoleLogs,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Terminal, contentDescription = null, tint = Color(0xFFD1D5DB), modifier = Modifier.size(16.dp))
                Text(" VIEW CONSOLE LOGS", color = Color(0xFFD1D5DB), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (errorLogs.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF7F1D1D).copy(alpha = 0.2f))
                    .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ERROR LOGS (${errorLogs.size})", color = Color(0xFFF87171), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "CLEAR LOGS",
                        color = Color(0xFFEF4444),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(onClick = onClearErrorLogs)
                    )
                }
                HorizontalDivider(color = Color(0xFFEF4444).copy(alpha = 0.15f))
                errorLogs.take(15).forEach { err ->
                    Text(
                        text = err.message ?: "Refresh failed",
                        color = Color(0xFFFCA5A5).copy(alpha = 0.8f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF111827))
                .clickable(onClick = onOpenGithub)
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("GitHub Repository", color = Color.White, fontWeight = FontWeight.Medium)
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = Color(0xFF9CA3AF), modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ChoiceChipBox(
    label: String,
    selected: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) accentColor.copy(alpha = 0.22f) else Color(0xFF1F2937))
            .border(1.dp, if (selected) accentColor else Color(0xFF374151), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else Color(0xFF9CA3AF),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BackupActionBannerButton(
    icon: ImageVector,
    label: String,
    accentColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(accentColor.copy(alpha = 0.16f))
            .border(1.dp, accentColor.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Color(0xFFE0E7FF), modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(label, color = Color(0xFFE0E7FF), fontWeight = FontWeight.Medium, fontSize = 14.sp)
    }
}

@Composable
private fun BackupFormatTile(
    icon: ImageVector,
    title: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(accentColor.copy(alpha = 0.18f))
            .border(1.dp, accentColor.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        Text(
            text = title,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 14.sp
        )
    }
}
