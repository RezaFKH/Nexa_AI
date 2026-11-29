package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.ChatAttachment
import com.example.data.model.LlmSkill
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.util.AttachmentHelper
import com.example.util.ContextWindowEstimator
import java.util.Locale

@Composable
fun ChatComposer(
    text: String,
    activeModelName: String?,
    supportsThinking: Boolean,
    thinkModeEnabled: Boolean,
    supportsSearchGrounding: Boolean,
    searchGroundingEnabled: Boolean,
    researchModeEnabled: Boolean = false,
    pendingAttachments: List<ChatAttachment>,
    isGenerating: Boolean,
    activeSkill: LlmSkill?,
    showSlashMenu: Boolean,
    matchingSlashSkills: List<LlmSkill>,
    usedContextTokens: Int = 0,
    maxContextTokens: Int = 128_000,
    contextUsageFraction: Float = 0f,
    onTextChange: (String) -> Unit,
    onSelectSlashSkill: (LlmSkill) -> Unit,
    onClearActiveSkill: () -> Unit,
    onOpenSkills: () -> Unit,
    onPickMedia: () -> Unit,
    onPickFile: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onToggleThinkMode: () -> Unit,
    onToggleSearchGrounding: () -> Unit,
    onToggleResearchMode: () -> Unit = {},
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val canSend = (text.isNotBlank() || pendingAttachments.isNotEmpty() || activeSkill != null) &&
        activeModelName != null

    val thinkBg by animateColorAsState(
        targetValue = when {
            thinkModeEnabled && supportsThinking -> MaterialTheme.colorScheme.tertiaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "think_bg"
    )
    val thinkBorder by animateColorAsState(
        targetValue = when {
            thinkModeEnabled && supportsThinking -> MaterialTheme.colorScheme.tertiary
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        label = "think_border"
    )
    val thinkFg by animateColorAsState(
        targetValue = when {
            thinkModeEnabled && supportsThinking -> MaterialTheme.colorScheme.tertiary
            supportsThinking -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        },
        label = "think_fg"
    )

    val searchBg by animateColorAsState(
        targetValue = when {
            searchGroundingEnabled && supportsSearchGrounding -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "search_bg"
    )
    val searchBorder by animateColorAsState(
        targetValue = when {
            searchGroundingEnabled && supportsSearchGrounding -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        label = "search_border"
    )
    val searchFg by animateColorAsState(
        targetValue = when {
            searchGroundingEnabled && supportsSearchGrounding -> MaterialTheme.colorScheme.primary
            supportsSearchGrounding -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        },
        label = "search_fg"
    )

    val researchBg by animateColorAsState(
        targetValue = if (researchModeEnabled) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "research_bg"
    )
    val researchBorder by animateColorAsState(
        targetValue = if (researchModeEnabled) MaterialTheme.colorScheme.secondary
        else MaterialTheme.colorScheme.outlineVariant,
        label = "research_border"
    )
    val researchFg by animateColorAsState(
        targetValue = if (researchModeEnabled) MaterialTheme.colorScheme.secondary
        else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "research_fg"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Slash Command Autocomplete Menu (/Skill_name)
        AnimatedVisibility(
            visible = showSlashMenu,
            enter = fadeIn() + expandVertically(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
            exit = fadeOut() + shrinkVertically()
        ) {
            SlashSkillPopup(
                skills = matchingSlashSkills,
                onSelectSkill = { skill ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelectSlashSkill(skill)
                },
                onManageSkills = onOpenSkills
            )
        }

        AnimatedVisibility(
            visible = pendingAttachments.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pendingAttachments.forEach { att ->
                    PendingAttachmentCard(
                        attachment = att,
                        onRemove = { onRemoveAttachment(att.id) }
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(
                    width = 1.dp,
                    color = if (activeSkill != null) MaterialTheme.colorScheme.secondary
                    else MaterialTheme.colorScheme.outline,
                    shape = RoundedCornerShape(24.dp)
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Active Skill Pill
            AnimatedVisibility(
                visible = activeSkill != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                activeSkill?.let { skill ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f),
                                RoundedCornerShape(50)
                            )
                            .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(14.dp)
                        )
                        val isAsciiCmd = skill.commandName.all { it.code in 0..127 }
                        Text(
                            text = "/${skill.commandName}",
                            style = if (isAsciiCmd) {
                                MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily)
                            } else {
                                MaterialTheme.typography.labelLarge
                            },
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "• ${skill.title}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onClearActiveSkill)
                                .testTag("clear_active_skill_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.clear_active_skill_desc),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                if (text.isEmpty()) {
                    Text(
                        text = if (activeModelName != null) {
                            stringResource(R.string.composer_placeholder, activeModelName)
                        } else {
                            stringResource(R.string.composer_placeholder_no_model)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BasicTextField(
                    value = text,
                    onValueChange = onTextChange,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_composer_input")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState())
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    IconButton(
                        onClick = onPickMedia,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("attach_media_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = stringResource(R.string.attach_media),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    IconButton(
                        onClick = onPickFile,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("attach_file_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AttachFile,
                            contentDescription = stringResource(R.string.attach_file),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    // Think Mode Chip
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(thinkBg)
                            .border(1.dp, thinkBorder, RoundedCornerShape(50))
                            .alpha(if (supportsThinking) 1f else 0.65f)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleThinkMode()
                            }
                            .testTag("think_mode_toggle")
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Psychology,
                            contentDescription = stringResource(R.string.think_mode_label),
                            tint = thinkFg,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.think_mode_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = thinkFg
                        )
                    }

                    // Google Search Grounding Chip
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(searchBg)
                            .border(1.dp, searchBorder, RoundedCornerShape(50))
                            .alpha(if (supportsSearchGrounding) 1f else 0.65f)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleSearchGrounding()
                            }
                            .testTag("search_grounding_toggle")
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = stringResource(R.string.search_grounding_label),
                            tint = searchFg,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = stringResource(R.string.search_grounding_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = searchFg
                        )
                    }

                    // Academic Research Chip (arXiv + Google Scholar)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(researchBg)
                            .border(1.dp, researchBorder, RoundedCornerShape(50))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleResearchMode()
                            }
                            .testTag("research_mode_toggle")
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.School,
                            contentDescription = stringResource(R.string.research_mode_label),
                            tint = researchFg,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = stringResource(R.string.research_mode_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = researchFg
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ContextWindowCircle(
                        usedTokens = usedContextTokens,
                        maxTokens = maxContextTokens,
                        fraction = contextUsageFraction,
                        modelName = activeModelName
                    )

                    // Send or Stop CTA
                    AnimatedContent(
                        targetState = isGenerating,
                        label = "send_stop_anim"
                    ) { generating ->
                    if (generating) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.errorContainer)
                                .border(1.dp, MaterialTheme.colorScheme.error, CircleShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onStop()
                                }
                                .testTag("stop_generation_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = stringResource(R.string.stop_generation),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(
                                    if (canSend) {
                                        Brush.linearGradient(
                                            colors = listOf(
                                                MaterialTheme.colorScheme.primary,
                                                MaterialTheme.colorScheme.secondary
                                            )
                                        )
                                    } else {
                                        SolidColor(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    }
                                )
                                .clickable(enabled = canSend) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSend()
                                }
                                .testTag("send_message_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = stringResource(R.string.send_message),
                                tint = if (canSend) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.size(20.dp)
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
private fun ContextWindowCircle(
    usedTokens: Int,
    maxTokens: Int,
    fraction: Float,
    modelName: String?
) {
    var showDetails by remember { mutableStateOf(false) }
    val clamped = fraction.coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "context_circle_fraction"
    )
    val gaugeColor by animateColorAsState(
        targetValue = when {
            clamped >= 0.85f -> MaterialTheme.colorScheme.error
            clamped >= 0.65f -> MaterialTheme.colorScheme.tertiary
            else -> MaterialTheme.colorScheme.primary
        },
        animationSpec = tween(durationMillis = 280),
        label = "context_circle_color"
    )
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    val innerBgColor = MaterialTheme.colorScheme.surfaceContainerHigh

    val formattedUsed = ContextWindowEstimator.formatTokenCount(usedTokens)
    val formattedMax = ContextWindowEstimator.formatTokenCount(maxTokens)
    val percentValue = (clamped * 100f)
    val percentLabel = if (percentValue > 0f && percentValue < 1f) {
        String.format(Locale.US, "%.1f", percentValue)
    } else {
        "${percentValue.toInt()}"
    }
    val accessibilityDesc = stringResource(R.string.context_window_desc, formattedUsed, formattedMax)

    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClick = { showDetails = true }
                )
                .semantics { contentDescription = accessibilityDesc }
                .testTag("context_window_indicator"),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(24.dp)) {
                val strokePx = 2.8.dp.toPx()
                val inset = strokePx / 2f
                val arcSize = Size(size.width - strokePx, size.height - strokePx)
                val topLeft = Offset(inset, inset)

                // Soft inner circle backdrop
                drawCircle(
                    color = innerBgColor,
                    radius = (size.minDimension / 2f) - strokePx
                )

                // Subtle capacity tint inside the circle proportional to fill
                if (usedTokens > 0) {
                    val innerFraction = animatedFraction.coerceAtLeast(0.08f)
                    drawCircle(
                        color = gaugeColor.copy(alpha = 0.14f + 0.24f * innerFraction),
                        radius = ((size.minDimension / 2f) - strokePx) * innerFraction.coerceIn(0.28f, 1f)
                    )
                }

                // Full capacity track circle
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )

                // Used context window sweep arc
                val sweep = if (usedTokens > 0) {
                    (360f * animatedFraction).coerceAtLeast(10f)
                } else {
                    0f
                }
                if (sweep > 0f) {
                    drawArc(
                        color = gaugeColor,
                        startAngle = -90f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }
        }

        DropdownMenu(
            expanded = showDetails,
            onDismissRequest = { showDetails = false }
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(gaugeColor)
                    )
                    Text(
                        text = stringResource(R.string.context_window_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (!modelName.isNullOrBlank()) {
                    Text(
                        text = modelName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .width(210.dp)
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(
                                fraction = if (usedTokens > 0) animatedFraction.coerceAtLeast(0.03f) else 0f
                            )
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .background(gaugeColor)
                    )
                }
                Text(
                    text = stringResource(
                        R.string.context_window_usage_detail,
                        formattedUsed,
                        formattedMax,
                        percentLabel
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun SlashSkillPopup(
    skills: List<LlmSkill>,
    onSelectSkill: (LlmSkill) -> Unit,
    onManageSkills: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
            .testTag("slash_skill_popup")
    ) {
        if (skills.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.no_matching_skills),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = onManageSkills) {
                    Text(stringResource(R.string.manage_skills_action))
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
            ) {
                items(skills, key = { it.id }) { skill ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectSkill(skill) }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            val isAsciiCmd = skill.commandName.all { it.code in 0..127 }
                            Text(
                                text = "/${skill.commandName}",
                                style = if (isAsciiCmd) {
                                    MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily)
                                } else {
                                    MaterialTheme.typography.labelLarge
                                },
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = skill.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (skill.description.isNotBlank()) {
                                Text(
                                    text = skill.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onManageSkills) {
                    Text(stringResource(R.string.manage_skills_action))
                }
            }
        }
    }
}

@Composable
private fun PendingAttachmentCard(
    attachment: ChatAttachment,
    onRemove: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
    ) {
        if (attachment.isImage && attachment.uriString.isNotBlank()) {
            AsyncImage(
                model = attachment.uriString,
                contentDescription = attachment.fileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(72.dp)
            )
        } else {
            Row(
                modifier = Modifier.padding(start = 10.dp, end = 28.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = attachment.fileName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = AttachmentHelper.formatSize(attachment.sizeBytes)
                            .ifBlank { stringResource(R.string.file_fallback_label) },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.remove_attachment_desc),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}
