package app.tunewell.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Free *and legal* music sources: every track here is Creative Commons or public domain, and
 * every source answers without an account, API key or login. Sites that host copyrighted
 * film/pop songs without a licence are deliberately not included.
 */
data class OnlineTrack(
    /** Stable key "source:id", used to remember what was downloaded. */
    val key: String,
    val source: SourceId,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long,
    /** Direct file URL; null until [MusicSource.resolve] fills it (Internet Archive). */
    val fileUrl: String?,
    val ext: String,
    val license: String,
    val licenseUrl: String?,
    val pageUrl: String?,
    val artworkUrl: String?,
    val genres: List<String> = emptyList(),
    /** Internet Archive items are albums: tracks are listed when opened. */
    val isCollection: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
)

enum class SourceId(val title: String, val blurb: String) {
    Jamendo("Jamendo", "600k+ songs by independent artists · Creative Commons"),
    InternetArchive("Internet Archive", "Netlabels, live concerts, Indian classical, public-domain records"),
    CcMixter("ccMixter", "Lo-fi, instrumentals, remixes · Creative Commons"),
    Wikimedia("Wikimedia Commons", "Classical, folk & historic public-domain recordings"),
}

/** Category chips. Each source turns [query] into its own tag/subject search. */
data class Genre(
    val label: String,
    val query: String,
    val emoji: String,
    /** Limit the chip to these sources (null = all). */
    val sources: Set<SourceId>? = null,
    /** Internet Archive query used instead of the subject search. */
    val iaQuery: String? = null,
    val iaLicense: String? = null,
)

val Genres = listOf(
    // Indian 78 rpm records (1930s-50s): public domain in India 60 years after release.
    Genre(
        "Old Hindi 78 rpm", "", "📻", sources = setOf(SourceId.InternetArchive),
        iaQuery = "collection:(78rpm OR georgeblood) AND (subject:(indian) OR subject:(india) OR language:hin OR language:Hindi OR creator:(VintageSense))",
        iaLicense = "Public domain in India (pre-1965)",
    ),
    Genre("Bollywood style", "bollywood hindi indian", "🇮🇳", sources = setOf(SourceId.Jamendo, SourceId.CcMixter, SourceId.InternetArchive)),
    Genre("Hollywood / English", "english pop", "🎬", sources = setOf(SourceId.Jamendo, SourceId.CcMixter)),
    Genre("K-pop style", "kpop korean", "🇰🇷", sources = setOf(SourceId.Jamendo, SourceId.CcMixter)),
    Genre("Lo-fi", "lofi", "🎧"),
    Genre("Chill", "chill", "🌊"),
    Genre("Pop", "pop", "🎤"),
    Genre("Rock", "rock", "🎸"),
    Genre("Hip hop", "hip hop", "🎙️"),
    Genre("Electronic", "electronic", "🎛️"),
    Genre("Jazz", "jazz", "🎷"),
    Genre("Classical", "classical", "🎻"),
    Genre("Indian classical", "indian classical", "🪕"),
    Genre("Devotional", "devotional", "🙏"),
    Genre("Folk", "folk", "🪗"),
    Genre("Ambient", "ambient", "🌌"),
    Genre("Piano", "piano", "🎹"),
    Genre("Acoustic", "acoustic", "🪵"),
    Genre("Meditation", "meditation", "🧘"),
    Genre("Workout", "energetic", "💪"),
    Genre("Sleep", "sleep", "😴"),
    Genre("Cinematic", "cinematic", "🎬"),
    Genre("Kids", "children", "🧸"),
    Genre("Reggae", "reggae", "🌴"),
    Genre("Blues", "blues", "🎺"),
    Genre("Metal", "metal", "🤘"),
    Genre("World", "world", "🌍"),
    Genre("Live concerts", "live", "🎪"),
)

