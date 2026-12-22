package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.VazirmatnFontFamily
import com.example.util.BidiTextHelper
import kotlinx.coroutines.delay

@Composable
fun InChatSearchBar(
    visible: Boolean,
    query: String,
    activeMatchIndex: Int,
    matchCount: Int,
    onQueryChange: (String) -> Unit,
    onPreviousMatch: () -> Unit,
    onNextMatch: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(visible) {
        if (visible) {
            delay(80)
            runCatching { focusRequester.requestFocus() }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180, easing = FastOutSlowInEasing)) +
            expandVertically(tween(220, easing = FastOutSlowInEasing)),
        exit = fadeOut(tween(150, easing = FastOutSlowInEasing)) +
            shrinkVertically(tween(190, easing = FastOutSlowInEasing)),
        modifier = modifier
    ) {
        val appIsRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val hasPersian = remember(query) { BidiTextHelper.hasPersianScript(query) }
        val isRtlInput = remember(query, appIsRtl) {
            BidiTextHelper.isRtlLine(query, fallbackRtl = appIsRtl)
        }
        val inputLayoutDir = BidiTextHelper.layoutDirectionFor(isRtlInput)
        val hasMatches = matchCount > 0

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(
                    width = 1.dp,
                    color = if (query.isNotBlank() && !hasMatches) {
                        MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                    } else if (hasMatches) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(start = 10.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = if (hasMatches) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(19.dp)
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.in_chat_search_hint),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            textDirection = if (appIsRtl) TextDirection.Rtl else TextDirection.Ltr,
                            textAlign = TextAlign.Start
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                CompositionLocalProvider(LocalLayoutDirection provides inputLayoutDir) {
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontFamily = if (hasPersian) {
                                VazirmatnFontFamily
                            } else {
                                MaterialTheme.typography.bodyMedium.fontFamily
                            },
                            textDirection = if (isRtlInput) TextDirection.Rtl else TextDirection.Ltr,
                            textAlign = TextAlign.Start
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = { if (hasMatches) onNextMatch() }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .testTag("in_chat_search_input")
                    )
                }
            }

            if (query.isNotBlank()) {
                val counterLabel = if (hasMatches) {
                    stringResource(
                        R.string.in_chat_search_counter,
                        (activeMatchIndex + 1).coerceIn(1, matchCount),
                        matchCount
                    )
                } else {
                    stringResource(R.string.in_chat_search_no_matches)
                }
                Text(
                    text = counterLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasMatches) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    maxLines = 1,
                    modifier = Modifier.padding(end = 2.dp)
                )
            }

            IconButton(
                onClick = onPreviousMatch,
                enabled = hasMatches,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("in_chat_search_prev_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = stringResource(R.string.previous_match_desc),
                    modifier = Modifier.size(20.dp),
                    tint = if (hasMatches) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    }
                )
            }

            IconButton(
                onClick = onNextMatch,
                enabled = hasMatches,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("in_chat_search_next_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.next_match_desc),
                    modifier = Modifier.size(20.dp),
                    tint = if (hasMatches) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    }
                )
            }

            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("in_chat_search_close_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.close_search_desc),
                    modifier = Modifier.size(19.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
