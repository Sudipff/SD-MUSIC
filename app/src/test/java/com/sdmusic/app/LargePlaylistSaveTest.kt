package com.sdmusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.model.QueueTrack
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LargePlaylistSaveTest {

    @Test
    fun savePlaylist_preservesAllTracksAboveOneHundredAcrossReload() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val libraryDir = File(context.filesDir, "sd_library")
        try {
            libraryDir.deleteRecursively()
            val repo = UserLibraryRepository(context = context)
            val totalTracks = 550
            val tracks = (1..totalTracks).map { idx ->
                QueueTrack(
                    videoId = "vid_$idx",
                    title = "Song $idx",
                    artist = "Artist $idx",
                    thumbnail = "",
                    duration = "3:15"
                )
            }

            val saved = repo.savePlaylist(
                name = "Big Playlist",
                tracks = tracks,
                session = null
            )

            assertEquals(totalTracks, saved.playlist.tracks.size)
            assertEquals(totalTracks, saved.addedTracksCount)
            assertEquals(totalTracks, repo.state.value.playlists.first().tracks.size)

            val reloadedRepo = UserLibraryRepository(context = context)
            reloadedRepo.loadFromDisk()
            assertEquals(totalTracks, reloadedRepo.state.value.playlists.first().tracks.size)
        } finally {
            libraryDir.deleteRecursively()
        }
    }
}