interface MusicSource {
    val id: SourceId
    suspend fun search(query: String, genre: Genre?, page: Int): List<OnlineTrack>
    /** Tracks inside a collection (album), or the track itself with its file URL filled in. */
    suspend fun resolve(track: OnlineTrack): List<OnlineTrack> = listOf(track)
}

object Sources {
    val all: List<MusicSource> = listOf(JamendoSource, InternetArchiveSource, CcMixterSource, WikimediaSource)
    fun get(id: SourceId) = all.first { it.id == id }

    /** Searches several sources at once and interleaves their results. */
    suspend fun searchAll(ids: List<SourceId>, query: String, genre: Genre?, page: Int): Pair<List<OnlineTrack>, List<String>> = coroutineScope {
        val results = ids.map { id ->
            async {
                val r = runCatching { get(id).search(query, genre, page) }
                r.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
                id to r
            }
        }.awaitAll()
        val errors = results.mapNotNull { (id, r) -> r.exceptionOrNull()?.let { "${id.title}: ${it.message ?: "unreachable"}" } }
        val lists = results.map { it.second.getOrDefault(emptyList()) }
        val merged = buildList {
            val max = lists.maxOfOrNull { it.size } ?: 0
            for (i in 0 until max) lists.forEach { l -> l.getOrNull(i)?.let(::add) }
        }
        merged to errors
    }
}

internal const val USER_AGENT = "Tunewell/0.3 (Android music player; offline listening)"

internal suspend fun httpJson(url: String, timeoutMs: Int = 20_000): String = withContext(Dispatchers.IO) {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = timeoutMs
    c.readTimeout = timeoutMs
    c.setRequestProperty("User-Agent", USER_AGENT)
    c.setRequestProperty("Accept", "application/json")
    try {
        if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
        c.inputStream.bufferedReader().readText()
    } finally {
        c.disconnect()
    }
}

internal fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

internal fun licenseName(code: String?, version: String? = null): String {
    val c = code?.lowercase().orEmpty()
    val base = when {
        c.contains("publicdomain") || c == "pdm" || c == "pd" -> return "Public domain"
        c.contains("zero") || c == "cc0" -> return "CC0 (public domain)"
        c.contains("by-nc-nd") -> "CC BY-NC-ND"
        c.contains("by-nc-sa") -> "CC BY-NC-SA"
        c.contains("by-nc") -> "CC BY-NC"
        c.contains("by-nd") -> "CC BY-ND"
        c.contains("by-sa") -> "CC BY-SA"
        c.contains("by") -> "CC BY"
        c.contains("sampling") -> "CC Sampling+"
        else -> code ?: "Free licence"
    }
    return if (version.isNullOrBlank()) base else "$base $version"
}

private fun licenseFromUrl(url: String?): String {
    if (url.isNullOrBlank()) return "Free licence"
    val u = url.lowercase()
    if ("publicdomain/mark" in u) return "Public domain"
    if ("publicdomain/zero" in u) return "CC0 (public domain)"
    val m = Regex("""licenses/([a-z-]+)/([\d.]+)""").find(u) ?: return licenseName(u)
    return licenseName(m.groupValues[1], m.groupValues[2])
}

// ---- Jamendo, through the Openverse catalogue (no client id needed) ----------------------

object JamendoSource : MusicSource {
    override val id = SourceId.Jamendo

