package com.sdmusic.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sdmusic.app.data.analytics.AnalyticsRepository
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.model.AnalyticsTimeRange
import com.sdmusic.app.data.model.ListeningAnalyticsSnapshot
import com.sdmusic.app.data.model.ListeningEvent
import com.sdmusic.app.data.model.QueueTrack
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel for Listening Analytics backed directly by the persistent Room SQLite
 * [AnalyticsRepository]. Survives activity closures, backgrounding, and app updates.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModel(
    private val analyticsRepository: AnalyticsRepository,
    private val userLibraryRepository: UserLibraryRepository? = null
) : ViewModel() {

    val selectedRange: StateFlow<AnalyticsTimeRange> = analyticsRepository.selectedTimeRange

    private val _periodOffset = MutableStateFlow(0)
    val periodOffset: StateFlow<Int> = _periodOffset.asStateFlow()

    init {
        userLibraryRepository?.let { legacyRepo ->
            viewModelScope.launch {
                analyticsRepository.migrateLegacyLibraryDataIfNeeded(legacyRepo)
            }
        }
    }

    val snapshot: StateFlow<ListeningAnalyticsSnapshot> = combine(
        selectedRange,
        periodOffset
    ) { range, offset -> range to offset }
        .flatMapLatest { (range, offset) ->
            analyticsRepository.observeAnalyticsSnapshot(
                range = range,
                periodOffset = offset
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = ListeningAnalyticsSnapshot(range = selectedRange.value)
        )

    val eventsForSelectedRange: StateFlow<List<ListeningEvent>> = combine(
        selectedRange,
        periodOffset
    ) { range, offset -> range to offset }
        .flatMapLatest { (range, offset) ->
            analyticsRepository.observeEventsForTimeRange(
                range = range,
                periodOffset = offset
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    fun selectRange(range: AnalyticsTimeRange) {
        analyticsRepository.setSelectedTimeRange(range)
        _periodOffset.value = 0
    }

    fun stepPeriod(delta: Int) {
        if (selectedRange.value == AnalyticsTimeRange.ALL_TIME) return
        _periodOffset.update { (it + delta).coerceAtLeast(0) }
    }

    fun recordPlaybackEventImmediately(track: QueueTrack, timestampMs: Long = System.currentTimeMillis()): String {
        return analyticsRepository.recordPlaybackEventImmediately(track = track, timestampMs = timestampMs)
    }

    fun flushPendingDuration() {
        analyticsRepository.flushPendingPlaybackDuration()
    }

    suspend fun queryEventsForRange(
        range: AnalyticsTimeRange,
        periodOffset: Int = 0
    ): List<ListeningEvent> = analyticsRepository.queryEventsForTimeRange(
        range = range,
        periodOffset = periodOffset
    )

    suspend fun querySnapshotForRange(
        range: AnalyticsTimeRange,
        periodOffset: Int = 0
    ): ListeningAnalyticsSnapshot = analyticsRepository.querySnapshotForTimeRange(
        range = range,
        periodOffset = periodOffset
    )

    class Factory(
        private val analyticsRepository: AnalyticsRepository,
        private val userLibraryRepository: UserLibraryRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AnalyticsViewModel(
                analyticsRepository = analyticsRepository,
                userLibraryRepository = userLibraryRepository
            ) as T
        }
    }
}
