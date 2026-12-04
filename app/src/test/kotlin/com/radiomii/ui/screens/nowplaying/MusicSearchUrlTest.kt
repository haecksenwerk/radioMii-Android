package com.radiomii.ui.screens.nowplaying

import com.radiomii.domain.model.MusicProvider
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicSearchUrlTest {

    @Test
    fun `spotify search puts the song into the path with encoded spaces`() {
        assertEquals(
            "https://open.spotify.com/search/Daft%20Punk%20One%20More%20Time",
            musicSearchUrl(MusicProvider.SPOTIFY, "Daft Punk", "One More Time"),
        )
    }

    @Test
    fun `youtube music search puts the song into the query`() {
        assertEquals(
            "https://music.youtube.com/search?q=AC%2FDC%20T.N.T.",
            musicSearchUrl(MusicProvider.YOUTUBE, "AC/DC", "T.N.T."),
        )
    }

    @Test
    fun `a missing artist leaves no leading space`() {
        assertEquals(
            "https://music.youtube.com/search?q=Intro",
            musicSearchUrl(MusicProvider.YOUTUBE, "", "Intro"),
        )
    }
}