    override suspend fun search(query: String, genre: Genre?, page: Int): List<OnlineTrack> {
        val q = listOf(query, genre?.query).filter { !it.isNullOrBlank() }.joinToString(" ").ifBlank { "music" }
        // Openverse can be slow on a cold start; one retry turns most timeouts into results.
        val body = runCatching { httpJson("https://api.openverse.org/v1/audio/?q=${enc(q)}&source=jamendo&category=music&page_size=20&page=${page + 1}", 30_000) }
            .getOrElse { httpJson("https://api.openverse.org/v1/audio/?q=${enc(q)}&source=jamendo&category=music&page_size=20&page=${page + 1}", 45_000) }
        val arr = JSONObject(body).optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val url = o.optString("url").takeIf { it.startsWith("http") } ?: return@mapNotNull null
            OnlineTrack(
                key = "jamendo:${o.optString("id")}",
                source = id,
                title = o.optString("title").replace('-', ' ').trim().ifEmpty { "Untitled" },
                artist = o.optString("creator").ifEmpty { "Unknown artist" },
                album = o.optJSONObject("audio_set")?.optString("title")?.takeIf { it.isNotBlank() },
                durationMs = o.optLong("duration", 0),
                fileUrl = url,
                ext = "mp3",
                license = licenseName(o.optString("license"), o.optString("license_version")),
                licenseUrl = o.optString("license_url").takeIf { it.isNotBlank() },
                pageUrl = o.optString("foreign_landing_url").takeIf { it.isNotBlank() },
                artworkUrl = o.optString("thumbnail").takeIf { it.startsWith("http") },
                genres = o.optJSONArray("genres")?.let { g -> (0 until g.length()).map { g.getString(it) } }.orEmpty(),
            )
        }
    }
}

// ---- Internet Archive ----------------------------------------------------------------------

object InternetArchiveSource : MusicSource {
    override val id = SourceId.InternetArchive

    override suspend fun search(query: String, genre: Genre?, page: Int): List<OnlineTrack> {
        // Only openly licensed audio: CC/public-domain items, plus the Live Music Archive
        // (etree), whose bands allow free sharing of their concert recordings.
        // A category can name its own public-domain collection (Indian 78 rpm records).
        val parts = if (genre?.iaQuery != null) mutableListOf("mediatype:audio", "(${genre.iaQuery})")
        else mutableListOf("mediatype:audio", "(licenseurl:*creativecommons* OR licenseurl:*publicdomain* OR collection:etree)")
        if (query.isNotBlank()) parts += "(${query.trim()})"
        if (genre != null && genre.iaQuery == null) parts += if (genre.query == "live") "collection:etree" else "(subject:(${genre.query}) OR title:(${genre.query}))"
        if (query.isBlank() && genre == null) parts += "collection:netlabels"
        parts += "NOT collection:(podcasts OR radioprograms OR audio_bookspoetry OR oldtimeradio)"
        val url = "https://archive.org/advancedsearch.php?q=${enc(parts.joinToString(" AND "))}" +
            "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=creator&fl%5B%5D=licenseurl&fl%5B%5D=subject&fl%5B%5D=collection" +
            "&sort%5B%5D=downloads+desc&rows=20&page=${page + 1}&output=json"
        val docs = JSONObject(httpJson(url)).getJSONObject("response").getJSONArray("docs")
        return (0 until docs.length()).map { i ->
            val o = docs.getJSONObject(i)
            val ident = o.getString("identifier")
            val live = o.optJSONArray("collection")?.toString()?.contains("etree") == true
            OnlineTrack(
                key = "ia:$ident",
                source = id,
                title = prettyIa(o.optStringOrFirst("title").ifEmpty { ident }),
                artist = prettyIa(o.optStringOrFirst("creator")).ifEmpty { "Various artists" },
                album = o.optStringOrFirst("title"),
                durationMs = 0,
                fileUrl = null,
                ext = "mp3",
                license = when {
                    genre?.iaLicense != null -> genre.iaLicense
                    live && o.optString("licenseurl").isBlank() -> "Free to share (Live Music Archive)"
                    else -> licenseFromUrl(o.optString("licenseurl"))
                },
                licenseUrl = o.optString("licenseurl").takeIf { it.isNotBlank() },
                pageUrl = "https://archive.org/details/$ident",
                artworkUrl = "https://archive.org/services/img/$ident",
                isCollection = true,
            )
        }
    }

