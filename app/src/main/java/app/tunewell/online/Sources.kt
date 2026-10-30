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
    /**
     * Only Internet Archive items whose `year` or `date` metadata is in or before this year are
     * fetched, and only those are labelled public domain (see [Ia.licenseLabel]).
     */
    val iaMaxYear: Int? = null,
)

/**
 * India's Copyright Act, s. 27: a sound recording is protected for 60 years counted from the
 * start of the year after publication. In 2026 that means recordings published in or before
 * 1965. Keep this in step with the calendar (2027 → 1966, …).
 */
const val INDIA_PD_LAST_YEAR = 1965

val Genres = listOf(
    // Indian 78 rpm records: only items the Archive dates to 1965 or earlier (public domain in India).
    Genre(
        "Old Hindi 78 rpm", "", "📻", sources = setOf(SourceId.InternetArchive),
        iaQuery = "collection:(78rpm OR georgeblood) AND (subject:(indian) OR subject:(india) OR language:hin OR language:Hindi OR creator:(VintageSense))",
        iaMaxYear = INDIA_PD_LAST_YEAR,
    ),
    Genre("Bollywood style", "bollywood hindi indian", "🇮🇳", sources = setOf(SourceId.Jamendo, SourceId.InternetArchive)),
    Genre("Hollywood / English", "english pop", "🎬", sources = setOf(SourceId.Jamendo)),
    Genre("K-pop style", "kpop korean", "🇰🇷", sources = setOf(SourceId.Jamendo)),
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
    val all: List<MusicSource> = listOf(JamendoSource, InternetArchiveSource, WikimediaSource)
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

/** Recent API answers, so repeating a search (or going back) costs no data on a weak connection. */
private object ResponseCache {
    private const val TTL_MS = 30 * 60_000L
    private val map = object : LinkedHashMap<String, Pair<Long, String>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, String>>?) = size > 80
    }

    @Synchronized fun get(url: String): String? = map[url]?.takeIf { System.currentTimeMillis() - it.first < TTL_MS }?.second
    @Synchronized fun put(url: String, body: String) { map[url] = System.currentTimeMillis() to body }
}

/**
 * GET a JSON API. Mobile networks often stall on the first try, so a failed request is
 * retried once with a longer timeout before giving up.
 */
internal suspend fun httpJson(url: String, timeoutMs: Int = 25_000): String = withContext(Dispatchers.IO) {
    ResponseCache.get(url)?.let { return@withContext it }
    var last: Exception? = null
    for (attempt in 0..1) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = if (attempt == 0) timeoutMs else timeoutMs * 2
        c.readTimeout = if (attempt == 0) timeoutMs else timeoutMs * 2
        c.setRequestProperty("User-Agent", USER_AGENT)
        c.setRequestProperty("Accept", "application/json")
        try {
            val code = c.responseCode
            if (code in 200..299) return@withContext c.inputStream.bufferedReader().readText().also { ResponseCache.put(url, it) }
            last = IllegalStateException("HTTP $code")
            if (code in 400..499 && code != 429) break // a bad request will not get better on retry
        } catch (e: java.io.IOException) {
            last = e
        } finally {
            c.disconnect()
        }
        kotlinx.coroutines.delay(800)
    }
    throw last ?: IllegalStateException("unreachable")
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

