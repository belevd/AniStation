package com.anistation.tv.player

import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Tracks
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeMetadataEnricher
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.EpisodeTag
import com.anistation.tv.domain.model.VideoStream
import com.anistation.tv.ui.components.DubbingFilterBar
import com.anistation.tv.ui.components.DubbingPickerEmptyState
import com.anistation.tv.ui.components.DubbingPickerEntryRow
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.formatTimeMs
import com.anistation.tv.ui.theme.AniColors

internal sealed interface PlayerQualityOption {
    val id: String
    val label: String
    val detail: String?
    val rank: Int

    data object Auto : PlayerQualityOption {
        override val id: String = "auto"
        override val label: String = "Авто"
        override val detail: String = "Подстраивается под сеть"
        override val rank: Int = 0
    }

    data class StreamChoice(val stream: VideoStream) : PlayerQualityOption {
        override val id: String = "stream:${stream.url}"
        override val label: String = stream.qualityLabel
        override val detail: String = when {
            stream.isDash -> "DASH поток"
            stream.isHls -> "HLS поток"
            else -> "MP4 поток"
        }
        override val rank: Int = stream.qualityRank
    }

    data class HlsTrackChoice(
        val group: Tracks.Group,
        val trackIndex: Int,
        val height: Int,
        val bitrateBps: Int,
    ) : PlayerQualityOption {
        override val id: String = "track:${height}_$trackIndex"
        override val label: String = PlayerLogic.formatResolutionLabel(height)
        override val detail: String? = bitrateBps.takeIf { it > 0 }?.let {
            val mbps = it / 1_000_000.0
            if (mbps >= 1.0) String.format(java.util.Locale.US, "%.1f Мбит/с", mbps)
            else "${it / 1000} Кбит/с"
        }
        override val rank: Int = height
    }
}

@Composable
internal fun PlayerQualityModal(
    qualityOptions: List<PlayerQualityOption>,
    availableStreamsCount: Int,
    selectedStreamUrl: String?,
    selectedHlsTrackHeight: Int?,
    activeVideoHeight: Int,
    qualityMenuFocus: FocusRequester,
    onSelectOption: (PlayerQualityOption) -> Unit,
    onClose: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xBB000000)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .padding(vertical = 20.dp)
                .heightIn(max = 460.dp),
            shape = RoundedCornerShape(20.dp),
            color = AniColors.BgSurface,
            border = BorderStroke(1.5.dp, AniColors.BorderSubtle),
        ) {
            Column(
                modifier = Modifier
                    .width(420.dp)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Качество видео", style = MaterialTheme.typography.headlineSmall)
                if (activeVideoHeight > 0) {
                    Text(
                        text = "Сейчас воспроизводится: ${PlayerLogic.formatResolutionLabel(activeVideoHeight)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.AccentCyan,
                    )
                }
                val focusTargetIdx = qualityOptions.indexOfFirst { opt ->
                    when (opt) {
                        PlayerQualityOption.Auto -> availableStreamsCount <= 1 && selectedHlsTrackHeight == null
                        is PlayerQualityOption.StreamChoice ->
                            opt.stream.url == selectedStreamUrl && (availableStreamsCount > 1 || selectedHlsTrackHeight != null)
                        is PlayerQualityOption.HlsTrackChoice -> selectedHlsTrackHeight == opt.height
                    }
                }.coerceAtLeast(0)

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    qualityOptions.forEachIndexed { idx, option ->
                        val isSelected = when (option) {
                            PlayerQualityOption.Auto -> availableStreamsCount <= 1 && selectedHlsTrackHeight == null
                            is PlayerQualityOption.StreamChoice ->
                                option.stream.url == selectedStreamUrl && (availableStreamsCount > 1 || selectedHlsTrackHeight != null)
                            is PlayerQualityOption.HlsTrackChoice -> selectedHlsTrackHeight == option.height
                        }
                        val label = if (option.detail != null) "${option.label}  •  ${option.detail}" else option.label
                        TvActionButton(
                            text = label,
                            selected = isSelected,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (idx == focusTargetIdx) Modifier.focusRequester(qualityMenuFocus) else Modifier),
                            onClick = { onSelectOption(option) },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                TvActionButton(
                    text = "Закрыть",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onClose,
                )
            }
        }
    }
}

