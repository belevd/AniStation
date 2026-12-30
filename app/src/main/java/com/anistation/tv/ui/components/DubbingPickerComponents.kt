package com.anistation.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FilterAltOff
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anistation.tv.player.DubbingAvailableFilters
import com.anistation.tv.player.DubbingFilterState
import com.anistation.tv.player.DubbingPickerEntry
import com.anistation.tv.player.DubbingQualityFilter
import com.anistation.tv.player.DubbingType
import com.anistation.tv.ui.theme.AniColors

private val FilterChipShape = RoundedCornerShape(999.dp)
private val FilterCardShape = RoundedCornerShape(14.dp)
private val PickerRowShape = RoundedCornerShape(12.dp)
private val PillBadgeShape = RoundedCornerShape(8.dp)
private val FocusedBadgeScrim = Color(0x4D090B12)

/**
 * Compact D-pad-friendly filter bar for «Озвучка и плеер» (shared by DetailsScreen & AnimePlayerScreen).
 * Shows only rows & options relevant to the current title's available tracks.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DubbingFilterBar(
    availableFilters: DubbingAvailableFilters,
    filterState: DubbingFilterState,
    onSelectType: (DubbingType) -> Unit,
    onSelectQuality: (DubbingQualityFilter) -> Unit,
    onSelectPlayer: (String) -> Unit = {},
    showPlayerFilter: Boolean = false,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val hasVisibleRow = availableFilters.showTypeRow ||
        availableFilters.showQualityRow ||
        (showPlayerFilter && availableFilters.showPlayerRow)
    if (!hasVisibleRow) return

    val labelWidth = if (compact) 68.dp else 82.dp
    val rowSpacing = if (compact) 6.dp else 8.dp
    val bringIntoViewSpec = rememberTvEdgeBringIntoViewSpec(leadingMargin = 12.dp, trailingMargin = 16.dp)

    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoViewSpec) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(FilterCardShape)
                .background(AniColors.BgObsidian.copy(alpha = 0.65f))
                .border(1.dp, AniColors.BorderSubtle, FilterCardShape)
                .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 8.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(rowSpacing),
        ) {
            if (availableFilters.showTypeRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Тип",
                        fontSize = if (compact) 11.sp else 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AniColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(labelWidth),
                    )
                    Spacer(Modifier.width(6.dp))
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(
                            items = availableFilters.types,
                            key = { it.storedKey },
                        ) { typeOption ->
                            DubbingCompactFilterChip(
                                text = typeOption.labelRu,
                                selected = filterState.type == typeOption,
                                accentColor = AniColors.AccentCoral,
                                compact = compact,
                                modifier = Modifier.testTag("dub_filter_type_${typeOption.storedKey}"),
                                onClick = { onSelectType(typeOption) },
                            )
                        }
                    }
                }
            }

            if (availableFilters.showQualityRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Качество",
                        fontSize = if (compact) 11.sp else 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AniColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(labelWidth),
                    )
                    Spacer(Modifier.width(6.dp))
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(
                            items = DubbingQualityFilter.entries,
                            key = { it.storedKey },
                        ) { qualityOption ->
                            DubbingCompactFilterChip(
                                text = qualityOption.labelRu,
                                selected = filterState.quality == qualityOption,
                                accentColor = AniColors.AccentEmerald,
                                compact = compact,
                                modifier = Modifier.testTag("dub_filter_quality_${qualityOption.storedKey}"),
                                onClick = { onSelectQuality(qualityOption) },
                            )
                        }
                    }
                }
            }

            if (showPlayerFilter && availableFilters.showPlayerRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Плеер",
                        fontSize = if (compact) 11.sp else 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AniColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(labelWidth),
                    )
                    Spacer(Modifier.width(6.dp))
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(
                            items = availableFilters.players,
                            key = { it.key },
                        ) { playerOption ->
                            DubbingCompactFilterChip(
                                text = playerOption.label,
                                selected = filterState.playerKey == playerOption.key,
                                accentColor = AniColors.AccentCyan,
                                compact = compact,
                                modifier = Modifier.testTag("dub_filter_player_${playerOption.key}"),
                                onClick = { onSelectPlayer(playerOption.key) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DubbingCompactFilterChip(
    text: String,
    selected: Boolean,
    accentColor: Color,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.055f else 1f, tween(110), label = "dubFilterChipScale")

    val idleBg = if (selected) AniColors.GlassSurfaceSelected else AniColors.GlassSurface
    val textColor = when {
        focused -> Color.White
        selected -> Color.White
        else -> Color(0xFFD8E0EE)
    }
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        selected -> AniColors.GlassBorderSelected
        else -> AniColors.GlassBorder
    }

    // Single focus target (.clickable only, no chained .focusable()) placed before graphicsLayer
    // so BringIntoView bounds stay invariant during TV D-pad focus scaling.
    Box(
        modifier = modifier
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(FilterChipShape)
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, FilterChipShape)
                } else {
                    Modifier.background(idleBg, FilterChipShape)
                },
            )
            .border(1.5.dp, borderColor, FilterChipShape)
            .padding(
                horizontal = if (compact) 10.dp else 12.dp,
                vertical = if (compact) 5.dp else 6.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (focused) Color.White else accentColor),
                )
            }
            Text(
                text = text,
                color = textColor,
                fontSize = if (compact) 11.5.sp else 12.sp,
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Single selectable row for a merged or raw [DubbingPickerEntry].
 * Shows translation name, quality badge (1080p+/720p), episode count, and player/backup badge (e.g. «CVH +3»).
 */
