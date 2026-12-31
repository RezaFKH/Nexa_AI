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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Shield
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.ChatAttachment
import com.example.data.model.LlmSkill
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VazirmatnFontFamily
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.ui.res.pluralStringResource
import com.example.util.AttachmentHelper
import com.example.util.BidiTextHelper
import com.example.util.ContextWindowEstimator
import com.example.util.DocumentPageParser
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
    termuxModeEnabled: Boolean = false,
    termuxConfirmBeforeRun: Boolean = true,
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
    onPickFile: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onInspectAttachment: (ChatAttachment) -> Unit = {},
    onToggleThinkMode: () -> Unit,
    onToggleSearchGrounding: () -> Unit,
    onToggleResearchMode: () -> Unit = {},
    onToggleTermuxMode: () -> Unit = {},
    onSetTermuxConfirmBeforeRun: (Boolean) -> Unit = {},
    onDisableTermuxMode: () -> Unit = {},
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val canSend = (text.isNotBlank() || pendingAttachments.isNotEmpty() || activeSkill != null) &&
        activeModelName != null
    val canUseSearch = activeModelName != null
    val searchActive = searchGroundingEnabled && canUseSearch
    val canUseResearch = activeModelName != null
    val researchActive = researchModeEnabled && canUseResearch
    val canUseTermux = activeModelName != null
    val termuxActive = termuxModeEnabled && canUseTermux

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
                        onInspect = { onInspectAttachment(att) },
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

            var allowFocus by remember { mutableStateOf(false) }
            var wasFocused by remember { mutableStateOf(false) }
            val inputFocusRequester = remember { FocusRequester() }

            LaunchedEffect(allowFocus) {
                if (allowFocus && !wasFocused) {
                    delay(450)
                    if (!wasFocused) {
                        allowFocus = false
                    }
                }
            }

            val appIsRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val hasPersianInput = remember(text) { BidiTextHelper.hasPersianScript(text) }
            val isRtlInput = remember(text, appIsRtl) {
                BidiTextHelper.isRtlLine(text, fallbackRtl = appIsRtl)
            }
            val inputLayoutDirection = BidiTextHelper.layoutDirectionFor(isRtlInput)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            allowFocus = true
                        }
                    }
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                if (text.isEmpty()) {
                    Text(
                        text = if (activeModelName != null) {
                            stringResource(R.string.composer_placeholder, activeModelName)
                        } else {
                            stringResource(R.string.composer_placeholder_no_model)
                        },
                        style = MaterialTheme.typography.bodyLarge.copy(
                            textDirection = if (appIsRtl) TextDirection.Rtl else TextDirection.Ltr,
                            textAlign = TextAlign.Start
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                CompositionLocalProvider(LocalLayoutDirection provides inputLayoutDirection) {
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontFamily = if (hasPersianInput) {
                                VazirmatnFontFamily
                            } else {
                                MaterialTheme.typography.bodyLarge.fontFamily
                            },
                            textDirection = if (isRtlInput) TextDirection.Rtl else TextDirection.Ltr,
                            textAlign = TextAlign.Start
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        maxLines = 6,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(inputFocusRequester)
                            .focusProperties { canFocus = allowFocus }
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    wasFocused = true
                                } else if (wasFocused) {
                                    wasFocused = false
                                    allowFocus = false
                                }
                            }
                            .testTag("chat_composer_input")
                    )
                }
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
                        .padding(end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = onPickFile,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("attach_file_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AttachFile,
                            contentDescription = stringResource(R.string.attach_file),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    ComposerModeToggle(
                        icon = Icons.Rounded.Psychology,
                        contentDescription = stringResource(R.string.think_mode_label),
                        active = thinkModeEnabled && supportsThinking,
                        available = supportsThinking,
                        activeContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        activeBorderColor = MaterialTheme.colorScheme.tertiary,
                        activeContentColor = MaterialTheme.colorScheme.tertiary,
                        testTag = "think_mode_toggle",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleThinkMode()
                        }
                    )

                    ComposerModeToggle(
                        icon = Icons.Rounded.Public,
                        contentDescription = stringResource(R.string.search_grounding_label),
                        active = searchActive,
                        available = canUseSearch,
                        activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        activeBorderColor = MaterialTheme.colorScheme.primary,
                        activeContentColor = MaterialTheme.colorScheme.primary,
                        testTag = "search_grounding_toggle",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleSearchGrounding()
                        }
                    )

                    ComposerModeToggle(
                        icon = Icons.Rounded.School,
                        contentDescription = stringResource(R.string.research_mode_label),
                        active = researchActive,
                        available = canUseResearch,
                        activeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        activeBorderColor = MaterialTheme.colorScheme.secondary,
                        activeContentColor = MaterialTheme.colorScheme.secondary,
                        testTag = "research_mode_toggle",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleResearchMode()
                        }
                    )

                    TermuxShellModeButton(
                        active = termuxActive,
                        available = canUseTermux,
                        confirmBeforeRun = termuxConfirmBeforeRun,
                        onActivate = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleTermuxMode()
                        },
                        onSelectManual = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSetTermuxConfirmBeforeRun(true)
                        },
                        onSelectAuto = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSetTermuxConfirmBeforeRun(false)
                        },
                        onTurnOff = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onDisableTermuxMode()
                        }
                    )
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
private fun ComposerModeToggle(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    available: Boolean,
    activeContainerColor: Color,
    activeBorderColor: Color,
    activeContentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        targetValue = if (active) activeContainerColor else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "${testTag}_bg"
    )
    val border by animateColorAsState(
        targetValue = if (active) activeBorderColor else MaterialTheme.colorScheme.outlineVariant,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "${testTag}_border"
    )
    val fg by animateColorAsState(
        targetValue = when {
            active -> activeContentColor
            available -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "${testTag}_fg"
    )

    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(bg)
                .border(1.dp, border, CircleShape)
                .alpha(if (available) 1f else 0.65f),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = fg,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun TermuxShellModeButton(
    active: Boolean,
    available: Boolean,
    confirmBeforeRun: Boolean,
    onActivate: () -> Unit,
    onSelectManual: () -> Unit,
    onSelectAuto: () -> Unit,
    onTurnOff: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }

    LaunchedEffect(active) {
        if (!active && showMenu) {
            showMenu = false
        }
    }

    val modeStatusLabel = stringResource(
        if (confirmBeforeRun) R.string.termux_mode_manual else R.string.termux_mode_auto
    )
    val baseLabel = stringResource(R.string.termux_mode_label)

    Box(contentAlignment = Alignment.Center) {
        ComposerModeToggle(
            icon = Icons.Rounded.Terminal,
            contentDescription = if (active) "$baseLabel · $modeStatusLabel" else baseLabel,
            active = active,
            available = available,
            activeContainerColor = com.example.ui.theme.EmeraldLive.copy(alpha = 0.18f),
            activeBorderColor = com.example.ui.theme.EmeraldLive,
            activeContentColor = com.example.ui.theme.EmeraldLive,
            testTag = "termux_mode_toggle",
            onClick = {
                if (active) {
                    showMenu = true
                } else {
                    onActivate()
                }
            }
        )

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            modifier = Modifier
                .width(248.dp)
                .testTag("termux_mode_menu")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(com.example.ui.theme.EmeraldLive)
                        )
                        Text(
                            text = stringResource(R.string.termux_menu_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = stringResource(
                            if (confirmBeforeRun) R.string.termux_mode_manual else R.string.termux_mode_auto
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (confirmBeforeRun) {
                            com.example.ui.theme.EmeraldLive
                        } else {
                            MaterialTheme.colorScheme.tertiary
                        }
                    )
                }

                TermuxModeMenuOption(
                    icon = Icons.Rounded.Shield,
                    title = stringResource(R.string.termux_mode_manual),
                    subtitle = stringResource(R.string.termux_mode_manual_desc),
                    selected = confirmBeforeRun,
                    accentColor = com.example.ui.theme.EmeraldLive,
                    testTag = "termux_mode_manual_option",
                    onClick = {
                        onSelectManual()
                        showMenu = false
                    }
                )

                TermuxModeMenuOption(
                    icon = Icons.Rounded.Bolt,
                    title = stringResource(R.string.termux_mode_auto),
                    subtitle = stringResource(R.string.termux_mode_auto_desc),
                    selected = !confirmBeforeRun,
                    accentColor = MaterialTheme.colorScheme.tertiary,
                    testTag = "termux_mode_auto_option",
                    onClick = {
                        onSelectAuto()
                        showMenu = false
                    }
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            showMenu = false
                            onTurnOff()
                        }
                        .padding(horizontal = 10.dp, vertical = 9.dp)
                        .testTag("termux_mode_turn_off_option"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.termux_mode_turn_off),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun TermuxModeMenuOption(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) accentColor.copy(alpha = 0.14f) else Color.Transparent
            )
            .border(
                width = 1.dp,
                color = if (selected) accentColor.copy(alpha = 0.45f) else Color.Transparent,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(16.dp)
            )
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
    onInspect: () -> Unit,
    onRemove: () -> Unit
) {
    val pageCountHint = remember(
        attachment.id,
        attachment.extractedText,
        attachment.pageImagesBase64.size
    ) {
        DocumentPageParser.extractPageCountHint(attachment)
    }
    val canInspect = remember(
        attachment.id,
        attachment.isImage,
        attachment.extractedText,
        attachment.pageImagesBase64.size,
        attachment.mimeType,
        attachment.fileName
    ) {
        !attachment.isImage && (
            !attachment.extractedText.isNullOrBlank() ||
                attachment.pageImagesBase64.isNotEmpty() ||
                DocumentPageParser.isPdfAttachment(attachment)
            )
    }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .then(
                if (canInspect) {
                    Modifier.clickable(role = Role.Button, onClick = onInspect)
                } else {
                    Modifier
                }
            )
            .testTag("pending_attachment_card_${attachment.id}")
    ) {
        if (attachment.isImage && attachment.uriString.isNotBlank()) {
            AsyncImage(
                model = attachment.uriString,
                contentDescription = attachment.fileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(72.dp)
            )
        } else {
            val sizeLabel = AttachmentHelper.formatSize(attachment.sizeBytes)
                .ifBlank { stringResource(R.string.file_fallback_label) }
            val pageLabel = pageCountHint?.let { count ->
                pluralStringResource(R.plurals.page_count_short, count, count)
            }
            val metaText = listOfNotNull(sizeLabel, pageLabel).joinToString(" • ")

            Row(
                modifier = Modifier.padding(start = 10.dp, end = 34.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (canInspect) Icons.Rounded.MenuBook else Icons.Rounded.Description,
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
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .minimumInteractiveComponentSize()
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onRemove)
                .padding(4.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)),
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
}