@Composable
internal fun PlayerSubtitleModal(
    subtitleSizeSp: Int,
    subtitleBgOpacity: Int,
    subtitleMenuFocus: FocusRequester,
    onSelectSize: (SubtitleSizePreset) -> Unit,
    onSelectBg: (SubtitleBgPreset) -> Unit,
    onClose: () -> Unit,
) {
    val currentSizePreset = SubtitleSizePreset.fromSp(subtitleSizeSp)
    val currentBgPreset = SubtitleBgPreset.fromOpacity(subtitleBgOpacity)
    val selectedSizeIdx = SubtitleSizePreset.entries.indexOf(currentSizePreset).coerceAtLeast(0)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xBB000000)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .padding(vertical = 20.dp)
                .heightIn(max = 460.dp),
            shape = RoundedCornerShape(20.dp),
            color = AniColors.BgSurface,
            border = BorderStroke(1.5.dp, AniColors.BorderSubtle),
        ) {
            Column(
                modifier = Modifier
                    .width(580.dp)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Субтитры", style = MaterialTheme.typography.headlineSmall)

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF1A2236))
                            .padding(vertical = 12.dp, horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val previewBgAlpha = subtitleBgOpacity.coerceIn(0, 100) / 100f
                        Text(
                            text = "Пример отображения субтитров",
                            color = Color.White,
                            fontSize = subtitleSizeSp.coerceIn(14, 34).sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = previewBgAlpha))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }

                    Text(
                        text = "Размер шрифта",
                        style = MaterialTheme.typography.labelLarge,
                        color = AniColors.TextSecondary,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SubtitleSizePreset.entries.chunked(2).forEachIndexed { rowIdx, rowPresets ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowPresets.forEachIndexed { colIdx, preset ->
                                    val idx = rowIdx * 2 + colIdx
                                    val isSelected = preset == currentSizePreset
                                    TvActionButton(
                                        text = preset.labelRu,
                                        selected = isSelected,
                                        modifier = Modifier
                                            .weight(1f)
                                            .then(if (idx == selectedSizeIdx) Modifier.focusRequester(subtitleMenuFocus) else Modifier),
                                        onClick = { onSelectSize(preset) },
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = "Фон подложки",
                        style = MaterialTheme.typography.labelLarge,
                        color = AniColors.TextSecondary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SubtitleBgPreset.entries.forEach { preset ->
                            val isSelected = preset == currentBgPreset
                            val compactLabel = when (preset) {
                                SubtitleBgPreset.NONE -> "Нет"
                                SubtitleBgPreset.SEMI -> "Полупрозр."
                                SubtitleBgPreset.SOLID -> "Тёмный"
                            }
                            TvActionButton(
                                text = compactLabel,
                                selected = isSelected,
                                modifier = Modifier.weight(1f),
                                onClick = { onSelectBg(preset) },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
                TvActionButton(
                    text = "Закрыть",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onClose,
                )
            }
        }
    }
}

@Composable
internal fun PlayerVideoEnhancePanel(
    currentVideoEnhanceMode: VideoEnhanceMode,
    currentVideoEnhanceIntensity: Int,
    currentVideoEnhanceMaxSource: VideoEnhanceMaxSource,
    compareOriginalActive: Boolean,
    runtimeEnhanceStatus: VideoEnhanceLogic.RuntimeStatus,
    videoEnhanceMenuFocus: FocusRequester,
    onToggleMode: () -> Unit,
    onStepIntensity: (Int) -> Unit,
    onCycleIntensity: () -> Unit,
    onCycleMaxSource: () -> Unit,
    onToggleCompare: () -> Unit,
    onClose: () -> Unit,
) {
    val badgeAccent = when (runtimeEnhanceStatus.state) {
        VideoEnhanceLogic.RuntimeState.ACTIVE -> AniColors.AccentEmerald
        VideoEnhanceLogic.RuntimeState.AUTO_SKIPPED_HIGH_QUALITY -> AniColors.AccentCyan
        VideoEnhanceLogic.RuntimeState.COMPARE_ORIGINAL -> AniColors.AccentGold
        VideoEnhanceLogic.RuntimeState.OFF -> AniColors.TextSecondary
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("player_video_enhance_panel"),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .width(420.dp)
                .fillMaxHeight()
                .background(Color(0xDE0E1320))
                .border(1.dp, AniColors.BorderSubtle)
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Улучшение изображения",
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                TvActionButton(
                    text = "Закрыть",
                    onClick = onClose,
                )
            }

            Spacer(Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("player_video_enhance_status_badge")
                    .clip(RoundedCornerShape(10.dp))
                    .background(badgeAccent.copy(alpha = 0.14f))
                    .border(1.dp, badgeAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = runtimeEnhanceStatus.panelBadgeText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PlayerSettingsRow(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "Улучшение изображения",
                    subtitle = if (currentVideoEnhanceMode.isEnabled) {
                        "Включено • нажмите, чтобы выключить"
                    } else {
                        "Выключено • нажмите, чтобы включить"
                    },
                    active = currentVideoEnhanceMode.isEnabled,
                    showChevron = false,
                    modifier = Modifier
                        .testTag("player_video_enhance_toggle")
                        .focusRequester(videoEnhanceMenuFocus),
                    onClick = onToggleMode,
                )

                if (currentVideoEnhanceMode.isEnabled) {
                    VideoEnhanceIntensityStepper(
                        intensityPercent = currentVideoEnhanceIntensity,
                        modifier = Modifier.testTag("player_video_enhance_intensity"),
                        onStep = onStepIntensity,
                        onCycle = onCycleIntensity,
                    )

                    PlayerSettingsRow(
                        icon = Icons.Rounded.HighQuality,
                        title = "Порог качества",
                        subtitle = currentVideoEnhanceMaxSource.labelRu,
                        active = currentVideoEnhanceMaxSource == VideoEnhanceMaxSource.UP_TO_720P,
                        showChevron = false,
                        trailingIcon = Icons.Rounded.Sync,
                        modifier = Modifier.testTag("player_video_enhance_max_source"),
                        onClick = onCycleMaxSource,
                    )

                    if (
                        runtimeEnhanceStatus.state == VideoEnhanceLogic.RuntimeState.ACTIVE ||
                        runtimeEnhanceStatus.state == VideoEnhanceLogic.RuntimeState.COMPARE_ORIGINAL
                    ) {
                        PlayerSettingsRow(
                            icon = Icons.Rounded.Tune,
                            title = if (compareOriginalActive) "Показан оригинал (До)" else "Сравнить: До / После",
                            subtitle = if (compareOriginalActive) {
                                "Нажмите, чтобы вернуть улучшение"
                            } else {
                                "Мгновенно переключить на оригинал без перезагрузки"
                            },
                            active = compareOriginalActive,
                            showChevron = false,
                            modifier = Modifier.testTag("player_video_enhance_compare"),
                            onClick = onToggleCompare,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlayerAudioBoostModal(
    currentAudioBoost: AudioBoostPreset,
    audioBoostMenuFocus: FocusRequester,
    onSelectPreset: (AudioBoostPreset) -> Unit,
    onClose: () -> Unit,
) {
    val selectedBoostIdx = AudioBoostPreset.entries
        .indexOf(currentAudioBoost)
        .coerceAtLeast(0)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xBB000000)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .padding(vertical = 20.dp)
                .heightIn(max = 460.dp),
            shape = RoundedCornerShape(20.dp),
            color = AniColors.BgSurface,
            border = BorderStroke(1.5.dp, AniColors.BorderSubtle),
        ) {
            Column(
                modifier = Modifier
                    .width(380.dp)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Усиление звука", style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = "Поднимает громкость тихих диалогов поверх аудиопотока (Ночной режим)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AniColors.TextSecondary,
                )
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AudioBoostPreset.entries.forEachIndexed { idx, preset ->
                        val isSelected = preset == currentAudioBoost
                        TvActionButton(
                            text = preset.labelRu,
                            selected = isSelected,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("player_audio_boost_option_${preset.gainDb}")
                                .then(if (idx == selectedBoostIdx) Modifier.focusRequester(audioBoostMenuFocus) else Modifier),
                            onClick = { onSelectPreset(preset) },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                TvActionButton(
                    text = "Закрыть",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onClose,
                )
            }
        }
    }
}

@Composable
internal fun PlayerSleepTimerModal(
    sleepTimerMode: SleepTimerMode,
    sleepRemainingSecProvider: () -> Int,
    sleepRemainingEpisodes: Int,
    sleepMenuFocus: FocusRequester,
    onSelectMode: (SleepTimerMode) -> Unit,
    onClose: () -> Unit,
) {
    val selectedSleepIdx = SleepTimerMode.entries
        .indexOf(sleepTimerMode)
        .coerceAtLeast(0)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xBB000000)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .padding(vertical = 20.dp)
                .heightIn(max = 460.dp),
            shape = RoundedCornerShape(20.dp),
            color = AniColors.BgSurface,
            border = BorderStroke(1.5.dp, AniColors.BorderSubtle),
        ) {
            Column(
                modifier = Modifier
                    .width(360.dp)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Таймер сна", style = MaterialTheme.typography.headlineSmall)
                SleepTimerStatusSubtitle(
                    sleepTimerMode = sleepTimerMode,
                    sleepRemainingSecProvider = sleepRemainingSecProvider,
                    sleepRemainingEpisodes = sleepRemainingEpisodes,
                )
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SleepTimerMode.entries.forEachIndexed { idx, mode ->
                        val isSelected = mode == sleepTimerMode
                        TvActionButton(
                            text = mode.labelRu,
                            selected = isSelected,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (idx == selectedSleepIdx) Modifier.focusRequester(sleepMenuFocus) else Modifier),
                            onClick = { onSelectMode(mode) },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                TvActionButton(
                    text = "Закрыть",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onClose,
                )
            }
        }
    }
}

@Composable
private fun SleepTimerStatusSubtitle(
    sleepTimerMode: SleepTimerMode,
    sleepRemainingSecProvider: () -> Int,
    sleepRemainingEpisodes: Int,
) {
    val remainingSec = if (sleepTimerMode.durationMinutes != null) sleepRemainingSecProvider() else 0
    val activeStatus = when {
        sleepTimerMode.durationMinutes != null && remainingSec > 0 ->
            "Осталось: ${formatTimeMs(remainingSec * 1000L)}"
        sleepTimerMode.episodesCount != null && sleepRemainingEpisodes > 0 ->
            "Осталось серий: $sleepRemainingEpisodes"
        else -> "Остановит плеер и сохранит прогресс"
    }
    Text(
        text = activeStatus,
        style = MaterialTheme.typography.bodyMedium,
        color = if (sleepTimerMode != SleepTimerMode.OFF) AniColors.AccentCyan else AniColors.TextSecondary,
    )
}

@Composable
internal fun PlayerSettingsDrawer(
    hasMultipleGroups: Boolean,
    dubbingSubtitle: String,
    useWebViewFallback: Boolean,
    hasFallbackIframe: Boolean,
    currentQualityBadge: String,
    runtimeEnhanceStatus: VideoEnhanceLogic.RuntimeStatus,
    aspectMode: VideoAspectMode,
    playbackSpeed: Float,
    currentAudioBoost: AudioBoostPreset,
    subtitleSizeSp: Int,
    subtitleBgOpacity: Int,
    debugHudSettingEnabled: Boolean,
    showDebugHud: Boolean,
    sleepTimerMode: SleepTimerMode,
    sleepRemainingSecProvider: () -> Int,
    sleepRemainingEpisodes: Int,
    scrollState: ScrollState,
    settingsDrawerFocus: FocusRequester,
    settingsDubbingFocus: FocusRequester,
    settingsStreamSourceFocus: FocusRequester? = null,
    streamSourceSubtitle: String? = null,
    hasMultipleStreamSources: Boolean = false,
    onOpenStreamSource: (() -> Unit)? = null,
    settingsQualityFocus: FocusRequester,
    settingsVideoEnhanceFocus: FocusRequester,
    settingsAudioBoostFocus: FocusRequester,
    settingsSubtitlesFocus: FocusRequester,
    settingsSleepFocus: FocusRequester,
    onOpenDubbing: () -> Unit,
    onOpenQuality: () -> Unit,
    onOpenVideoEnhance: () -> Unit,
    onCycleAspectMode: () -> Unit,
    onCycleSpeed: () -> Unit,
    onOpenAudioBoost: () -> Unit,
    onOpenSubtitles: () -> Unit,
    onToggleDebugHud: () -> Unit,
    onOpenSleep: () -> Unit,
    onTogglePlayerMode: () -> Unit,
    episodesCount: Int = 0,
    onOpenEpisodes: (() -> Unit)? = null,
    onExitPlayer: () -> Unit,
    onClose: () -> Unit,
) {
    val firstFocusTarget = when {
        hasMultipleGroups -> "dubbing"
        !useWebViewFallback -> "quality"
        else -> "sleep"
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x99000000)),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .width(400.dp)
                .fillMaxHeight()
                .background(AniColors.BgSurface)
                .border(1.dp, AniColors.BorderSubtle)
                .padding(20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Настройки",
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                TvActionButton(
                    text = "Закрыть",
                    onClick = onClose,
                )
            }
            Spacer(Modifier.height(14.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasMultipleGroups) {
                    PlayerSettingsRow(
                        icon = Icons.Rounded.RecordVoiceOver,
                        title = "Озвучка",
                        subtitle = dubbingSubtitle,
                        showChevron = true,
                        modifier = Modifier
                            .testTag("player_settings_dubbing_row")
                            .focusRequester(settingsDubbingFocus)
                            .then(
                                if (firstFocusTarget == "dubbing") {
                                    Modifier.focusRequester(settingsDrawerFocus)
                                } else {
                                    Modifier
                                },
                            ),
                        onClick = onOpenDubbing,
                    )
                }

                if (hasMultipleStreamSources && onOpenStreamSource != null && streamSourceSubtitle != null) {
                    PlayerSettingsRow(
                        icon = Icons.Rounded.Dns,
                        title = "Источник потока",
                        subtitle = streamSourceSubtitle,
                        showChevron = true,
                        modifier = Modifier
                            .testTag("player_settings_stream_source_row")
                            .then(
                                if (settingsStreamSourceFocus != null) {
                                    Modifier.focusRequester(settingsStreamSourceFocus)
                                } else {
                                    Modifier
                                },
                            ),
                        onClick = onOpenStreamSource,
                    )
                }

                if (!useWebViewFallback) {
                    PlayerSettingsRow(
                        icon = Icons.Rounded.HighQuality,
                        title = "Качество видео",
                        subtitle = currentQualityBadge,
                        showChevron = true,
                        modifier = Modifier
                            .focusRequester(settingsQualityFocus)
                            .then(
                                if (firstFocusTarget == "quality") {
                                    Modifier.focusRequester(settingsDrawerFocus)
                                } else {
                                    Modifier
                                },
                            ),
                        onClick = onOpenQuality,
                    )

                    PlayerSettingsRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "Улучшение изображения",
                        subtitle = runtimeEnhanceStatus.settingsRowSubtitle,
                        active = runtimeEnhanceStatus.state == VideoEnhanceLogic.RuntimeState.ACTIVE,
                        showChevron = true,
                        modifier = Modifier
                            .testTag("player_settings_video_enhance_row")
                            .focusRequester(settingsVideoEnhanceFocus),
                        onClick = onOpenVideoEnhance,
                    )

                    PlayerSettingsRow(
                        icon = Icons.Rounded.AspectRatio,
                        title = "Формат кадра",
                        subtitle = aspectMode.labelRu,
                        active = aspectMode != VideoAspectMode.FIT,
                        showChevron = false,
                        trailingIcon = Icons.Rounded.Sync,
                        onClick = onCycleAspectMode,
                    )

                    PlayerSettingsRow(
                        icon = Icons.Rounded.Speed,
                        title = "Скорость воспроизведения",
                        subtitle = "${playbackSpeed}x",
                        active = playbackSpeed != 1.0f,
                        showChevron = false,
                        trailingIcon = Icons.Rounded.Sync,
                        onClick = onCycleSpeed,
                    )

                    PlayerSettingsRow(
                        icon = Icons.AutoMirrored.Rounded.VolumeUp,
                        title = "Усиление звука",
                        subtitle = currentAudioBoost.labelRu,
                        active = currentAudioBoost != AudioBoostPreset.OFF,
                        showChevron = true,
                        modifier = Modifier
                            .testTag("player_settings_audio_boost_row")
                            .focusRequester(settingsAudioBoostFocus),
                        onClick = onOpenAudioBoost,
                    )

                    PlayerSettingsRow(
                        icon = Icons.Rounded.Subtitles,
                        title = "Субтитры",
                        subtitle = "${subtitleSizeSp} sp • ${SubtitleBgPreset.fromOpacity(subtitleBgOpacity).labelRu}",
                        showChevron = true,
                        modifier = Modifier.focusRequester(settingsSubtitlesFocus),
                        onClick = onOpenSubtitles,
                    )
                }

                if (debugHudSettingEnabled) {
                    PlayerSettingsRow(
                        icon = Icons.Rounded.BugReport,
                        title = "Статистика (Debug HUD)",
                        subtitle = if (showDebugHud) "Вкл • поверх видео" else "Выкл",
                        active = showDebugHud,
                        showChevron = false,
                        modifier = Modifier.testTag("player_settings_debug_hud_row"),
                        onClick = onToggleDebugHud,
                    )
                }

                PlayerSettingsSleepRow(
                    sleepTimerMode = sleepTimerMode,
                    sleepRemainingSecProvider = sleepRemainingSecProvider,
                    sleepRemainingEpisodes = sleepRemainingEpisodes,
                    modifier = Modifier
                        .focusRequester(settingsSleepFocus)
                        .then(
                            if (firstFocusTarget == "sleep") {
                                Modifier.focusRequester(settingsDrawerFocus)
                            } else {
                                Modifier
                            },
                        ),
                    onClick = onOpenSleep,
                )

                if (episodesCount > 1 && onOpenEpisodes != null) {
                    PlayerSettingsRow(
                        icon = Icons.AutoMirrored.Rounded.List,
                        title = "Список серий",
                        subtitle = "$episodesCount сер. • или ▼ с панели",
                        showChevron = true,
                        modifier = Modifier.testTag("player_settings_episodes_row"),
                        onClick = onOpenEpisodes,
                    )
                }

                if (hasFallbackIframe) {
                    PlayerSettingsRow(
                        icon = Icons.Rounded.OpenInBrowser,
                        title = "Режим плеера",
                        subtitle = if (useWebViewFallback) "WebView (резервный)" else "Media3 (нативный)",
                        active = useWebViewFallback,
                        showChevron = false,
                        trailingIcon = Icons.Rounded.Sync,
                        onClick = onTogglePlayerMode,
                    )
                }

                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(AniColors.BorderSubtle),
                )
                Spacer(Modifier.height(4.dp))

                PlayerSettingsRow(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    title = "Выйти из плеера",
                    subtitle = "Сохранить прогресс и закрыть",
                    subtle = true,
                    showChevron = false,
                    onClick = onExitPlayer,
                )
            }
        }
    }
}