@Composable
fun DubbingPickerEntryRow(
    entry: DubbingPickerEntry,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    compact: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val focusProgress = animateFloatAsState(if (focused) 1f else 0f, tween(120), label = "dubRowScale")

    val idleBg = if (isSelected) AniColors.GlassSurfaceSelected else AniColors.GlassSurface
    val textColor = Color.White
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        isSelected -> AniColors.GlassBorderSelected
        else -> AniColors.GlassBorder
    }

    val focusModifier = if (focusRequester != null) {
        Modifier.focusRequester(focusRequester)
    } else {
        Modifier
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dub_picker_row_${entry.primaryGroupIndex}")
            .then(focusModifier)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val p = focusProgress.value
                scaleX = 1f + 0.012f * p
                scaleY = 1f + 0.022f * p
            }
            .clip(PickerRowShape)
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, PickerRowShape)
                } else {
                    Modifier.background(idleBg, PickerRowShape)
                },
            )
            .border(1.5.dp, borderColor, PickerRowShape)
            .padding(
                horizontal = if (compact) 12.dp else 16.dp,
                vertical = if (compact) 10.dp else 12.dp,
            ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (entry.isUserPreferred) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = "Часто выбираете",
                    tint = if (focused) Color.White else AniColors.AccentGold,
                    modifier = Modifier.size(if (compact) 14.dp else 16.dp),
                )
            }
            Text(
                text = entry.displayTitle,
                style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                fontWeight = if (focused || isSelected) FontWeight.Bold else FontWeight.SemiBold,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(if (compact) 8.dp else 12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp),
        ) {
            entry.qualityBadge?.takeIf { it.isNotBlank() }?.let { hint ->
                val badgeBg = when {
                    focused -> FocusedBadgeScrim
                    entry.isFullHd -> AniColors.AccentEmerald.copy(alpha = 0.18f)
                    else -> AniColors.BgObsidian.copy(alpha = 0.60f)
                }
                val badgeTextColor = when {
                    focused -> Color.White
                    entry.isFullHd -> AniColors.AccentEmerald
                    else -> AniColors.TextSecondary
                }
                Box(
                    modifier = Modifier
                        .clip(PillBadgeShape)
                        .background(badgeBg)
                        .padding(horizontal = if (compact) 6.dp else 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = hint,
                        fontSize = if (compact) 10.sp else 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = badgeTextColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Player + backup players badge (e.g. "CVH +3" or "Kodik")
            val hasBackups = entry.backupCount > 0
            val playerBadgeBg = when {
                focused -> FocusedBadgeScrim
                hasBackups -> AniColors.AccentGold.copy(alpha = 0.16f)
                else -> AniColors.BgObsidian.copy(alpha = 0.60f)
            }
            val playerBadgeText = when {
                focused -> Color.White
                hasBackups -> AniColors.AccentGold
                else -> AniColors.TextSecondary
            }
            Box(
                modifier = Modifier
                    .widthIn(max = if (compact) 96.dp else 130.dp)
                    .clip(PillBadgeShape)
                    .background(playerBadgeBg)
                    .padding(horizontal = if (compact) 6.dp else 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = entry.playerSummary,
                    fontSize = if (compact) 10.sp else 11.sp,
                    fontWeight = if (hasBackups || focused) FontWeight.Bold else FontWeight.SemiBold,
                    color = playerBadgeText,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Episode count badge
            Box(
                modifier = Modifier
                    .clip(PillBadgeShape)
                    .background(
                        if (focused) FocusedBadgeScrim
                        else AniColors.BgObsidian.copy(alpha = 0.60f),
                    )
                    .padding(horizontal = if (compact) 7.dp else 9.dp, vertical = 3.dp),
            ) {
                Text(
                    text = "${entry.episodeCount} сер.",
                    fontSize = if (compact) 10.5.sp else 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (focused) Color.White else AniColors.AccentCyan,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Выбрано",
                    tint = if (focused) Color.White else AniColors.AccentEmerald,
                    modifier = Modifier.size(if (compact) 17.dp else 20.dp),
                )
            }
        }
    }
}

/**
 * Empty state shown when a combination of active filters matches no tracks.
 */
@Composable
fun DubbingPickerEmptyState(
    onResetFilters: () -> Unit,
    modifier: Modifier = Modifier,
    resetFocusRequester: FocusRequester? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(FilterCardShape)
            .background(AniColors.BgCard.copy(alpha = 0.7f))
            .border(1.dp, AniColors.BorderSubtle, FilterCardShape)
            .padding(horizontal = 20.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Нет озвучек по выбранным фильтрам",
            style = MaterialTheme.typography.titleMedium,
            color = AniColors.TextPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "Попробуйте изменить тип перевода, качество или выбрать «Авто (лучший)»",
            style = MaterialTheme.typography.bodyMedium,
            color = AniColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        TvActionButton(
            text = "Сбросить фильтры",
            icon = Icons.Rounded.FilterAltOff,
            primary = true,
            modifier = Modifier
                .testTag("dub_picker_empty_reset")
                .then(if (resetFocusRequester != null) Modifier.focusRequester(resetFocusRequester) else Modifier),
            onClick = onResetFilters,
        )
    }
}