    override suspend fun resolve(track: OnlineTrack): List<OnlineTrack> {
        val ident = track.key.removePrefix("ia:")
        val json = JSONObject(httpJson("https://archive.org/metadata/$ident"))
        val files = json.optJSONArray("files") ?: return emptyList()
        val audio = (0 until files.length()).map { files.getJSONObject(it) }.filter { f ->
            val fmt = f.optString("format")
            fmt == "VBR MP3" || fmt == "128Kbps MP3" || fmt == "MP3" || fmt == "Ogg Vorbis" || fmt == "Flac" || fmt == "MPEG-4 Audio"
        }
        // One file per track: prefer MP3, then Ogg, then M4A, then FLAC.
        val rank = mapOf("VBR MP3" to 0, "MP3" to 1, "128Kbps MP3" to 2, "Ogg Vorbis" to 3, "MPEG-4 Audio" to 4, "Flac" to 5)
        val byTrack = audio.groupBy { it.optString("name").substringBeforeLast('.').substringBeforeLast("_vbr") }
            .map { (_, v) -> v.minBy { rank[it.optString("format")] ?: 9 } }
            .sortedWith(compareBy({ it.optString("track").substringBefore('/').toIntOrNull() ?: 999 }, { it.optString("name") }))
        val meta = json.optJSONObject("metadata")
        return byTrack.map { f ->
            val name = f.optString("name")
            track.copy(
                key = "ia:$ident/$name",
                title = prettyIa(f.optString("title").ifBlank { name.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ') }),
                artist = prettyIa(f.optString("artist").ifBlank { f.optString("creator").ifBlank { meta?.optStringOrFirst("creator").orEmpty().ifBlank { track.artist } } }),
                album = f.optString("album").ifBlank { track.title },
                durationMs = (parseLength(f.optString("length")) * 1000).toLong(),
                fileUrl = "https://archive.org/download/$ident/" + name.split('/').joinToString("/") { enc(it).replace("+", "%20") },
                ext = name.substringAfterLast('.', "mp3").lowercase(),
                isCollection = false,
            )
        }
    }

    private fun parseLength(s: String): Double =
        if (':' in s) s.split(':').fold(0.0) { acc, p -> acc * 60 + (p.toDoubleOrNull() ?: 0.0) } else s.toDoubleOrNull() ?: 0.0
}

private fun JSONObject.optStringOrFirst(name: String): String = when (val v = opt(name)) {
    is JSONArray -> if (v.length() > 0) v.optString(0) else ""
    null -> ""
    else -> v.toString()
}

// ---- ccMixter ------------------------------------------------------------------------------

object CcMixterSource : MusicSource {
    override val id = SourceId.CcMixter

    override suspend fun search(query: String, genre: Genre?, page: Int): List<OnlineTrack> {
        val tag = genre?.query?.replace(" ", "_")?.let { if (it == "lofi") "chill" else it }
        val url = buildString {
            append("https://ccmixter.org/api/query?f=json&limit=20&offset=").append(page * 20)
            append("&sort=rank")
            if (query.isNotBlank()) append("&search=").append(enc(query)).append("&search_type=any")
            if (tag != null) append("&tags=").append(enc(tag))
        }
        val arr = JSONArray(httpJson(url))
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val files = o.optJSONArray("files") ?: return@mapNotNull null
            val file = (0 until files.length()).map { files.getJSONObject(it) }
                .firstOrNull { it.optString("download_url").endsWith(".mp3") } ?: return@mapNotNull null
            val dl = file.optString("download_url")
            val playtime = file.optJSONObject("file_format_info")?.optString("ps").orEmpty()
            OnlineTrack(
                key = "ccmixter:${o.optLong("upload_id")}",
                source = id,
                title = o.optString("upload_name").ifEmpty { "Untitled" },
                artist = o.optString("user_real_name").ifBlank { o.optString("user_name") },
                album = null,
                durationMs = playtime.split(':').fold(0L) { acc, p -> acc * 60 + (p.toLongOrNull() ?: 0) } * 1000,
                fileUrl = dl,
                ext = "mp3",
                license = o.optString("license_name").ifBlank { licenseFromUrl(o.optString("license_url")) }.let {
                    if (it.startsWith("Attribution")) "CC " + it.replace("Attribution", "BY").replace("Noncommercial", "NC").replace("Share-Alike", "SA").replace(" (", " ").removeSuffix(")") else it
                },
                licenseUrl = o.optString("license_url").takeIf { it.isNotBlank() },
                pageUrl = o.optString("file_page_url").takeIf { it.isNotBlank() },
                artworkUrl = null,
                genres = o.optString("upload_tags").split(',').filter { it.isNotBlank() }.take(6),
                // ccMixter's file server refuses hot-linked downloads without a referrer.
                headers = mapOf("Referer" to "https://ccmixter.org/"),
            )
        }
    }
}

// ---- Wikimedia Commons -----------------------------------------------------------------------

object WikimediaSource : MusicSource {
    override val id = SourceId.Wikimedia