@Composable
private fun PlayerSettingsSleepRow(
    sleepTimerMode: SleepTimerMode,
    sleepRemainingSecProvider: () -> Int,
    sleepRemainingEpisodes: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val sleepRemainingSec = if (sleepTimerMode.durationMinutes != null) sleepRemainingSecProvider() else 0
    val sleepSettingsSubtitle = when {
        sleepTimerMode.durationMinutes != null && sleepRemainingSec > 0 -> {
            val mins = (sleepRemainingSec + 59) / 60
            "$mins мин"
        }
        sleepTimerMode.episodesCount != null && sleepRemainingEpisodes > 0 -> {
            if (sleepRemainingEpisodes == 1) "После серии" else "Через $sleepRemainingEpisodes сер."
        }
        else -> "Выкл"
    }
    PlayerSettingsRow(
        icon = Icons.Rounded.Bedtime,
        title = "Таймер сна",
        subtitle = sleepSettingsSubtitle,
        active = sleepTimerMode != SleepTimerMode.OFF,
        showChevron = true,
        modifier = modifier,
        onClick = onClick,
    )
}

@Composable
internal fun PlayerSleepTriggeredOverlay(
    sleepTriggeredFocus: FocusRequester,
    onContinue: () -> Unit,
    onExit: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xDD000000)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .padding(vertical = 20.dp)
                .heightIn(max = 460.dp),
            shape = RoundedCornerShape(20.dp),
            color = AniColors.BgSurface,
            border = BorderStroke(1.5.dp, AniColors.AccentCoral),
        ) {
            Column(
                modifier = Modifier
                    .width(440.dp)
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bedtime,
                    contentDescription = null,
                    tint = AniColors.AccentGold,
                    modifier = Modifier.size(40.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Таймер сна сработал",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Воспроизведение остановлено, прогресс сохранён",
                    style = MaterialTheme.typography.bodyLarge,
                    color = AniColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvActionButton(
                        text = "Продолжить просмотр",
                        primary = true,
                        modifier = Modifier.focusRequester(sleepTriggeredFocus),
                        onClick = onContinue,
                    )
                    TvActionButton(
                        text = "Выйти",
                        onClick = onExit,
                    )
                }
            }
        }
    }
}

