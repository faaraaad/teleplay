package com.teleplay.app.data

// Arabic and Persian keyboards type different code points for the same letters.
private fun normalize(text: String) = text.lowercase().replace('ي', 'ی').replace('ك', 'ک')

/** True when every word of [query] appears in at least one of the [fields]. */
fun matchesQuery(query: String, vararg fields: String): Boolean {
    val haystack = fields.joinToString("\n") { normalize(it) }
    return normalize(query).split(Regex("\\s+")).all { it in haystack }
}

/** Searches a song's metadata; the file name also covers the format (mp3, flac, …). */
fun TrackEntity.matches(query: String): Boolean =
    matchesQuery(query, displayName, title, artist, fileName, chatTitle, note)