    override suspend fun search(query: String, genre: Genre?, page: Int): List<OnlineTrack> {
        val q = listOf(query, genre?.query).filter { !it.isNullOrBlank() }.joinToString(" ").ifBlank { "classical music performance" }
        val url = "https://commons.wikimedia.org/w/api.php?action=query&format=json&generator=search" +
            "&gsrsearch=${enc("$q filetype:audio")}&gsrnamespace=6&gsrlimit=20&gsroffset=${page * 20}" +
            "&prop=imageinfo&iiprop=url%7Csize%7Cmime%7Cextmetadata&iiextmetadatafilter=Artist%7CLicenseShortName%7CLicenseUrl%7CObjectName"
        val pages = JSONObject(httpJson(url)).optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
        return pages.keys().asSequence().mapNotNull { k ->
            val p = pages.getJSONObject(k)
            val info = p.optJSONArray("imageinfo")?.optJSONObject(0) ?: return@mapNotNull null
            val meta = info.optJSONObject("extmetadata")
            fun m(name: String) = meta?.optJSONObject(name)?.optString("value").orEmpty().replace(Regex("<[^>]+>"), "").trim()
            val fileUrl = info.optString("url").substringBefore('?')
            val title = p.optString("title").removePrefix("File:").substringBeforeLast('.')
            OnlineTrack(
                key = "wikimedia:${p.optLong("pageid")}",
                source = id,
                title = m("ObjectName").ifBlank { title }.replace('_', ' '),
                artist = m("Artist").ifBlank { "Wikimedia Commons" }.take(80),
                album = null,
                durationMs = (info.optDouble("duration", 0.0) * 1000).toLong(),
                fileUrl = fileUrl,
                ext = fileUrl.substringAfterLast('.', "ogg").lowercase(),
                license = m("LicenseShortName").ifBlank { "Free licence" },
                licenseUrl = m("LicenseUrl").ifBlank { null },
                pageUrl = info.optString("descriptionurl").takeIf { it.isNotBlank() },
                artworkUrl = null,
            ) to p.optInt("index", 0)
        }.sortedBy { it.second }.map { it.first }
            // Skip short clips (pronunciations, sound samples): keep songs and recordings.
            .filter { it.durationMs == 0L || it.durationMs >= 60_000 }
            .toList()
    }
}

/** "www.VintageSense.com-Vintage-Indian-Music-37" -> "Vintage Indian Music 37". */
private fun prettyIa(s: String): String =
    s.replace(Regex("""(?i)^(https?://)?www\.[a-z0-9-]+\.[a-z.]+[-_ ]*"""), "")
        .replace(Regex("""(?i)^www\.([a-z0-9-]+)\.[a-z.]+$"""), "$1")
        .let { if (' ' !in it && it.count { c -> c == '-' } >= 2) it.replace('-', ' ') else it }
        .trim()