@Composable
internal fun InPlayerEpisodeDrawer(
    episodes: List<EpisodeSource>,
    currentIndex: Int,
    animeTitle: String,
    otherTitles: List<String>,
    episodeDrawerFocus: FocusRequester = remember { FocusRequester() },
    onSelectEpisode: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val closeFocusRequester = remember { FocusRequester() }
    val episodeListState = rememberLazyListState(
        initialFirstVisibleItemIndex = (currentIndex - 1).coerceAtLeast(0),
    )
    LaunchedEffect(currentIndex, episodes.size) {
        if (episodes.isEmpty()) {
            withFrameNanos {}
            runCatching { closeFocusRequester.requestFocus() }
            return@LaunchedEffect
        }
        val safeIdx = currentIndex.coerceIn(0, episodes.lastIndex)
        episodeListState.scrollToItem((safeIdx - 1).coerceAtLeast(0))
        withFrameNanos {}
        val focused = runCatching { episodeDrawerFocus.requestFocus() }.isSuccess
        if (!focused) {
            episodeListState.scrollToItem(safeIdx)
            withFrameNanos {}
            runCatching { episodeDrawerFocus.requestFocus() }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .testTag("player_episode_drawer"),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .width(400.dp)
                .fillMaxHeight()
                .background(AniColors.BgSurface)
                .border(1.dp, AniColors.BorderSubtle)
                .padding(20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Список серий",
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                TvActionButton(
                    text = "Закрыть",
                    modifier = Modifier.focusRequester(closeFocusRequester),
                    onClick = onClose,
                )
            }
            Spacer(Modifier.height(14.dp))
            if (episodes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Список серий пока пуст",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(
                    state = episodeListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(episodes, key = { idx, ep -> "${idx}_${ep.id}" }) { idx, ep ->
                        val isCurrent = idx == currentIndex
                        val tag = EpisodeMetadataEnricher.resolveEpisodeTag(ep, animeTitle, otherTitles)
                        PlayerEpisodeDrawerRow(
                            episode = ep,
                            episodeTag = tag,
                            isCurrent = isCurrent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("player_episode_row_${ep.numberLabel}")
                                .then(if (isCurrent) Modifier.focusRequester(episodeDrawerFocus) else Modifier),
                            onClick = { onSelectEpisode(idx) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerEpisodeDrawerRow(
    episode: EpisodeSource,
    episodeTag: EpisodeTag,
    isCurrent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.025f else 1f, tween(120), label = "playerEpRowScale")
    val badgeLabel = EpisodeMetadataEnricher.formatBadgeLabel(episodeTag)
    val badgeColor = if (episodeTag.isFiller) AniColors.AccentGold else AniColors.AccentCyan

    val idleBg = if (isCurrent) AniColors.GlassSurfaceSelected else AniColors.GlassSurface
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        isCurrent -> AniColors.GlassBorderSelected
        else -> AniColors.GlassBorder
    }
    val titleColor = Color.White
    val subtitleColor = when {
        focused -> Color.White.copy(alpha = 0.88f)
        isCurrent -> Color(0xFFE2E8F0)
        else -> AniColors.TextSecondary
    }

    Column(
        modifier = modifier
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RoundedCornerShape(12.dp))
                } else {
                    Modifier.background(idleBg, RoundedCornerShape(12.dp))
                },
            )
            .border(1.5.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Серия ${episode.numberLabel}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isCurrent || focused) FontWeight.Bold else FontWeight.SemiBold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (isCurrent || badgeLabel != null) {
                Spacer(Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (isCurrent) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (focused) Color(0x33FFFFFF)
                                    else AniColors.AccentCoralSoft,
                                )
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                .testTag("player_episode_current_badge_${episode.numberLabel}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = if (focused) Color.White else AniColors.FocusCoralEnd,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "Сейчас",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (focused) Color.White else AniColors.FocusCoralEnd,
                                maxLines = 1,
                            )
                        }
                    }
                    if (badgeLabel != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (focused) Color(0x30FFFFFF)
                                    else badgeColor.copy(alpha = 0.16f),
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (focused) Color(0x66FFFFFF) else badgeColor.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(6.dp),
                                )
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                .testTag("player_episode_badge_${episode.numberLabel}"),
                        ) {
                            Text(
                                text = badgeLabel,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (focused) Color.White else badgeColor,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        val epTitle = episode.title?.trim().orEmpty()
        if (epTitle.isNotEmpty()) {
            Text(
                text = epTitle,
                fontSize = 12.sp,
                color = subtitleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun PlayerStreamSourceModal(
    dubbingTitle: String,
    sources: List<DubbingPlayerSourceOption>,
    streamSourceMenuFocus: FocusRequester,
    onSelectSource: (DubbingPlayerSourceOption) -> Unit,
    onClose: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB3000000)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .heightIn(max = 520.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(AniColors.ModalFrostedBg)
                .border(1.5.dp, AniColors.BorderSubtle, RoundedCornerShape(22.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Источник потока",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = dubbingTitle.ifBlank { "Текущая озвучка" },
                    style = MaterialTheme.typography.bodySmall,
                    color = AniColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val firstFocusIdx = sources.indexOfFirst { it.isSelected }.takeIf { it >= 0 } ?: 0
                sources.forEachIndexed { idx, source ->
                    val badges = buildList {
                        source.qualityBadge?.takeIf { it.isNotBlank() }?.let { add(it) }
                        if (source.isAutoRecommended) add("Авто")
                        add("${source.episodeCount} сер.")
                    }.joinToString(" • ")
                    val label = "${source.playerLabel}  •  $badges"
                    TvActionButton(
                        text = label,
                        selected = source.isSelected,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("stream_source_option_${source.playerKey}")
                            .then(
                                if (idx == firstFocusIdx) Modifier.focusRequester(streamSourceMenuFocus) else Modifier,
                            ),
                        onClick = { onSelectSource(source) },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TvActionButton(
                    text = "Закрыть",
                    onClick = onClose,
                )
            }
        }
    }
}

@Composable
internal fun InPlayerDubbingDrawer(
    groups: List<EpisodeGroup>,
    activeGroupIndex: Int,
    savedFilter: DubbingFilterState,
    currentEpisode: EpisodeSource? = null,
    affinityScores: Map<String, Int> = emptyMap(),
    onSelectType: (DubbingType) -> Unit,
    onSelectQuality: (DubbingQualityFilter) -> Unit,
    onSelectPlayer: (String) -> Unit = {},
    onResetFilters: () -> Unit,
    onSelectGroupIndex: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val safeActiveIndex = activeGroupIndex.coerceIn(0, (groups.size - 1).coerceAtLeast(0))
    val compatibleGroupCount = remember(groups, currentEpisode) {
        DubbingPickerLogic.countGroupsWithEpisode(groups, currentEpisode)
    }
    val availableFilters = remember(groups, currentEpisode) {
        DubbingPickerLogic.computeAvailableFilters(groups, currentEpisode)
    }
    val normalizedSaved = remember(savedFilter) {
        savedFilter.copy(playerKey = DubbingPickerLogic.PLAYER_AUTO)
    }
    var hasLocalOverride by remember(groups, currentEpisode) { mutableStateOf(false) }
    var filterState by remember(groups, currentEpisode) {
        mutableStateOf(DubbingPickerLogic.resolveEffectiveFilter(groups, normalizedSaved, currentEpisode))
    }
    LaunchedEffect(normalizedSaved, groups, currentEpisode) {
        if (!hasLocalOverride) {
            filterState = DubbingPickerLogic.resolveEffectiveFilter(groups, normalizedSaved, currentEpisode)
        }
    }

    val entries = remember(groups, filterState, currentEpisode, affinityScores) {
        DubbingPickerLogic.buildPickerEntries(
            groups = groups,
            filter = filterState,
            requiredEpisode = currentEpisode,
            affinityScores = affinityScores,
        )
    }
    val selectedEntryIdx = remember(entries, safeActiveIndex) {
        entries.indexOfFirst { it.containsGroupIndex(safeActiveIndex) }
    }
    val dubbingListState = rememberLazyListState()
    val entryFocusRequesters = remember(entries) {
        entries.associate { it.id to FocusRequester() }
    }
    val emptyResetFocusRequester = remember { FocusRequester() }
    val closeFocusRequester = remember { FocusRequester() }
    var focusRestoreSeq by remember { mutableIntStateOf(0) }

    LaunchedEffect(focusRestoreSeq) {
        if (entries.isEmpty()) {
            withFrameNanos {}
            if (filterState.hasActiveFilter) {
                runCatching { emptyResetFocusRequester.requestFocus() }
            } else {
                runCatching { closeFocusRequester.requestFocus() }
            }
            return@LaunchedEffect
        }
        val targetIdx = if (selectedEntryIdx >= 0) selectedEntryIdx else 0
        val targetId = entries[targetIdx].id
        dubbingListState.scrollToItem((targetIdx - 1).coerceAtLeast(0))
        withFrameNanos {}
        val focused = runCatching {
            entryFocusRequesters[targetId]?.requestFocus()
        }.isSuccess
        if (!focused) {
            dubbingListState.scrollToItem(targetIdx)
            withFrameNanos {}
            runCatching { entryFocusRequesters[targetId]?.requestFocus() }
        }
    }

    val epLabel = currentEpisode?.numberLabel?.trim()?.takeIf { it.isNotEmpty() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x99000000)),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .width(500.dp)
                .fillMaxHeight()
                .background(AniColors.BgSurface)
                .border(1.dp, AniColors.BorderSubtle)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Озвучка",
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitleCount = when {
                        epLabel != null && compatibleGroupCount < groups.size -> {
                            if (entries.size != compatibleGroupCount) {
                                "Серия $epLabel • Озвучек: ${entries.size} (ист.: $compatibleGroupCount из ${groups.size})"
                            } else {
                                "Серия $epLabel • Доступно: ${entries.size} из ${groups.size}"
                            }
                        }
                        epLabel != null -> {
                            if (entries.size != compatibleGroupCount) {
                                "Серия $epLabel • Озвучек: ${entries.size} (ист.: $compatibleGroupCount)"
                            } else {
                                "Серия $epLabel • Всего: ${entries.size}"
                            }
                        }
                        entries.size != groups.size -> {
                            "Озвучек: ${entries.size} (ист.: ${groups.size})"
                        }
                        else -> {
                            "Всего: ${entries.size}"
                        }
                    }
                    Text(
                        text = subtitleCount,
                        style = MaterialTheme.typography.bodySmall,
                        color = AniColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(12.dp))
                TvActionButton(
                    text = "Закрыть",
                    modifier = Modifier.focusRequester(closeFocusRequester),
                    onClick = onClose,
                )
            }

            DubbingFilterBar(
                availableFilters = availableFilters,
                filterState = filterState,
                showPlayerFilter = false,
                compact = true,
                onSelectType = { type ->
                    hasLocalOverride = true
                    filterState = filterState.copy(type = type)
                    onSelectType(type)
                },
                onSelectQuality = { quality ->
                    hasLocalOverride = true
                    filterState = filterState.copy(quality = quality)
                    onSelectQuality(quality)
                },
                onSelectPlayer = onSelectPlayer,
            )

            if (entries.isEmpty()) {
                if (filterState.hasActiveFilter) {
                    DubbingPickerEmptyState(
                        resetFocusRequester = emptyResetFocusRequester,
                        onResetFilters = {
                            hasLocalOverride = true
                            filterState = DubbingFilterState()
                            onResetFilters()
                            focusRestoreSeq += 1
                        },
                    )
                } else {
                    Text(
                        text = if (epLabel != null) {
                            "Нет доступных озвучек для серии $epLabel"
                        } else {
                            "Нет доступных озвучек"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextSecondary,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            } else {
                LazyColumn(
                    state = dubbingListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        items = entries,
                        key = { _, entry -> entry.id },
                    ) { _, entry ->
                        DubbingPickerEntryRow(
                            entry = entry,
                            isSelected = entry.containsGroupIndex(safeActiveIndex),
                            focusRequester = entryFocusRequesters[entry.id],
                            compact = true,
                            onClick = { onSelectGroupIndex(entry.primaryGroupIndex) },
                        )
                    }
                    if (
                        epLabel != null &&
                        compatibleGroupCount == 1 &&
                        groups.size > 1 &&
                        !filterState.hasActiveFilter &&
                        entries.size == 1
                    ) {
                        item(key = "single_episode_hint") {
                            Text(
                                text = "Другие озвучки не содержат серию $epLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = AniColors.TextMuted,
                                modifier = Modifier
                                    .testTag("dub_picker_single_episode_hint")
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoEnhanceIntensityStepper(
    intensityPercent: Int,
    modifier: Modifier = Modifier,
    onStep: (deltaSteps: Int) -> Unit,
    onCycle: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.025f else 1f, tween(120), label = "enhanceScale")
    val clamped = VideoEnhanceMode.sanitizeIntensity(intensityPercent)
    val fraction = clamped / 100f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        onStep(-1)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        onStep(+1)
                        true
                    }
                    else -> false
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onCycle,
            )
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RoundedCornerShape(12.dp))
                } else {
                    Modifier.background(AniColors.GlassSurface, RoundedCornerShape(12.dp))
                },
            )
            .border(
                width = 1.5.dp,
                color = if (focused) Color.White.copy(alpha = 0.28f) else AniColors.GlassBorder,
                shape = RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Интенсивность эффекта",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            )
            Text(
                text = "◀  $clamped%  ▶",
                color = if (focused) Color.White else AniColors.FocusCoralEnd,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (focused) Color(0x40FFFFFF) else Color(0x28FFFFFF)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (focused) Color.White else AniColors.AccentCoral),
            )
        }

        Text(
            text = "◀ / ▶ на пульте для плавной настройки • OK для шага +10%",
            color = if (focused) Color.White.copy(alpha = 0.88f) else AniColors.TextSecondary,
            fontSize = 11.sp,
        )
    }
}

@Composable
internal fun PlayerSettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    subtle: Boolean = false,
    showChevron: Boolean = true,
    trailingIcon: ImageVector? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.025f else 1f, tween(120), label = "settingsRowScale")

    val idleBg = when {
        subtle -> Color.Transparent
        active -> AniColors.GlassSurfaceSelected
        else -> AniColors.GlassSurface
    }
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        active -> AniColors.GlassBorderSelected
        subtle -> Color.Transparent
        else -> AniColors.GlassBorder
    }
    val iconTint = when {
        focused -> Color.White
        active -> AniColors.FocusCoralEnd
        subtle -> AniColors.TextMuted
        else -> AniColors.TextSecondary
    }
    val titleColor = when {
        focused -> Color.White
        subtle -> AniColors.TextSecondary
        else -> AniColors.TextPrimary
    }
    val subtitleColor = when {
        focused -> Color.White.copy(alpha = 0.88f)
        active -> AniColors.AccentCyan
        else -> AniColors.TextSecondary
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RoundedCornerShape(12.dp))
                } else {
                    Modifier.background(idleBg, RoundedCornerShape(12.dp))
                },
            )
            .border(1.5.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (focused || active) FontWeight.Bold else FontWeight.SemiBold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = subtitleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val resolvedTrailing = trailingIcon ?: if (showChevron) Icons.Rounded.ChevronRight else null
        if (resolvedTrailing != null) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = resolvedTrailing,
                contentDescription = null,
                tint = if (focused) Color.White else AniColors.TextMuted,
                modifier = Modifier.size(if (trailingIcon != null) 18.dp else 20.dp),
            )
        }
    }
}
