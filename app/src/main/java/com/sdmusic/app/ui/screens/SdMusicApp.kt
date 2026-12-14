package com.sdmusic.app.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sdmusic.app.data.model.toQueueTrack
import com.sdmusic.app.ui.components.MiniPlayerBar
import com.sdmusic.app.ui.viewmodel.MusicScreen
import com.sdmusic.app.ui.viewmodel.MusicViewModel

@Composable
fun SdMusicApp(viewModel: MusicViewModel) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val playerState by viewModel.playerState.collectAsState()
    val prefs by viewModel.preferences.collectAsState()
    val authState by viewModel.authState.collectAsState()

    val canNavigateBack = uiState.navStack.size > 1 ||
        uiState.submittedQuery.isNotBlank() ||
        uiState.isHeaderSearchOpen

    BackHandler(enabled = canNavigateBack) {
        viewModel.navigateBack()
    }

    val currentScreen = uiState.currentScreen
    val showMiniPlayer = playerState.activeTrack != null && currentScreen !is MusicScreen.NowPlaying

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
        ) {
            AnimatedContent(
                targetState = currentScreen,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "sd_music_screen_router",
                modifier = Modifier.fillMaxSize()
            ) { screen ->
                when (screen) {
                    is MusicScreen.Home -> {
                        HomeDiscoverScreen(
                            uiState = uiState,
                            playerState = playerState,
                            prefs = prefs,
                            onOpenSearch = viewModel::openHeaderSearch,
                            onCloseSearch = viewModel::closeSearch,
                            onSearchQueryChange = viewModel::onSearchQueryChanged,
                            onSubmitSearch = viewModel::submitSearch,
                            onSelectSearchFilter = viewModel::onSearchFilterSelected,
                            onSelectMood = viewModel::selectMood,
                            onRefreshPrepend = viewModel::pullToRefreshPrepend,
                            onRetryDiscovery = { viewModel.loadInitialDiscovery(bypassCache = true) },
                            onLoadMore = viewModel::loadMoreRecommendations,
                            onItemClick = { item, queue -> viewModel.handleItemClick(item, queue) },
                            onPlayAllMixes = {
                                val tracks = uiState.songMixes.mapNotNull { it.toQueueTrack() }
                                viewModel.playTracksQueue(tracks, 0, openPlayer = true)
                            },
                            onPlayNext = viewModel::playNext,
                            onAddToQueue = viewModel::addToQueue,
                            onOpenArtist = viewModel::openArtist,
                            onOpenAlbum = viewModel::openAlbum,
                            onOpenNowPlaying = viewModel::openNowPlaying,
                            onOpenSettings = viewModel::openSettings
                        )
                    }

                    is MusicScreen.NowPlaying -> {
                        NowPlayingScreen(
                            playerState = playerState,
                            progressStateFlow = viewModel.progressState,
                            onBack = { viewModel.navigateBack() },
                            onSeek = viewModel.playerController::seekTo,
                            onTogglePlayPause = viewModel.playerController::togglePlayPause,
                            onNext = { viewModel.playerController.playNextTrack() },
                            onPrevious = viewModel.playerController::playPreviousTrack,
                            onToggleShuffle = viewModel.playerController::toggleShuffle,
                            onCycleRepeat = viewModel.playerController::cycleRepeatMode,
                            onSetVolume = viewModel.playerController::setVolume,
                            onToggleMute = viewModel.playerController::toggleMute,
                            onSelectStreamIdx = viewModel.playerController::selectStreamIndex,
                            onRetry = viewModel.playerController::retryCurrentTrack,
                            onPlayQueueIndex = viewModel.playerController::playQueueIndex,
                            onPlayMetadataTrack = { item, queue ->
                                viewModel.handleItemClick(item, queue, openPlayerOnPlay = false)
                            },
                            onQueueMetadataTrack = viewModel::addToQueue,
                            onOpenArtist = viewModel::openArtist,
                            onOpenAlbum = viewModel::openAlbum
                        )
                    }

                    is MusicScreen.Album -> {
                        AlbumDetailScreen(
                            titleHint = screen.titleHint,
                            albumDetails = uiState.albumDetails,
                            isLoading = uiState.albumLoading,
                            error = uiState.albumError,
                            playerState = playerState,
                            onBack = { viewModel.navigateBack() },
                            onRetry = { viewModel.openAlbum(screen.browseId, screen.titleHint) },
                            onPlayTracks = { tracks, idx -> viewModel.playTracksQueue(tracks, idx) },
                            onPlayNext = viewModel::playNext,
                            onAddToQueue = viewModel::addToQueue,
                            onOpenArtist = viewModel::openArtist
                        )
                    }

                    is MusicScreen.Artist -> {
                        ArtistDetailScreen(
                            nameHint = screen.nameHint,
                            artistDetails = uiState.artistDetails,
                            isLoading = uiState.artistLoading,
                            error = uiState.artistError,
                            playerState = playerState,
                            onBack = { viewModel.navigateBack() },
                            onRetry = { viewModel.openArtist(screen.browseId, screen.nameHint) },
                            onItemClick = { item, queue -> viewModel.handleItemClick(item, queue) },
                            onPlayTopSongs = { tracks -> viewModel.playTracksQueue(tracks, 0) },
                            onPlayNext = viewModel::playNext,
                            onAddToQueue = viewModel::addToQueue,
                            onOpenAlbum = viewModel::openAlbum,
                            onOpenArtist = viewModel::openArtist
                        )
                    }

                    is MusicScreen.Playlist -> {
                        PlaylistDetailScreen(
                            titleHint = screen.titleHint,
                            playlistDetails = uiState.playlistDetails,
                            isLoading = uiState.playlistLoading,
                            isPullRefreshing = uiState.isPullRefreshing,
                            error = uiState.playlistError,
                            playerState = playerState,
                            onBack = { viewModel.navigateBack() },
                            onRetry = { viewModel.openPlaylist(screen.playlistId, screen.titleHint) },
                            onRefreshPrepend = viewModel::pullToRefreshPrepend,
                            onPlayTracks = { tracks, idx -> viewModel.playTracksQueue(tracks, idx) },
                            onPlayNext = viewModel::playNext,
                            onAddToQueue = viewModel::addToQueue,
                            onOpenArtist = viewModel::openArtist
                        )
                    }

                    is MusicScreen.Settings -> {
                        SettingsScreen(
                            prefs = prefs,
                            authState = authState,
                            hasMiniPlayer = showMiniPlayer,
                            onBack = { viewModel.navigateBack() },
                            onOpenAccount = viewModel::openLogin,
                            onSignOut = viewModel::signOut,
                            onUpdateDisplayName = viewModel::updateDisplayName,
                            onSelectSearchSource = viewModel::setSearchSource,
                            onToggleLanguage = viewModel::toggleLanguage,
                            onResetLanguages = viewModel::resetLanguages,
                            onSelectAudioQuality = viewModel::setPreferredAudioQuality,
                            onSelectThemeMode = viewModel::setThemeMode,
                            onNotify = viewModel::showNotice,
                            onRefreshFeed = {
                                viewModel.loadInitialDiscovery(bypassCache = true)
                                viewModel.showNotice("Discovery cache refreshed")
                            }
                        )
                    }

                    is MusicScreen.Login -> {
                        LoginScreen(
                            authState = authState,
                            hasMiniPlayer = showMiniPlayer,
                            onBack = { viewModel.navigateBack() },
                            onSignInEmail = viewModel::signInWithEmail,
                            onSignUpEmail = viewModel::signUpWithEmail,
                            onSendResetEmail = viewModel::sendPasswordResetEmail,
                            onGoogleSignIn = {
                                val intent = Intent(Intent.ACTION_VIEW, viewModel.getGoogleOAuthUri())
                                runCatching { context.startActivity(intent) }
                            },
                            onUpdatePassword = viewModel::updatePassword,
                            onSignOut = viewModel::signOut,
                            onClearMessages = viewModel::clearAuthMessages
                        )
                    }
                }
            }

            // Persistent Mini-Player Bar at bottom
            AnimatedVisibility(
                visible = showMiniPlayer,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                MiniPlayerBar(
                    playerState = playerState,
                    progressStateFlow = viewModel.progressState,
                    onOpenNowPlaying = viewModel::openNowPlaying,
                    onTogglePlayPause = viewModel.playerController::togglePlayPause,
                    onNext = { viewModel.playerController.playNextTrack() },
                    onDismiss = viewModel.playerController::stopAndDismissPlayer
                )
            }

            // Floating feedback toast/notice pill
            AnimatedVisibility(
                visible = !uiState.noticeMessage.isNullOrBlank(),
                enter = fadeIn() + slideInVertically { -it / 2 },
                exit = fadeOut() + slideOutVertically { -it / 2 },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp, start = 20.dp, end = 20.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    shadowElevation = 6.dp
                ) {
                    Text(
                        text = uiState.noticeMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}
