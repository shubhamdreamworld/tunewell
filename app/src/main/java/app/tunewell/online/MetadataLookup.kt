package app.tunewell.online

import kotlinx.coroutines.delay
import org.json.JSONObject

data class FoundTags(val artist: String, val album: String?)

/**
 * Fills in missing artist/album names from MusicBrainz, the free open music database
 * (no account or key; they ask for at most one request per second and a real User-Agent).
 * Only confident matches (score >= 90 and the same title) are accepted.
 */
object MetadataLookup {
    private var lastCall = 0L

    suspend fun lookup(title: String, preferIndia: Boolean = true): FoundTags? {
        val clean = title.replace(Regex("""\s*\(.*?\)\s*"""), " ").trim()
        if (clean.length < 2) return null
        val escaped = clean.replace("\"", "")
        val queries = buildList {
            if (preferIndia) add("recording:\"$escaped\" AND country:IN")
            add("recording:\"$escaped\"")
        }
        for (q in queries) {
            politeWait()
            val body = runCatching {
                httpJson("https://musicbrainz.org/ws/2/recording?query=${enc(q)}&limit=5&fmt=json", 15_000)
            }.getOrNull() ?: continue
            val recs = JSONObject(body).optJSONArray("recordings") ?: continue
            for (i in 0 until recs.length()) {
                val r = recs.getJSONObject(i)
                if (r.optInt("score") < 90) break
                if (!sameTitle(r.optString("title"), clean)) continue
                val credit = r.optJSONArray("artist-credit") ?: continue
                val artist = buildString {
                    for (j in 0 until credit.length()) {
                        val c = credit.getJSONObject(j)
                        append(c.optString("name").ifBlank { c.optJSONObject("artist")?.optString("name").orEmpty() })
                        append(c.optString("joinphrase"))
                    }
                }.trim()
                if (artist.isBlank()) continue
                val album = r.optJSONArray("releases")?.let { rel ->
                    (0 until rel.length()).map { rel.getJSONObject(it) }
                        .firstOrNull { it.optJSONObject("release-group")?.optString("primary-type") == "Album" || it.optJSONObject("release-group")?.optString("primary-type") == "Soundtrack" }
                        ?.optString("title") ?: rel.optJSONObject(0)?.optString("title")
                }?.takeIf { it.isNotBlank() }
                return FoundTags(artist, album)
            }
        }
        return null
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{Nd}]"), "")
    private fun sameTitle(a: String, b: String) = norm(a) == norm(b) || norm(a).startsWith(norm(b)) || norm(b).startsWith(norm(a))

    private suspend fun politeWait() {
        val wait = 1100 - (System.currentTimeMillis() - lastCall)
        if (wait > 0) delay(wait)
        lastCall = System.currentTimeMillis()
    }
}
