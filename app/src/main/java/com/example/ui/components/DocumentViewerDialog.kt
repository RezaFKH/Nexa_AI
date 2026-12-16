package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.util.Base64
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.model.ChatAttachment
import com.example.ui.theme.VazirmatnFontFamily
import com.example.util.AttachmentHelper
import com.example.util.BidiTextHelper
import com.example.util.ContextWindowEstimator
import com.example.util.DocumentChunk
import com.example.util.DocumentPage
import com.example.util.DocumentPageParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class DocumentViewMode {
    PAGES,
    CHUNKS,
    PREVIEW
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocumentViewerDialog(
    attachment: ChatAttachment,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val parsed = remember(attachment.id, attachment.extractedText, attachment.pageImagesBase64.size) {
        DocumentPageParser.parse(attachment)
    }

    val canPreviewPage = remember(parsed.hasEmbeddedImages, parsed.isPdf, attachment.uriString) {
        parsed.hasEmbeddedImages || (parsed.isPdf && attachment.uriString.isNotBlank())
    }

    var currentPageIndex by remember(attachment.id) { mutableIntStateOf(0) }
    val safePageIndex = currentPageIndex.coerceIn(0, (parsed.totalPages - 1).coerceAtLeast(0))
    val currentPage = parsed.pages[safePageIndex]

    var viewMode by remember(attachment.id) {
        mutableStateOf(
            if (currentPage.text.isBlank() && canPreviewPage) {
                DocumentViewMode.PREVIEW
            } else {
                DocumentViewMode.PAGES
            }
        )
    }
    var searchQuery by remember(attachment.id) { mutableStateOf("") }
    var showJumpGrid by remember(attachment.id) { mutableStateOf(false) }
    var copiedBanner by remember { mutableStateOf(false) }

    val searchHits = remember(parsed, searchQuery) {
        DocumentPageParser.searchPages(parsed, searchQuery)
    }
    val matchingPageNumbers = remember(searchHits) {
        searchHits.map { it.pageNumber }.toSet()
    }

    val triggerCopy: (String) -> Unit = { value ->
        if (value.isNotBlank()) {
            clipboard.setText(AnnotatedString(value))
            copiedBanner = true
            scope.launch {
                delay(1600)
                copiedBanner = false
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f))
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 880.dp)
                    .fillMaxWidth()
                    .fillMaxHeight(0.94f)
                    .testTag("document_viewer_dialog"),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                shadowElevation = 12.dp
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = parsed.fileName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sizeLabel = AttachmentHelper.formatSize(parsed.sizeBytes)
                            val pageLabel = pluralStringResource(
                                R.plurals.page_count_short,
                                parsed.totalPages,
                                parsed.totalPages
                            )
                            val chunksLabel = stringResource(R.string.chunks_badge, parsed.totalChunks)
                            val tokensLabel = "~${ContextWindowEstimator.formatTokenCount(parsed.totalEstimatedTokens)} tok"
                            Text(
                                text = listOf(sizeLabel, pageLabel, chunksLabel, tokensLabel)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" • "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("close_document_viewer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.close_viewer_desc),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Mode Switcher + Search
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ViewerModeChip(
                                icon = Icons.Rounded.MenuBook,
                                label = stringResource(R.string.view_mode_pages),
                                selected = viewMode == DocumentViewMode.PAGES,
                                testTag = "viewer_mode_pages",
                                onClick = { viewMode = DocumentViewMode.PAGES }
                            )
                            ViewerModeChip(
                                icon = Icons.Rounded.ViewAgenda,
                                label = stringResource(R.string.view_mode_chunks),
                                selected = viewMode == DocumentViewMode.CHUNKS,
                                testTag = "viewer_mode_chunks",
                                onClick = { viewMode = DocumentViewMode.CHUNKS }
                            )
                            if (canPreviewPage) {
                                ViewerModeChip(
                                    icon = Icons.Rounded.Image,
                                    label = stringResource(R.string.view_mode_preview),
                                    selected = viewMode == DocumentViewMode.PREVIEW,
                                    testTag = "viewer_mode_preview",
                                    onClick = { viewMode = DocumentViewMode.PREVIEW }
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            AnimatedVisibility(
                                visible = copiedBanner,
                                enter = fadeIn(tween(150)),
                                exit = fadeOut(tween(200))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.copied_to_clipboard),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }

                        // Compact Search Input
                        if (viewMode != DocumentViewMode.PREVIEW) {
                            val hasPersianSearch = BidiTextHelper.hasPersianScript(searchQuery)
                            val searchRtl = BidiTextHelper.isRtlLine(
                                searchQuery,
                                fallbackRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(14.dp)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = stringResource(R.string.search_document_hint),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    CompositionLocalProvider(
                                        LocalLayoutDirection provides BidiTextHelper.layoutDirectionFor(searchRtl)
                                    ) {
                                        BasicTextField(
                                            value = searchQuery,
                                            onValueChange = { searchQuery = it },
                                            singleLine = true,
                                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontFamily = if (hasPersianSearch) {
                                                    VazirmatnFontFamily
                                                } else {
                                                    MaterialTheme.typography.bodySmall.fontFamily
                                                },
                                                textDirection = if (searchRtl) TextDirection.Rtl else TextDirection.Ltr
                                            ),
                                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("document_search_input")
                                        )
                                    }
                                }
                                if (searchQuery.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(CircleShape)
                                            .clickable(role = Role.Button) { searchQuery = "" },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.clear_search_desc),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(
                                visible = searchQuery.isNotBlank(),
                                enter = fadeIn(tween(180)) + expandVertically(),
                                exit = fadeOut(tween(140)) + shrinkVertically()
                            ) {
                                if (searchHits.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.no_search_matches),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.search_matches_label, searchHits.size),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        searchHits.forEach { hit ->
                                            val isCurrent = hit.pageNumber == currentPage.pageNumber
                                            Box(
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .clip(RoundedCornerShape(50))
                                                    .background(
                                                        if (isCurrent) MaterialTheme.colorScheme.primary
                                                        else MaterialTheme.colorScheme.primaryContainer
                                                    )
                                                    .clickable(role = Role.Button) {
                                                        currentPageIndex = (hit.pageNumber - 1)
                                                            .coerceIn(0, (parsed.totalPages - 1).coerceAtLeast(0))
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "p.${hit.pageNumber} (${hit.matchCount})",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isCurrent) {
                                                        MaterialTheme.colorScheme.onPrimary
                                                    } else {
                                                        MaterialTheme.colorScheme.onPrimaryContainer
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

                    // Inline Page Jump Grid (expandable)
                    AnimatedVisibility(
                        visible = showJumpGrid,
                        enter = fadeIn(tween(180)) + expandVertically(),
                        exit = fadeOut(tween(140)) + shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.jump_to_page_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 52.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(parsed.pages, key = { it.pageNumber }) { p ->
                                    val selected = p.pageNumber == currentPage.pageNumber
                                    val matched = p.pageNumber in matchingPageNumbers
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                when {
                                                    selected -> MaterialTheme.colorScheme.primary
                                                    matched -> MaterialTheme.colorScheme.tertiaryContainer
                                                    p.text.isNotBlank() || p.imageBase64 != null ->
                                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                                    else -> MaterialTheme.colorScheme.surface
                                                }
                                            )
                                            .border(
                                                width = 1.dp,
                                                color = when {
                                                    selected -> MaterialTheme.colorScheme.primary
                                                    matched -> MaterialTheme.colorScheme.tertiary
                                                    else -> MaterialTheme.colorScheme.outlineVariant
                                                },
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                            .clickable(role = Role.Button) {
                                                currentPageIndex = p.pageNumber - 1
                                                showJumpGrid = false
                                            }
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${p.pageNumber}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = when {
                                                selected -> MaterialTheme.colorScheme.onPrimary
                                                matched -> MaterialTheme.colorScheme.onTertiaryContainer
                                                else -> MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }

                    // Main Content Body
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.background)
                    ) {
                        AnimatedContent(
                            targetState = Triple(currentPage.pageNumber, viewMode, searchQuery),
                            transitionSpec = {
                                val movingForward = targetState.first >= initialState.first
                                val slideShift = { size: Int -> if (movingForward) size / 10 else -size / 10 }
                                if (targetState.first != initialState.first && targetState.second == initialState.second) {
                                    (fadeIn(tween(180, easing = FastOutSlowInEasing)) +
                                        slideInHorizontally(tween(200), initialOffsetX = slideShift))
                                        .togetherWith(
                                            fadeOut(tween(140)) +
                                                slideOutHorizontally(tween(160)) { -slideShift(it) }
                                        )
                                } else {
                                    fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                                }
                            },
                            label = "document_page_content"
                        ) { (_, mode, activeQuery) ->
                            when (mode) {
                                DocumentViewMode.PAGES -> PageTextBody(
                                    page = currentPage,
                                    searchQuery = activeQuery,
                                    onCopyPage = { triggerCopy(currentPage.text) }
                                )

                                DocumentViewMode.CHUNKS -> PageChunksBody(
                                    page = currentPage,
                                    searchQuery = activeQuery,
                                    onCopyChunk = { chunk -> triggerCopy(chunk.text) }
                                )

                                DocumentViewMode.PREVIEW -> PdfPagePreviewBody(
                                    context = context,
                                    attachment = attachment,
                                    page = currentPage
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Pagination Footer
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (parsed.totalPages > 1) {
                            Slider(
                                value = safePageIndex.toFloat(),
                                onValueChange = { value ->
                                    currentPageIndex = value.roundToInt()
                                        .coerceIn(0, parsed.totalPages - 1)
                                },
                                valueRange = 0f..(parsed.totalPages - 1).toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(26.dp)
                                    .testTag("document_page_slider")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(
                                onClick = { if (safePageIndex > 0) currentPageIndex = safePageIndex - 1 },
                                enabled = safePageIndex > 0,
                                modifier = Modifier.testTag("prev_page_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                    contentDescription = stringResource(R.string.previous_page_desc),
                                    tint = if (safePageIndex > 0) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    }
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (showJumpGrid) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceContainerHigh
                                    )
                                    .border(
                                        1.dp,
                                        if (showJumpGrid) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(50)
                                    )
                                    .clickable(role = Role.Button) { showJumpGrid = !showJumpGrid }
                                    .testTag("jump_to_page_button")
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GridView,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(
                                        R.string.page_of_total,
                                        currentPage.pageNumber,
                                        parsed.totalPages
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            IconButton(
                                onClick = {
                                    if (safePageIndex < parsed.totalPages - 1) {
                                        currentPageIndex = safePageIndex + 1
                                    }
                                },
                                enabled = safePageIndex < parsed.totalPages - 1,
                                modifier = Modifier.testTag("next_page_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = stringResource(R.string.next_page_desc),
                                    tint = if (safePageIndex < parsed.totalPages - 1) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    }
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
private fun ViewerModeChip(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(50))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainer
            )
            .border(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                RoundedCornerShape(50)
            )
            .clickable(role = Role.Tab, onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PageTextBody(
    page: DocumentPage,
    searchQuery: String,
    onCopyPage: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(
                    R.string.page_chunk_summary,
                    page.chunks.size,
                    ContextWindowEstimator.formatTokenCount(page.estimatedTokens)
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (page.text.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
                        .clickable(role = Role.Button, onClick = onCopyPage)
                        .testTag("copy_page_button")
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = stringResource(R.string.copy_page_action),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        if (page.text.isBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.empty_page_placeholder),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 1.dp
            ) {
                SelectionContainer {
                    BidiDocumentText(
                        text = page.text,
                        highlightQuery = searchQuery,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PageChunksBody(
    page: DocumentPage,
    searchQuery: String,
    onCopyChunk: (DocumentChunk) -> Unit
) {
    if (page.chunks.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.empty_page_placeholder),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(page.chunks, key = { "${it.pageNumber}_${it.chunkIndexInPage}" }) { chunk ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 1.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(16.dp)
                            )
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(
                                        R.string.chunk_header_label,
                                        chunk.chunkIndexInPage,
                                        chunk.totalChunksInPage
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = stringResource(
                                        R.string.chunk_meta_label,
                                        ContextWindowEstimator.formatTokenCount(chunk.estimatedTokens),
                                        chunk.charCount
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .clickable(role = Role.Button) { onCopyChunk(chunk) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = stringResource(R.string.copy_chunk_action),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        SelectionContainer {
                            BidiDocumentText(
                                text = chunk.text,
                                highlightQuery = searchQuery,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPagePreviewBody(
    context: android.content.Context,
    attachment: ChatAttachment,
    page: DocumentPage
) {
    var renderedBitmap by remember(attachment.id, page.pageNumber) {
        mutableStateOf<ImageBitmap?>(null)
    }
    var isLoading by remember(attachment.id, page.pageNumber) { mutableStateOf(true) }

    LaunchedEffect(attachment.id, page.pageNumber, page.imageBase64, attachment.uriString) {
        isLoading = true
        val bmp = withContext(Dispatchers.IO) {
            val encoded = page.imageBase64
            if (!encoded.isNullOrBlank()) {
                runCatching {
                    val bytes = Base64.decode(encoded, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }.getOrNull()
            } else if (attachment.uriString.isNotBlank()) {
                renderSinglePdfPageBitmap(
                    context = context,
                    uriString = attachment.uriString,
                    zeroBasedPage = (page.pageNumber - 1).coerceAtLeast(0)
                )
            } else {
                null
            }
        }
        renderedBitmap = bmp?.asImageBitmap()
        isLoading = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        contentAlignment = Alignment.Center
    ) {
        when {
            isLoading -> {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp)
                )
            }

            renderedBitmap != null -> {
                Image(
                    bitmap = renderedBitmap!!,
                    contentDescription = stringResource(R.string.page_of_total, page.pageNumber, page.totalPages),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                )
            }

            else -> {
                Text(
                    text = stringResource(R.string.empty_page_placeholder),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

private fun renderSinglePdfPageBitmap(
    context: android.content.Context,
    uriString: String,
    zeroBasedPage: Int
): Bitmap? {
    return runCatching {
        val uri = Uri.parse(uriString)
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
        pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                if (zeroBasedPage !in 0 until renderer.pageCount) return null
                renderer.openPage(zeroBasedPage).use { pdfPage ->
                    val maxDim = 1440f
                    val scale = min(
                        2.5f,
                        maxDim / max(pdfPage.width, pdfPage.height).coerceAtLeast(1).toFloat()
                    )
                    val w = (pdfPage.width * scale).toInt().coerceAtLeast(1)
                    val h = (pdfPage.height * scale).toInt().coerceAtLeast(1)
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
                        Canvas(bmp).drawColor(AndroidColor.WHITE)
                        pdfPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }
    }.getOrNull()
}

@Composable
private fun BidiDocumentText(
    text: String,
    highlightQuery: String,
    modifier: Modifier = Modifier
) {
    val dominantRtl = remember(text) { BidiTextHelper.hasPersianScript(text) }
    val lines = remember(text) { text.lines() }
    val highlightBg = MaterialTheme.colorScheme.primaryContainer
    val highlightFg = MaterialTheme.colorScheme.onPrimaryContainer
    val needle = highlightQuery.trim()

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        lines.forEach { line ->
            if (line.isBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
            } else {
                val isRtl = BidiTextHelper.isRtlLine(line, fallbackRtl = dominantRtl)
                val displayLine = BidiTextHelper.isolateLtrRuns(line, isRtl)
                val annotated = remember(displayLine, needle, highlightBg, highlightFg) {
                    if (needle.isEmpty()) {
                        AnnotatedString(displayLine)
                    } else {
                        buildAnnotatedString {
                            append(displayLine)
                            var start = 0
                            while (start < displayLine.length) {
                                val idx = displayLine.indexOf(needle, startIndex = start, ignoreCase = true)
                                if (idx < 0) break
                                addStyle(
                                    style = SpanStyle(
                                        background = highlightBg,
                                        color = highlightFg,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    start = idx,
                                    end = idx + needle.length
                                )
                                start = idx + needle.length.coerceAtLeast(1)
                            }
                        }
                    }
                }
                val hasPersian = BidiTextHelper.hasPersianScript(line)
                CompositionLocalProvider(
                    LocalLayoutDirection provides BidiTextHelper.layoutDirectionFor(isRtl)
                ) {
                    Text(
                        text = annotated,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = if (hasPersian) VazirmatnFontFamily else MaterialTheme.typography.bodyMedium.fontFamily,
                            textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Ltr,
                            textAlign = TextAlign.Start
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
