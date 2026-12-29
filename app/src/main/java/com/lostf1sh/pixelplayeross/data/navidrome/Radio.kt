package com.lostf1sh.pixelplayeross.data.navidrome

import com.lostf1sh.pixelplayeross.data.model.Song

/**
 * A radio is a queue seeded from one song and topped up with similar ones as it plays. Its items
 * carry this prefix as their playlist id, so playing anything else ends the radio by itself.
 */
private const val RADIO_TAG_PREFIX = "radio:"

/** How many similar songs are asked for at once. */
const val RADIO_BATCH_SIZE = 25

/** The queue is topped up once this many songs or fewer are left after the current one. */
const val RADIO_REFILL_THRESHOLD = 5

fun radioTag(seedNavidromeId: String): String = RADIO_TAG_PREFIX + seedNavidromeId

fun isRadioTag(playlistId: String?): Boolean = playlistId?.startsWith(RADIO_TAG_PREFIX) == true

private val VERSION_SUFFIX = Regex(
    """\s*([(\[][^)\]]*\b(edit|version|remaster(ed)?|mix|feat|ft)\b[^)\]]*[)\]]|-\s[^-]*\b(edit|remaster(ed)?|version)\b.*)""",
    RegexOption.IGNORE_CASE
)

/** Identifies a recording across its radio edits and remasters, which a radio plays only once. */
fun radioTrackKey(title: String, artist: String): String =
    "${title.replace(VERSION_SUFFIX, "").trim().lowercase()}|${artist.trim().lowercase()}"

/** The [candidates] a radio can add: not queued yet, and each recording only once. */
fun newRadioSongs(candidates: List<Song>, queuedKeys: Set<String>): List<Song> {
    val seen = HashSet(queuedKeys)
    return candidates.filter { seen.add(radioTrackKey(it.title, it.artist)) }
}
