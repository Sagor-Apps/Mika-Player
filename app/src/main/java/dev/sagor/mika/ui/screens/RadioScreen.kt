package dev.sagor.mika.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.sagor.mika.data.radio.OfflineRadioRecording
import dev.sagor.mika.model.RadioSearchMode
import dev.sagor.mika.model.RadioStation
import dev.sagor.mika.ui.components.MikaClaySurface
import dev.sagor.mika.ui.components.MikaScreenHeader
import dev.sagor.mika.ui.components.MikaTooltipIconButton
import dev.sagor.mika.ui.icons.MikaIcons
import dev.sagor.mika.ui.icons.RadioBrokenIcons
import dev.sagor.mika.ui.theme.LocalMikaColors
import dev.sagor.mika.ui.viewmodel.DEFAULT_RADIO_FILTERS
import dev.sagor.mika.ui.viewmodel.RadioTab
import dev.sagor.mika.ui.viewmodel.RadioViewModel
import dev.sagor.mika.util.Formatters

@Composable
fun RadioScreen(
    viewModel: RadioViewModel,
    currentStationUuid: String?,
    currentStreamUrl: String? = null,
    isPlaying: Boolean,
    isBuffering: Boolean = false,
    liveStreamMetadata: String?,
    bottomClearanceDp: Int = 96,
    onBack: () -> Unit
) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val browseStations by viewModel.browseStations.collectAsStateWithLifecycle()
    val isBrowseLoading by viewModel.isBrowseLoading.collectAsStateWithLifecycle()
    val browseError by viewModel.browseError.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchMode by viewModel.searchMode.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val isSearchLoading by viewModel.isSearchLoading.collectAsStateWithLifecycle()
    val searchError by viewModel.searchError.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val playbackError by viewModel.playbackError.collectAsStateWithLifecycle()
    val unavailableErrorStation by viewModel.unavailableErrorStation.collectAsStateWithLifecycle()
    val unavailableFavoriteIds by viewModel.unavailableFavoriteIds.collectAsStateWithLifecycle()
    val resolvingStationUuid by viewModel.resolvingStationUuid.collectAsStateWithLifecycle()
    val offlineRecordings by viewModel.offlineRecordings.collectAsStateWithLifecycle()
    val isRecording by viewModel.isRecording.collectAsStateWithLifecycle()
    val recordingStationUuid by viewModel.recordingStationUuid.collectAsStateWithLifecycle()
    val recordingStationName by viewModel.recordingStationName.collectAsStateWithLifecycle()
    val recordingElapsedMs by viewModel.recordingElapsedMs.collectAsStateWithLifecycle()
    val recordingBytes by viewModel.recordingBytes.collectAsStateWithLifecycle()
    val isUsingCachedStations by viewModel.isUsingCachedStations.collectAsStateWithLifecycle()
    val offlineStatusMessage by viewModel.offlineStatusMessage.collectAsStateWithLifecycle()
    val orderedFavorites = remember(favorites, unavailableFavoriteIds) {
        favorites.sortedBy { if (it.stationUuid.trim() in unavailableFavoriteIds) 1 else 0 }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("radio_screen")
    ) {
        MikaScreenHeader(
            title = "Radio",
            subtitle = "Live AM/FM streams",
            navigationIcon = MikaIcons.ArrowLeft,
            navigationContentDescription = "Back",
            navigationTestTag = "radio_back_button",
            onNavigationClick = onBack,
            actions = {
                MikaTooltipIconButton(
                    description = "Refresh stations",
                    onClick = { viewModel.refreshBrowse() },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("radio_refresh_button")
                ) {
                    Icon(
                        imageVector = MikaIcons.Refresh,
                        contentDescription = "Refresh stations",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        )

        TabRow(
            selectedTabIndex = selectedTab.ordinal,
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.primary
        ) {
            RadioTab.entries.forEach { tab ->
                val countSuffix = when {
                    tab == RadioTab.FAVORITES && favorites.isNotEmpty() -> " (${favorites.size})"
                    tab == RadioTab.OFFLINE && offlineRecordings.isNotEmpty() -> " (${offlineRecordings.size})"
                    else -> ""
                }
                Tab(
                    selected = selectedTab == tab,
                    onClick = { viewModel.selectTab(tab) },
                    text = {
                        Text(
                            text = "${tab.label}$countSuffix",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (selectedTab == tab) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    modifier = Modifier.testTag("radio_tab_${tab.name.lowercase()}")
                )
            }
        }

        if (isRecording) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("radio_recording_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Recording: $recordingStationName",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${Formatters.formatDuration(recordingElapsedMs)} · ${Formatters.formatFileSize(recordingBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                        )
                    }
                    Button(
                        onClick = { viewModel.stopRecording() },
                        modifier = Modifier.testTag("radio_stop_recording_button")
                    ) {
                        Text("Stop & Save", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (!offlineStatusMessage.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = offlineStatusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    MikaTooltipIconButton(
                        description = "Dismiss message",
                        onClick = { viewModel.clearOfflineStatusMessage() },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = MikaIcons.Close,
                            contentDescription = "Dismiss",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        if (!playbackError.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("radio_playback_error_banner")
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = playbackError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    unavailableErrorStation?.let { deadStation ->
                        TextButton(
                            onClick = { viewModel.removeFavoriteAndClearError(deadStation) },
                            modifier = Modifier.testTag("radio_remove_unavailable_button")
                        ) {
                            Text(
                                text = "Remove",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    MikaTooltipIconButton(
                        description = "Dismiss error",
                        onClick = { viewModel.clearPlaybackError() },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = MikaIcons.Close,
                            contentDescription = "Dismiss error",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        when (selectedTab) {
            RadioTab.BROWSE -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DEFAULT_RADIO_FILTERS.forEach { filter ->
                        FilterChip(
                            selected = selectedFilter.id == filter.id,
                            onClick = { viewModel.selectFilter(filter) },
                            label = { Text(filter.label, maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("radio_filter_${filter.id}")
                        )
                    }
                }
                if (isUsingCachedStations) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp)
                    ) {
                        Text(
                            text = "Offline mode · Showing cached stations",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
                RadioStationListContent(
                    stations = browseStations,
                    favoriteIds = favoriteIds,
                    isLoading = isBrowseLoading,
                    errorMessage = browseError,
                    emptyTitle = "No stations found",
                    emptySubtitle = "Try another country or genre above.",
                    currentStationUuid = currentStationUuid,
                    currentStreamUrl = currentStreamUrl,
                    isPlaying = isPlaying,
                    isBuffering = isBuffering,
                    resolvingStationUuid = resolvingStationUuid,
                    recordingStationUuid = recordingStationUuid,
                    liveStreamMetadata = liveStreamMetadata,
                    bottomClearanceDp = bottomClearanceDp,
                    onRetry = { viewModel.refreshBrowse() },
                    onStationClick = { station -> viewModel.playStation(station, browseStations) },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onToggleRecord = viewModel::startRecording
                )
            }

            RadioTab.SEARCH -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    dev.sagor.mika.ui.components.MikaSearchBar(
                        query = searchQuery,
                        onQueryChange = viewModel::updateSearchQuery,
                        placeholder = "Search station, country, or genre…",
                        inputTestTag = "radio_search_input",
                        onSubmit = { viewModel.executeSearchNow() },
                        height = 48.dp,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RadioSearchMode.entries.forEach { mode ->
                            FilterChip(
                                selected = searchMode == mode,
                                onClick = { viewModel.setSearchMode(mode) },
                                label = { Text(mode.label, maxLines = 1) },
                                modifier = Modifier.testTag("radio_search_mode_${mode.name.lowercase()}")
                            )
                        }
                    }
                }

                RadioStationListContent(
                    stations = searchResults,
                    favoriteIds = favoriteIds,
                    isLoading = isSearchLoading,
                    errorMessage = searchError,
                    emptyTitle = if (searchQuery.isBlank()) "Search live radio" else "No matching stations",
                    emptySubtitle = if (searchQuery.isBlank()) {
                        "Type a station name, country (e.g. Bangladesh), or genre (e.g. jazz)."
                    } else {
                        "Try a different keyword or filter mode."
                    },
                    currentStationUuid = currentStationUuid,
                    currentStreamUrl = currentStreamUrl,
                    isPlaying = isPlaying,
                    isBuffering = isBuffering,
                    resolvingStationUuid = resolvingStationUuid,
                    recordingStationUuid = recordingStationUuid,
                    liveStreamMetadata = liveStreamMetadata,
                    bottomClearanceDp = bottomClearanceDp,
                    onRetry = { viewModel.executeSearchNow() },
                    onStationClick = { station -> viewModel.playStation(station, searchResults) },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onToggleRecord = viewModel::startRecording
                )
            }

            RadioTab.FAVORITES -> {
                RadioStationListContent(
                    stations = orderedFavorites,
                    favoriteIds = favoriteIds,
                    unavailableIds = unavailableFavoriteIds,
                    isLoading = false,
                    errorMessage = null,
                    emptyTitle = "No favorite stations yet",
                    emptySubtitle = "Tap the heart on any station in Browse or Search to save it here.",
                    currentStationUuid = currentStationUuid,
                    currentStreamUrl = currentStreamUrl,
                    isPlaying = isPlaying,
                    isBuffering = isBuffering,
                    resolvingStationUuid = resolvingStationUuid,
                    recordingStationUuid = recordingStationUuid,
                    liveStreamMetadata = liveStreamMetadata,
                    bottomClearanceDp = bottomClearanceDp,
                    onRetry = {
                        orderedFavorites.firstOrNull()?.let { viewModel.refreshAndPlayFavorite(it) }
                    },
                    onStationClick = { station -> viewModel.refreshAndPlayFavorite(station) },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onToggleRecord = viewModel::startRecording
                )
            }

            RadioTab.OFFLINE -> {
                OfflineRadioListContent(
                    recordings = offlineRecordings,
                    bottomClearanceDp = bottomClearanceDp,
                    onPlay = viewModel::playOfflineRecording,
                    onDelete = viewModel::deleteOfflineRecording
                )
            }
        }
    }
}

@Composable
private fun RadioStationListContent(
    stations: List<RadioStation>,
    favoriteIds: Set<String>,
    unavailableIds: Set<String> = emptySet(),
    isLoading: Boolean,
    errorMessage: String?,
    emptyTitle: String,
    emptySubtitle: String,
    currentStationUuid: String?,
    currentStreamUrl: String? = null,
    isPlaying: Boolean,
    isBuffering: Boolean = false,
    resolvingStationUuid: String? = null,
    recordingStationUuid: String? = null,
    liveStreamMetadata: String?,
    bottomClearanceDp: Int,
    onRetry: () -> Unit,
    onStationClick: (RadioStation) -> Unit,
    onToggleFavorite: (RadioStation) -> Unit,
    onToggleRecord: (RadioStation) -> Unit = {}
) {
    when {
        isLoading && stations.isEmpty() -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(strokeWidth = 2.5.dp)
                    Text(
                        text = "Loading stations…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        errorMessage != null && stations.isEmpty() -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = RadioBrokenIcons.Signal,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = "Could not load stations",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onRetry,
                        modifier = Modifier.testTag("radio_retry_button")
                    ) {
                        Text("Retry")
                    }
                }
            }
        }

        stations.isEmpty() -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = RadioBrokenIcons.Radio,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = emptyTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = emptySubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        else -> {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("radio_station_list"),
                contentPadding = PaddingValues(
                    start = 10.dp,
                    end = 10.dp,
                    top = 6.dp,
                    bottom = bottomClearanceDp.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items = stations, key = { "${it.stationUuid.trim()}_${it.streamUrl.trim()}" }) { station ->
                    val cleanCurrentUuid = currentStationUuid?.trim()
                    val cleanCurrentUrl = currentStreamUrl?.trim()
                    val isCurrent = !cleanCurrentUuid.isNullOrBlank() &&
                        station.stationUuid.trim() == cleanCurrentUuid &&
                        (cleanCurrentUrl.isNullOrBlank() || station.streamUrl.trim() == cleanCurrentUrl)
                    val cleanResolvingUuid = resolvingStationUuid?.trim()
                    val isResolving = !cleanResolvingUuid.isNullOrBlank() &&
                        station.stationUuid.trim() == cleanResolvingUuid
                    val isUnavailable = station.stationUuid.trim() in unavailableIds
                    RadioStationRow(
                        station = station,
                        isFavorite = station.stationUuid in favoriteIds,
                        isUnavailable = isUnavailable,
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && isPlaying,
                        isBuffering = isCurrent && isBuffering,
                        isResolving = isResolving,
                        isRecording = !recordingStationUuid.isNullOrBlank() && station.stationUuid.trim() == recordingStationUuid.trim(),
                        nowPlayingHint = if (isCurrent) liveStreamMetadata else null,
                        onClick = { onStationClick(station) },
                        onToggleFavorite = { onToggleFavorite(station) },
                        onToggleRecord = { onToggleRecord(station) }
                    )
                }
            }
        }
    }
}

@Composable
private fun RadioStationRow(
    station: RadioStation,
    isFavorite: Boolean,
    isUnavailable: Boolean = false,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isBuffering: Boolean = false,
    isResolving: Boolean = false,
    isRecording: Boolean = false,
    nowPlayingHint: String?,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleRecord: () -> Unit = {}
) {
    val mikaColors = LocalMikaColors.current
    val accent = MaterialTheme.colorScheme.primary
    val context = LocalContext.current
    var logoLoaded by remember(station.faviconUrl) { mutableStateOf(false) }
    val showHighlighted = isCurrent || isResolving

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (showHighlighted) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (mikaColors.isDark) 0.42f else 0.65f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (showHighlighted) 1.dp else 0.7.dp,
            color = if (showHighlighted) accent.copy(alpha = 0.5f) else mikaColors.glassBorder.copy(alpha = 0.4f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("radio_station_row_${station.stationUuid}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (!logoLoaded || station.faviconUrl.isBlank()) {
                    Icon(
                        imageVector = if (isCurrent && isPlaying) RadioBrokenIcons.Signal else RadioBrokenIcons.Radio,
                        contentDescription = null,
                        tint = if (isCurrent) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(26.dp)
                    )
                }
                if (station.faviconUrl.isNotBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(station.faviconUrl)
                            .size(128)
                            .crossfade(120)
                            .build(),
                        contentDescription = "${station.name} logo",
                        contentScale = ContentScale.Crop,
                        onSuccess = { logoLoaded = true },
                        onError = { logoLoaded = false },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (isResolving || (isCurrent && isBuffering)) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.42f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.25f),
                            strokeWidth = 2.6.dp,
                            modifier = Modifier
                                .size(30.dp)
                                .testTag(
                                    if (isResolving) {
                                        "radio_station_resolving_${station.stationUuid}"
                                    } else {
                                        "radio_station_buffering_${station.stationUuid}"
                                    }
                                )
                        )
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = station.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = when {
                            showHighlighted -> accent
                            isUnavailable -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isResolving) {
                        Surface(
                            shape = CircleShape,
                            color = accent.copy(alpha = 0.9f)
                        ) {
                            Text(
                                text = "LOADING",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    } else if (isUnavailable && !isCurrent) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                text = "UNAVAILABLE",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    } else if (isCurrent) {
                        Surface(
                            shape = CircleShape,
                            color = when {
                                isBuffering -> accent.copy(alpha = 0.9f)
                                isPlaying -> MaterialTheme.colorScheme.error.copy(alpha = 0.9f)
                                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                            }
                        ) {
                            Text(
                                text = when {
                                    isBuffering -> "LOADING"
                                    isPlaying -> "LIVE"
                                    else -> "PAUSED"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = when {
                                    isBuffering -> MaterialTheme.colorScheme.onPrimary
                                    isPlaying -> MaterialTheme.colorScheme.onError
                                    else -> MaterialTheme.colorScheme.surface
                                },
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Text(
                    text = when {
                        isResolving -> "Connecting…"
                        !nowPlayingHint.isNullOrBlank() -> nowPlayingHint
                        isUnavailable -> "Station unavailable · Tap heart to remove"
                        else -> station.formattedSubtitle
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        isResolving || !nowPlayingHint.isNullOrBlank() -> accent
                        isUnavailable -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            MikaTooltipIconButton(
                description = if (isRecording) "Stop recording" else "Record for offline",
                onClick = onToggleRecord,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("radio_rec_${station.stationUuid}")
            ) {
                Icon(
                    imageVector = if (isRecording) MikaIcons.Stop else MikaIcons.ArtworkDownload,
                    contentDescription = if (isRecording) "Stop recording" else "Record for offline",
                    tint = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
            }

            MikaTooltipIconButton(
                description = if (isFavorite) "Remove favorite station" else "Favorite station",
                onClick = onToggleFavorite,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("radio_fav_${station.stationUuid}")
            ) {
                Icon(
                    imageVector = if (isFavorite) MikaIcons.HeartBold else MikaIcons.HeartLinear,
                    contentDescription = if (isFavorite) "Remove favorite station" else "Favorite station",
                    tint = if (isFavorite) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
    }
}

@Composable
private fun OfflineRadioListContent(
    recordings: List<OfflineRadioRecording>,
    bottomClearanceDp: Int,
    onPlay: (OfflineRadioRecording) -> Unit,
    onDelete: (OfflineRadioRecording) -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val cornerDp = LocalMikaColors.current.cornerRadiusDp.coerceIn(10, 24).dp

    if (recordings.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = RadioBrokenIcons.Radio,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(44.dp)
                )
                Text(
                    text = "No offline broadcasts yet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Tap the download/record icon on any live radio station to save broadcasts for offline playback anytime.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("radio_offline_list"),
        contentPadding = PaddingValues(
            start = 10.dp,
            end = 10.dp,
            top = 10.dp,
            bottom = bottomClearanceDp.dp
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(recordings, key = { it.id }) { rec ->
            MikaClaySurface(
                cornerRadius = cornerDp,
                tintColor = accent,
                tintStrength = 0.07f,
                elevationDp = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(cornerDp))
                    .clickable { onPlay(rec) }
                    .testTag("radio_offline_item_${rec.id}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = accent.copy(alpha = 0.16f),
                        modifier = Modifier.size(46.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = MikaIcons.PlayBold,
                                contentDescription = "Play offline recording",
                                tint = accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = rec.stationName,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildList {
                                add(Formatters.formatDuration(rec.durationMs))
                                add(Formatters.formatFileSize(rec.sizeBytes))
                                if (rec.genre.isNotBlank()) add(rec.genre)
                            }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    MikaTooltipIconButton(
                        description = "Delete recording",
                        onClick = { onDelete(rec) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("radio_offline_delete_${rec.id}")
                    ) {
                        Icon(
                            imageVector = MikaIcons.Trash,
                            contentDescription = "Delete recording",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}
