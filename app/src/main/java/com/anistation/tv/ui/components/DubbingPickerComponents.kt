package com.anistation.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FilterAltOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
private val PickerRowShape = RoundedCornerShape(12.dp)
private val PillBadgeShape = RoundedCornerShape(8.dp)

/**
 * Compact D-pad-friendly filter bar for «Озвучка и плеер» (shared by DetailsScreen & AnimePlayerScreen).
 * Shows only rows & options relevant to the current title's available tracks.
 */
@Composable
fun DubbingFilterBar(
    availableFilters: DubbingAvailableFilters,
    filterState: DubbingFilterState,
    onSelectType: (DubbingType) -> Unit,
    onSelectQuality: (DubbingQualityFilter) -> Unit,
    onSelectPlayer: (String) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (!availableFilters.hasAnyFilterRow) return

    val labelWidth = if (compact) 58.dp else 72.dp
    val rowSpacing = if (compact) 6.dp else 8.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AniColors.BgObsidian.copy(alpha = 0.65f))
            .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(14.dp))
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
                    color = AniColors.TextMuted,
                    maxLines = 1,
                    modifier = Modifier.width(labelWidth),
                )
                LazyRow(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 3.dp, vertical = 2.dp),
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
                    color = AniColors.TextMuted,
                    maxLines = 1,
                    modifier = Modifier.width(labelWidth),
                )
                LazyRow(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 3.dp, vertical = 2.dp),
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

        if (availableFilters.showPlayerRow) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Плеер",
                    fontSize = if (compact) 11.sp else 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AniColors.TextMuted,
                    maxLines = 1,
                    modifier = Modifier.width(labelWidth),
                )
                LazyRow(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 3.dp, vertical = 2.dp),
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
    val scaleState = animateFloatAsState(if (focused) 1.04f else 1f, tween(110), label = "dubFilterChipScale")

    val bg = when {
        focused -> Color.White
        selected -> accentColor.copy(alpha = 0.24f)
        else -> AniColors.BgCard
    }
    val textColor = when {
        focused -> AniColors.BgObsidian
        selected -> Color.White
        else -> AniColors.TextSecondary
    }
    val borderColor = when {
        focused -> Color.White
        selected -> accentColor
        else -> AniColors.BorderSubtle
    }

    // Single focus target (.clickable only, no chained .focusable()) placed before graphicsLayer
    // so BringIntoView bounds stay invariant during TV D-pad focus scaling.
    Box(
        modifier = modifier
            .clip(FilterChipShape)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .background(bg)
            .border(1.5.dp, borderColor, FilterChipShape)
            .padding(
                horizontal = if (compact) 10.dp else 12.dp,
                vertical = if (compact) 5.dp else 6.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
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
    val scaleState = animateFloatAsState(if (focused) 1.02f else 1f, tween(120), label = "dubRowScale")

    val bg = when {
        focused -> Color.White
        isSelected -> AniColors.AccentCoralSoft
        else -> AniColors.BgCard
    }
    val textColor = if (focused) AniColors.BgObsidian else Color.White
    val borderColor = when {
        focused -> Color.White
        isSelected -> AniColors.AccentCoral
        else -> AniColors.BorderSubtle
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
            .clip(PickerRowShape)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .background(bg)
            .border(2.dp, borderColor, PickerRowShape)
            .padding(
                horizontal = if (compact) 12.dp else 16.dp,
                vertical = if (compact) 10.dp else 12.dp,
            ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = entry.displayTitle,
            style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(if (compact) 8.dp else 12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp),
        ) {
            entry.qualityBadge?.takeIf { it.isNotBlank() }?.let { hint ->
                val badgeBg = when {
                    focused && entry.isFullHd -> AniColors.AccentEmerald.copy(alpha = 0.22f)
                    focused -> Color(0x1A090B12)
                    entry.isFullHd -> AniColors.AccentEmerald.copy(alpha = 0.20f)
                    else -> AniColors.BgObsidian.copy(alpha = 0.65f)
                }
                val badgeTextColor = when {
                    focused && entry.isFullHd -> Color(0xFF047857)
                    focused -> Color(0xFF475569)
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
                    )
                }
            }

            // Player + backup players badge (e.g. "CVH +3" or "Kodik")
            val hasBackups = entry.backupCount > 0
            val playerBadgeBg = when {
                focused && hasBackups -> AniColors.AccentGold.copy(alpha = 0.24f)
                focused -> Color(0x1A090B12)
                hasBackups -> AniColors.AccentGold.copy(alpha = 0.16f)
                else -> AniColors.BgObsidian.copy(alpha = 0.65f)
            }
            val playerBadgeText = when {
                focused && hasBackups -> Color(0xFF92400E)
                focused -> Color(0xFF334155)
                hasBackups -> AniColors.AccentGold
                else -> AniColors.TextSecondary
            }
            Box(
                modifier = Modifier
                    .clip(PillBadgeShape)
                    .background(playerBadgeBg)
                    .padding(horizontal = if (compact) 6.dp else 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = entry.playerSummary,
                    fontSize = if (compact) 10.sp else 11.sp,
                    fontWeight = if (hasBackups) FontWeight.Bold else FontWeight.SemiBold,
                    color = playerBadgeText,
                    maxLines = 1,
                )
            }

            // Episode count badge
            Box(
                modifier = Modifier
                    .clip(PillBadgeShape)
                    .background(
                        if (focused) Color(0x1A090B12)
                        else AniColors.BgObsidian.copy(alpha = 0.65f),
                    )
                    .padding(horizontal = if (compact) 7.dp else 9.dp, vertical = 3.dp),
            ) {
                Text(
                    text = "${entry.episodeCount} сер.",
                    fontSize = if (compact) 10.5.sp else 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (focused) Color(0xFF334155) else AniColors.AccentCyan,
                    maxLines = 1,
                )
            }

            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Выбрано",
                    tint = if (focused) AniColors.AccentCoral else AniColors.AccentEmerald,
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
            .clip(RoundedCornerShape(14.dp))
            .background(AniColors.BgCard.copy(alpha = 0.7f))
            .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(14.dp))
            .padding(horizontal = 20.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Нет озвучек по выбранным фильтрам",
            style = MaterialTheme.typography.titleMedium,
            color = AniColors.TextPrimary,
        )
        Text(
            text = "Попробуйте изменить тип перевода, качество или выбрать «Авто (лучший)»",
            style = MaterialTheme.typography.bodyMedium,
            color = AniColors.TextSecondary,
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
