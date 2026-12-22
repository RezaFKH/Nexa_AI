package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.Icon
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.VazirmatnFontFamily
import com.example.util.BidiTextHelper

@Composable
fun ThinkingAccordion(
    thinkingText: String,
    isThinkingStreaming: Boolean,
    modifier: Modifier = Modifier,
    highlightQuery: String = "",
    isActiveSearchMatch: Boolean = false
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val hasThinkingMatch = remember(thinkingText, highlightQuery) {
        highlightQuery.isNotBlank() && thinkingText.contains(highlightQuery.trim(), ignoreCase = true)
    }

    LaunchedEffect(hasThinkingMatch, isActiveSearchMatch) {
        if (hasThinkingMatch && isActiveSearchMatch) {
            expanded = true
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "think_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "think_alpha"
    )

    val tertiary = MaterialTheme.colorScheme.tertiary
    val container = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.42f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(container)
            .border(
                width = 1.dp,
                color = tertiary.copy(alpha = if (isThinkingStreaming) pulseAlpha * 0.65f else 0.30f),
                shape = RoundedCornerShape(16.dp)
            )
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable { expanded = !expanded }
                .testTag("thinking_accordion_toggle")
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Psychology,
                    contentDescription = null,
                    tint = tertiary,
                    modifier = Modifier
                        .size(18.dp)
                        .alpha(if (isThinkingStreaming) pulseAlpha else 1f)
                )
                Text(
                    text = if (isThinkingStreaming) {
                        stringResource(R.string.thinking_in_progress)
                    } else {
                        stringResource(R.string.thought_process_title)
                    },
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = tertiary
                )
                if (hasThinkingMatch) {
                    Text(
                        text = stringResource(R.string.search_match_in_thoughts),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = stringResource(
                    if (expanded) R.string.collapse_thoughts else R.string.expand_thoughts
                ),
                tint = tertiary,
                modifier = Modifier.size(20.dp)
            )
        }

        AnimatedVisibility(
            visible = expanded && thinkingText.isNotBlank(),
            enter = fadeIn(tween(180)) + expandVertically(
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
            ),
            exit = fadeOut(tween(150)) + shrinkVertically()
        ) {
            val dominantRtl = remember(thinkingText) { BidiTextHelper.hasPersianScript(thinkingText) }
            val lines = remember(thinkingText) { thinkingText.lines() }
            val highlightState = if (highlightQuery.isNotBlank()) {
                InChatSearchHighlight(
                    query = highlightQuery,
                    background = if (isActiveSearchMatch) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    },
                    foreground = if (isActiveSearchMatch) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    }
                )
            } else {
                InChatSearchHighlight()
            }
            CompositionLocalProvider(LocalInChatSearchHighlight provides highlightState) {
                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                    ) {
                        MarkdownLinesColumn(
                            lines = lines,
                            dominantRtl = dominantRtl,
                            textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            baseBodyStyle = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = if (dominantRtl) VazirmatnFontFamily else MaterialTheme.typography.bodySmall.fontFamily
                            )
                        )
                    }
                }
            }
        }
    }
}
