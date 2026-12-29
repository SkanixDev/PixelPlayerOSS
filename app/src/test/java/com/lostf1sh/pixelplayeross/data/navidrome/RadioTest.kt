package com.lostf1sh.pixelplayeross.data.navidrome

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.Song
import org.junit.jupiter.api.Test

class RadioTest {
    private fun song(title: String, artist: String = "Daft Punk") =
        Song.emptySong().copy(id = "$title|$artist", title = title, artist = artist)

    @Test
    fun `a recording is queued once across its edits and remasters`() {
        val added = newRadioSongs(
            candidates = listOf(
                song("One More Time (Short Radio Edit)"),
                song("Around the World"),
                song("Around the World - Remastered 2011"),
                song("Around the World", artist = "Someone Else")
            ),
            queuedKeys = setOf(radioTrackKey("One More Time", "Daft Punk"))
        )

        assertThat(added.map { "${it.title}|${it.artist}" }).containsExactly(
            "Around the World|Daft Punk",
            "Around the World|Someone Else"
        ).inOrder()
    }

    @Test
    fun `a remix is not the original`() {
        assertThat(radioTrackKey("Lady (Hear Me Tonight)", "Modjo"))
            .isEqualTo("lady (hear me tonight)|modjo")
        assertThat(radioTrackKey("Strobe (Club Remix)", "a")).isNotEqualTo(radioTrackKey("Strobe", "a"))
    }

    @Test
    fun `only radio tags are recognised`() {
        assertThat(isRadioTag(radioTag("ext-deezer-song-1"))).isTrue()
        assertThat(isRadioTag("navidrome_playlist:1")).isFalse()
        assertThat(isRadioTag(null)).isFalse()
    }
}