internal fun licenseFromUrl(url: String?): String {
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

    internal fun searchUrl(query: String, genre: Genre?, page: Int): String {
        val q = listOf(query, genre?.query).filter { !it.isNullOrBlank() }.joinToString(" ").ifBlank { "music" }
        return "https://api.openverse.org/v1/audio/?q=${enc(q)}&source=jamendo&category=music&page_size=20&page=${page + 1}"
    }

    override suspend fun search(query: String, genre: Genre?, page: Int): List<OnlineTrack> {
        // Openverse can be slow on a cold start (httpJson retries once with a longer timeout).
        val body = httpJson(searchUrl(query, genre, page), 30_000)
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

/** The pure (testable) parts of the Internet Archive source: query text, URL and licence labels. */
object Ia {
    const val LICENCE_NOT_STATED = "Licence not stated"
    const val LIVE_MUSIC_ARCHIVE = "Free to share (Live Music Archive)"

    /**
     * Lucene query for `advancedsearch.php`. Only openly licensed audio: CC/public-domain items,
     * plus the Live Music Archive (etree), whose bands allow free sharing of their concert
     * recordings. A category can name its own collection (Indian 78 rpm records) and must then
     * also give [Genre.iaMaxYear]: the Archive's own `year` or `date` field has to prove the
     * recording is old enough, otherwise the item is not fetched at all.
     */
    fun searchQuery(query: String, genre: Genre?): String {
        val parts = if (genre?.iaQuery != null) mutableListOf("mediatype:audio", "(${genre.iaQuery})")
        else mutableListOf("mediatype:audio", "(licenseurl:*creativecommons* OR licenseurl:*publicdomain* OR collection:etree)")
        genre?.iaMaxYear?.let { parts += yearFilter(it) }
        if (query.isNotBlank()) parts += "(${query.trim()})"
        if (genre != null && genre.iaQuery == null) parts += if (genre.query == "live") "collection:etree" else "(subject:(${genre.query}) OR title:(${genre.query}))"
        if (query.isBlank() && genre == null) parts += "collection:netlabels"
        parts += "NOT collection:(podcasts OR radioprograms OR audio_bookspoetry OR oldtimeradio)"
        return parts.joinToString(" AND ")
    }

    /**
     * `year` is a plain string field on the Archive (lexical range works for four-digit years),
     * `date` a real date field; either one dated at or before [maxYear] lets an item through.
     */
    fun yearFilter(maxYear: Int) = "(year:[1800 TO $maxYear] OR date:[1800-01-01 TO $maxYear-12-31])"

    fun searchUrl(query: String, genre: Genre?, page: Int): String =
        "https://archive.org/advancedsearch.php?q=${enc(searchQuery(query, genre))}" +
            "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=creator&fl%5B%5D=licenseurl&fl%5B%5D=subject&fl%5B%5D=collection" +
            "&fl%5B%5D=year&fl%5B%5D=date" +
            "&sort%5B%5D=downloads+desc&rows=20&page=${page + 1}&output=json"

    /** The year an item was published, from its `year` field, else from its `date`; null when the Archive has neither. */
    fun yearOf(year: String?, date: String?): Int? {
        fun pick(s: String?) = s?.let { Regex("""\b(1[6-9]\d\d|20\d\d)\b""").find(it)?.value?.toInt() }
        return pick(year) ?: pick(date)
    }

    /**
     * The licence shown under a search result. Public domain in India is claimed only when the
     * item's own metadata dates it at or before [maxYear]; otherwise the Archive's licence URL
     * decides, and an item with no licence and no usable year is "Licence not stated".
     */
    fun licenseLabel(year: Int?, licenseUrl: String?, live: Boolean, maxYear: Int?): String = when {
        maxYear != null && year != null && year <= maxYear -> "Public domain in India (recorded $year)"
        !licenseUrl.isNullOrBlank() -> licenseFromUrl(licenseUrl)
        live -> LIVE_MUSIC_ARCHIVE
        else -> LICENCE_NOT_STATED
    }
}

object InternetArchiveSource : MusicSource {
    override val id = SourceId.InternetArchive

    override suspend fun search(query: String, genre: Genre?, page: Int): List<OnlineTrack> {
        val docs = JSONObject(httpJson(Ia.searchUrl(query, genre, page))).getJSONObject("response").getJSONArray("docs")
        return (0 until docs.length()).map { i ->
            val o = docs.getJSONObject(i)
            val ident = o.getString("identifier")
            val live = o.optJSONArray("collection")?.toString()?.contains("etree") == true
            val year = Ia.yearOf(o.optStringOrFirst("year"), o.optStringOrFirst("date"))
            OnlineTrack(
                key = "ia:$ident",
                source = id,
                title = prettyIa(o.optStringOrFirst("title").ifEmpty { ident }),
                artist = prettyIa(o.optStringOrFirst("creator")).ifEmpty { "Various artists" },
                album = o.optStringOrFirst("title"),
                durationMs = 0,
                fileUrl = null,
                ext = "mp3",
                license = Ia.licenseLabel(year, o.optString("licenseurl"), live, genre?.iaMaxYear),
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

// ---- Wikimedia Commons -----------------------------------------------------------------------

object WikimediaSource : MusicSource {
    override val id = SourceId.Wikimedia

    internal fun searchUrl(query: String, genre: Genre?, page: Int): String {
        val q = listOf(query, genre?.query).filter { !it.isNullOrBlank() }.joinToString(" ").ifBlank { "classical music performance" }
        return "https://commons.wikimedia.org/w/api.php?action=query&format=json&generator=search" +
            "&gsrsearch=${enc("$q filetype:audio")}&gsrnamespace=6&gsrlimit=20&gsroffset=${page * 20}" +
            "&prop=imageinfo&iiprop=url%7Csize%7Cmime%7Cextmetadata&iiextmetadatafilter=Artist%7CLicenseShortName%7CLicenseUrl%7CObjectName"
    }

    override suspend fun search(query: String, genre: Genre?, page: Int): List<OnlineTrack> {
        val pages = JSONObject(httpJson(searchUrl(query, genre, page))).optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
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
internal fun prettyIa(s: String): String =
    s.replace(Regex("""(?i)^(https?://)?www\.[a-z0-9-]+\.[a-z.]+[-_ ]*"""), "")
        .replace(Regex("""(?i)^www\.([a-z0-9-]+)\.[a-z.]+$"""), "$1")
        .replace(Regex("""(?i)[ _.-]*_?INH\d+\b"""), "")
        .replace(Regex("""(?i)\.(mp3|ogg|oga|flac|m4a|wav|aiff?)$"""), "")
        .replace('_', ' ')
        .let { if (' ' !in it && it.count { c -> c == '-' } >= 2) it.replace('-', ' ') else it }
        .replace(Regex("\\s{2,}"), " ")
        .trim()
