package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.ChatAttachment
import com.example.data.model.ChatMessage
import com.example.data.model.GroundingSource
import com.example.data.model.MessageRole
import com.example.ui.theme.VazirmatnFontFamily
import com.example.util.AttachmentHelper
import com.example.util.BidiTextHelper
import com.example.util.DocumentPageParser
import com.example.util.InChatSearchHelper
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessageBubble(
    message: ChatMessage,
    isLastAssistant: Boolean,
    onRegenerate: () -> Unit,
    onContinue: () -> Unit = {},
    onInspectAttachment: (ChatAttachment) -> Unit = {},
    isGenerating: Boolean = false,
    isEditing: Boolean = false,
    hasMessagesAfter: Boolean = false,
    onStartEdit: () -> Unit = {},
    onCancelEdit: () -> Unit = {},
    onConfirmEdit: (String) -> Unit = {},
    highlightQuery: String = "",
    isActiveSearchMatch: Boolean = false,
    shouldAnimateEnter: Boolean = true,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val isUser = message.role == MessageRole.USER
    var copiedMessage by remember(message.id) { mutableStateOf(false) }

    LaunchedEffect(copiedMessage) {
        if (copiedMessage) {
            delay(1500)
            copiedMessage = false
        }
    }
    val visibleState = remember(message.id) {
        MutableTransitionState(!shouldAnimateEnter).apply {
            targetState = true
        }
    }
    val bubbleEnter = remember(isUser) {
        fadeIn(
            animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
        ) + slideInVertically(
            animationSpec = spring(
                dampingRatio = 0.86f,
                stiffness = Spring.StiffnessMediumLow
            ),
            initialOffsetY = { fullHeight -> (fullHeight / 4).coerceIn(24, 96) }
        ) + scaleIn(
            initialScale = 0.94f,
            transformOrigin = if (isUser) TransformOrigin(1f, 0.9f) else TransformOrigin(0f, 0.9f),
            animationSpec = spring(
                dampingRatio = 0.86f,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }
    val bubbleExit = remember(isUser) {
        fadeOut(
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
        ) + slideOutVertically(
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
            targetOffsetY = { fullHeight -> -(fullHeight / 5).coerceIn(16, 72) }
        ) + scaleOut(
            targetScale = 0.95f,
            transformOrigin = if (isUser) TransformOrigin(1f, 0.5f) else TransformOrigin(0f, 0.5f),
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
        )
    }

    AnimatedVisibility(
        visibleState = visibleState,
        enter = bubbleEnter,
        exit = bubbleExit,
        modifier = modifier
    ) {
        val termuxResult = remember(isUser, message.content) {
            if (isUser) com.example.termux.TermuxCommandProtocol.parseResultMessage(message.content)
            else null
        }
        if (termuxResult != null) {
            TermuxResultCard(
                result = termuxResult,
                modifier = Modifier.fillMaxWidth()
            )
        } else if (isUser) {
            val highlightBg = if (isActiveSearchMatch) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.tertiaryContainer
            }
            val highlightFg = if (isActiveSearchMatch) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onTertiaryContainer
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                AnimatedContent(
                    targetState = isEditing,
                    transitionSpec = {
                        (fadeIn(tween(180)) + scaleIn(initialScale = 0.98f, animationSpec = tween(180))) togetherWith
                            fadeOut(tween(130))
                    },
                    label = "user_message_edit_toggle"
                ) { editing ->
                    if (editing) {
                        InlineUserMessageEditor(
                            initialText = message.content,
                            canSubmitEmpty = message.attachments.isNotEmpty() || message.skillCommand.isNotBlank(),
                            hasMessagesAfter = hasMessagesAfter,
                            onCancel = onCancelEdit,
                            onConfirm = onConfirmEdit
                        )
                    } else {
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .widthIn(max = 310.dp)
                                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 6.dp, bottomStart = 20.dp, bottomEnd = 20.dp))
                                    .background(
                                        Brush.linearGradient(
                                            colors = listOf(
                                                MaterialTheme.colorScheme.primaryContainer,
                                                MaterialTheme.colorScheme.secondaryContainer
                                            )
                                        )
                                    )
                                    .border(
                                        width = if (isActiveSearchMatch) 2.dp else 1.dp,
                                        color = if (isActiveSearchMatch) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                        },
                                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 6.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
                                    )
                                    .padding(horizontal = 15.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (message.skillCommand.isNotBlank()) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoFixHigh,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = "/${message.skillCommand}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                if (message.attachments.isNotEmpty()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        message.attachments.forEach { att ->
                                            SentAttachmentChip(
                                                attachment = att,
                                                onInspect = { onInspectAttachment(att) }
                                            )
                                        }
                                    }
                                }
                                if (message.content.isNotBlank()) {
                                    val dominantRtl = remember(message.content) {
                                        BidiTextHelper.hasPersianScript(message.content)
                                    }
                                    val lines = remember(message.content) { message.content.lines() }
                                    val linkColor = MaterialTheme.colorScheme.primary
                                    SelectionContainer {
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            lines.forEach { rawLine ->
                                                val line = BidiTextHelper.normalizeHtmlArtifacts(rawLine)
                                                if (line.isBlank()) {
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                } else {
                                                    val isRtl = BidiTextHelper.isRtlLine(line, dominantRtl)
                                                    val hasPersian = BidiTextHelper.hasPersianScript(line)
                                                    val displayLine = BidiTextHelper.isolateLtrRuns(line, isRtl)
                                                    val annotatedLine = remember(
                                                        displayLine,
                                                        linkColor,
                                                        highlightQuery,
                                                        highlightBg,
                                                        highlightFg
                                                    ) {
                                                        val base = buildUserLineAnnotatedString(displayLine, linkColor)
                                                        if (highlightQuery.isBlank()) {
                                                            base
                                                        } else {
                                                            InChatSearchHelper.highlightAnnotatedString(
                                                                source = base,
                                                                rawQuery = highlightQuery,
                                                                highlightBg = highlightBg,
                                                                highlightFg = highlightFg
                                                            )
                                                        }
                                                    }
                                                    CompositionLocalProvider(
                                                        LocalLayoutDirection provides BidiTextHelper.layoutDirectionFor(isRtl)
                                                    ) {
                                                        Text(
                                                            text = annotatedLine,
                                                            style = MaterialTheme.typography.bodyLarge.copy(
                                                                fontFamily = if (hasPersian || isRtl) {
                                                                    VazirmatnFontFamily
                                                                } else {
                                                                    MaterialTheme.typography.bodyLarge.fontFamily
                                                                },
                                                                textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Ltr,
                                                                textAlign = TextAlign.Start
                                                            ),
                                                            color = MaterialTheme.colorScheme.onSurface
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(0.dp)
                            ) {
                                IconButton(
                                    onClick = onStartEdit,
                                    enabled = !isGenerating,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("edit_user_message_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = stringResource(R.string.edit_message_action),
                                        modifier = Modifier.size(16.dp),
                                        tint = if (!isGenerating) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                        }
                                    )
                                }
                                if (message.content.isNotBlank()) {
                                    IconButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(message.content))
                                            copiedMessage = true
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("copy_user_message_button")
                                    ) {
                                        Icon(
                                            imageVector = if (copiedMessage) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                            contentDescription = stringResource(R.string.copy_action),
                                            modifier = Modifier.size(16.dp),
                                            tint = if (copiedMessage) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isActiveSearchMatch) {
                        Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .border(
                                width = 1.5.dp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                                shape = RoundedCornerShape(16.dp)
                            )
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    } else {
                        Modifier.padding(vertical = 4.dp)
                    }
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Assistant Header Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    AssistantStatusAvatar(isStreaming = message.isStreaming)
                    Text(
                        text = message.modelId.ifBlank { stringResource(R.string.assistant_fallback) },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (message.providerName.isNotBlank()) {
                        Text(
                            text = "• ${message.providerName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
                AnimatedVisibility(
                    visible = message.isStreaming,
                    enter = fadeIn(tween(200)) + expandHorizontally(tween(220)),
                    exit = fadeOut(tween(180)) + shrinkHorizontally(tween(200))
                ) {
                    StreamingAnsweringPill()
                }
            }

            // Academic Research Searching Pill
            AnimatedVisibility(
                visible = message.isResearchSearching,
                enter = fadeIn(tween(220)) + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                exit = fadeOut(tween(180)) + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f),
                            RoundedCornerShape(12.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.School,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.research_searching_status),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            // Web Searching Pill
            AnimatedVisibility(
                visible = message.isWebSearching,
                enter = fadeIn(tween(220)) + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                exit = fadeOut(tween(180)) + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                            RoundedCornerShape(12.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.web_searching_status),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            // Think Mode Accordion
            AnimatedVisibility(
                visible = message.thinkingContent.isNotBlank() || message.isThinkingStreaming,
                enter = fadeIn(tween(220)) + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                exit = fadeOut(tween(180)) + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                ThinkingAccordion(
                    thinkingText = message.thinkingContent,
                    isThinkingStreaming = message.isThinkingStreaming,
                    highlightQuery = highlightQuery,
                    isActiveSearchMatch = isActiveSearchMatch
                )
            }

            // Main Markdown Content vs Waiting Dots with smooth crossfade
            val showWaitingDots = message.content.isBlank() &&
                message.isStreaming &&
                !message.isThinkingStreaming &&
                !message.isResearchSearching &&
                !message.isWebSearching
            val hasMarkdownContent = message.content.isNotBlank()

            AnimatedContent(
                targetState = when {
                    hasMarkdownContent -> 2
                    showWaitingDots -> 1
                    else -> 0
                },
                transitionSpec = {
                    fadeIn(tween(200, easing = FastOutSlowInEasing)) togetherWith
                        fadeOut(tween(140, easing = FastOutSlowInEasing))
                },
                label = "assistant_content_phase"
            ) { phase ->
                when (phase) {
                    2 -> MarkdownText(
                        markdown = message.content,
                        selectable = !message.isStreaming,
                        highlightQuery = highlightQuery,
                        isActiveSearchMatch = isActiveSearchMatch,
                        modifier = Modifier.fillMaxWidth()
                    )

                    1 -> StreamingDots()

                    else -> Spacer(modifier = Modifier.height(0.dp))
                }
            }

            AnimatedVisibility(
                visible = message.isStreaming && message.content.isNotBlank(),
                enter = fadeIn(tween(180)) + expandVertically(),
                exit = fadeOut(tween(160)) + shrinkVertically()
            ) {
                StreamingCursorIndicator()
            }

            AnimatedVisibility(
                visible = !message.errorMessage.isNullOrBlank(),
                enter = fadeIn(tween(220)) + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                exit = fadeOut(tween(180)) + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                message.errorMessage?.let { errorMsg ->
                    val canRecover = !message.isStreaming &&
                        isLastAssistant &&
                        (message.thinkingContent.isNotBlank() || message.content.isNotBlank())
                    val isAnswerDirectly = message.content.isBlank() && message.thinkingContent.isNotBlank()
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.errorContainer)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = errorMsg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        if (canRecover) {
                            FilledTonalButton(
                                onClick = onContinue,
                                enabled = !isGenerating,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("continue_response_button")
                            ) {
                                Icon(
                                    imageVector = if (isAnswerDirectly) {
                                        Icons.Rounded.AutoAwesome
                                    } else {
                                        Icons.Rounded.PlayArrow
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(
                                    text = stringResource(
                                        if (isAnswerDirectly) {
                                            R.string.answer_directly_action
                                        } else {
                                            R.string.continue_response_action
                                        }
                                    ),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }

            // Google Search Grounding Sources
            AnimatedVisibility(
                visible = message.groundingSources.isNotEmpty(),
                enter = fadeIn(tween(240)) + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                exit = fadeOut(tween(180)) + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                GroundingSourcesSection(
                    sources = message.groundingSources,
                    onOpenUrl = { url -> runCatching { uriHandler.openUri(url) } }
                )
            }

            // Actions row
            AnimatedVisibility(
                visible = message.content.isNotBlank() || (!message.isStreaming && !message.errorMessage.isNullOrBlank()),
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(160))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (message.content.isNotBlank()) {
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(message.content))
                                copiedMessage = true
                            },
                            modifier = Modifier.testTag("copy_message_button")
                        ) {
                            Icon(
                                imageVector = if (copiedMessage) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = stringResource(R.string.copy_action),
                                modifier = Modifier.size(16.dp),
                                tint = if (copiedMessage) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                    if (!message.isStreaming && isLastAssistant) {
                        IconButton(
                            onClick = onRegenerate,
                            modifier = Modifier.testTag("regenerate_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.regenerate_action),
                                modifier = Modifier.size(17.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroundingSourcesSection(
    sources: List<GroundingSource>,
    onOpenUrl: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Public,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = stringResource(R.string.search_sources_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            sources.take(8).forEach { source ->
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
                        .clickable { onOpenUrl(source.url) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = source.title,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 180.dp)
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantStatusAvatar(isStreaming: Boolean) {
    val pulseScale = if (isStreaming) {
        val transition = rememberInfiniteTransition(label = "assistant_pulse")
        val anim by transition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.24f,
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "assistant_halo_scale"
        )
        anim
    } else {
        1.0f
    }

    Box(
        modifier = Modifier.size(30.dp),
        contentAlignment = Alignment.Center
    ) {
        if (isStreaming) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .graphicsLayer {
                        scaleX = pulseScale
                        scaleY = pulseScale
                    }
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.24f))
            )
        }
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.secondary
                        )
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun StreamingAnsweringPill() {
    val transition = rememberInfiniteTransition(label = "answering_badge_dot")
    val dotAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "dot_alpha"
    )
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f))
            .border(
                1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                RoundedCornerShape(50)
            )
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .alpha(dotAlpha)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
        )
        Text(
            text = stringResource(R.string.answering_status_badge),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1
        )
    }
}

@Composable
private fun SentAttachmentChip(
    attachment: ChatAttachment,
    onInspect: () -> Unit
) {
    if (attachment.isImage && attachment.uriString.isNotBlank()) {
        AsyncImage(
            model = attachment.uriString,
            contentDescription = attachment.fileName,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(96.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline,
                    shape = RoundedCornerShape(12.dp)
                )
        )
    } else {
        val pageCountHint = remember(
            attachment.id,
            attachment.extractedText,
            attachment.pageImagesBase64.size
        ) {
            DocumentPageParser.extractPageCountHint(attachment)
        }
        val canInspect = remember(
            attachment.id,
            attachment.extractedText,
            attachment.pageImagesBase64.size,
            attachment.mimeType,
            attachment.fileName
        ) {
            !attachment.extractedText.isNullOrBlank() ||
                attachment.pageImagesBase64.isNotEmpty() ||
                DocumentPageParser.isPdfAttachment(attachment)
        }
        val sizeLabel = AttachmentHelper.formatSize(attachment.sizeBytes)
        val pageLabel = pageCountHint?.let { count ->
            pluralStringResource(R.plurals.page_count_short, count, count)
        }
        val subtitle = listOfNotNull(
            sizeLabel.takeIf { it.isNotBlank() },
            pageLabel
        ).joinToString(" • ")

        Row(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
                    shape = RoundedCornerShape(12.dp)
                )
                .then(
                    if (canInspect) {
                        Modifier.clickable(role = Role.Button, onClick = onInspect)
                    } else {
                        Modifier
                    }
                )
                .testTag("sent_attachment_chip_${attachment.id}")
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Icon(
                imageVector = if (canInspect) Icons.Rounded.MenuBook else Icons.Rounded.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(17.dp)
            )
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = attachment.fileName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamingDots() {
    val transition = rememberInfiniteTransition(label = "dots")
    val alpha1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(500), RepeatMode.Reverse),
        label = "d1"
    )
    val alpha2 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(500, delayMillis = 150), RepeatMode.Reverse),
        label = "d2"
    )
    val alpha3 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(500, delayMillis = 300), RepeatMode.Reverse),
        label = "d3"
    )

    Row(
        modifier = Modifier.padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(alpha1, alpha2, alpha3).forEach { a ->
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .alpha(a)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}

@Composable
private fun StreamingCursorIndicator() {
    val transition = rememberInfiniteTransition(label = "cursor")
    val alpha by transition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
        label = "cursor_alpha"
    )
    Spacer(modifier = Modifier.height(2.dp))
    Box(
        modifier = Modifier
            .size(width = 10.dp, height = 4.dp)
            .alpha(alpha)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
    )
}

private val USER_BARE_URL_REGEX = Regex("""https?://[^\s<>\u2066\u2069"']+""")

private fun buildUserLineAnnotatedString(
    displayLine: String,
    linkColor: androidx.compose.ui.graphics.Color
): AnnotatedString {
    if (!displayLine.contains("http://") && !displayLine.contains("https://")) {
        return AnnotatedString(displayLine)
    }
    return buildAnnotatedString {
        var lastIdx = 0
        for (match in USER_BARE_URL_REGEX.findAll(displayLine)) {
            val cleanUrl = match.value.trimEnd('.', ',', ';', ':', ')', ']', '!', '?')
            if (cleanUrl.length <= 8) continue
            if (match.range.first > lastIdx) {
                append(displayLine, lastIdx, match.range.first)
            }
            withLink(
                LinkAnnotation.Url(
                    url = cleanUrl,
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline
                        )
                    )
                )
            ) {
                append(cleanUrl)
            }
            lastIdx = match.range.first + cleanUrl.length
        }
        if (lastIdx < displayLine.length) {
            append(displayLine, lastIdx, displayLine.length)
        }
    }
}

@Composable
private fun InlineUserMessageEditor(
    initialText: String,
    canSubmitEmpty: Boolean,
    hasMessagesAfter: Boolean,
    onCancel: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var draft by remember(initialText) { mutableStateOf(initialText) }
    val focusRequester = remember { FocusRequester() }
    val appIsRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val hasPersian = remember(draft) { BidiTextHelper.hasPersianScript(draft) }
    val isRtlInput = remember(draft, appIsRtl) {
        BidiTextHelper.isRtlLine(draft, fallbackRtl = appIsRtl)
    }
    val canSubmit = draft.trim().isNotEmpty() || canSubmitEmpty

    LaunchedEffect(Unit) {
        delay(60)
        runCatching { focusRequester.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(
                width = 1.5.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                shape = RoundedCornerShape(18.dp)
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("inline_edit_message_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = stringResource(R.string.edit_message_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            if (draft.isEmpty()) {
                Text(
                    text = stringResource(R.string.edit_message_hint),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        textDirection = if (appIsRtl) TextDirection.Rtl else TextDirection.Ltr,
                        textAlign = TextAlign.Start
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            CompositionLocalProvider(
                LocalLayoutDirection provides BidiTextHelper.layoutDirectionFor(isRtlInput)
            ) {
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontFamily = if (hasPersian) {
                            VazirmatnFontFamily
                        } else {
                            MaterialTheme.typography.bodyLarge.fontFamily
                        },
                        textDirection = if (isRtlInput) TextDirection.Rtl else TextDirection.Ltr,
                        textAlign = TextAlign.Start
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .testTag("inline_edit_message_input")
                )
            }
        }

        if (hasMessagesAfter) {
            Text(
                text = stringResource(R.string.edit_message_warning),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onCancel,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("cancel_edit_message_button")
            ) {
                Text(stringResource(R.string.cancel_action))
            }
            Button(
                onClick = { onConfirm(draft) },
                enabled = canSubmit,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("save_resend_message_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(stringResource(R.string.save_and_resend_action))
            }
        }
    }
}

