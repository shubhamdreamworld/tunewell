package app.tunewell

import android.content.Context
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(val songKey: String, val lines: List<LyricLine>, val synced: Boolean, val source: String)

/**
 * Lyrics, in order of preference: tags inside the file (ID3 USLT/SYLT-as-LRC, Vorbis LYRICS),
 * a matching .lrc next to the file, a cached online result, then LRCLIB on request.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
object LyricsRepo {

    private val timeTag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")

    fun parse(songKey: String, raw: String, source: String): Lyrics? {
        val text = raw.replace("\r\n", "\n").trim()
        if (text.isEmpty()) return null
        val lines = mutableListOf<LyricLine>()
        text.lineSequence().forEach { line ->
            val tags = timeTag.findAll(line).toList()
            if (tags.isEmpty()) return@forEach
            val words = line.substring(tags.last().range.last + 1).trim()
            tags.forEach { m ->
                val (mm, ss, frac) = m.destructured
                val fracMs = when (frac.length) { 0 -> 0; 1 -> frac.toInt() * 100; 2 -> frac.toInt() * 10; else -> frac.take(3).toInt() }
                lines += LyricLine(mm.toLong() * 60_000 + ss.toLong() * 1000 + fracMs, words)
            }
        }
        return if (lines.size >= 2) {
            Lyrics(songKey, lines.sortedBy { it.timeMs }, synced = true, source = source)
        } else {
            // Plain text; ignore LRC header-only files like "[ar:...]".
            val plain = text.lineSequence().filterNot { it.trim().matches(Regex("""\[\w+:.*]""")) }.toList()
            if (plain.all { it.isBlank() }) null
            else Lyrics(songKey, plain.map { LyricLine(-1, it) }, synced = false, source = source)
        }
    }

    fun fromMetadata(songKey: String, entries: List<Metadata.Entry>): Lyrics? {
        for (e in entries) {
            val raw = when (e) {
                is VorbisComment -> e.value.takeIf { e.key.equals("LYRICS", true) || e.key.equals("UNSYNCEDLYRICS", true) || e.key.equals("SYNCEDLYRICS", true) }
                is TextInformationFrame -> e.values.firstOrNull()?.takeIf { e.id == "USLT" || e.description.equals("LYRICS", true) }
                is BinaryFrame -> if (e.id == "USLT") decodeUslt(e.data) else null
                else -> null
            }
            if (!raw.isNullOrBlank()) parse(songKey, raw, "Embedded")?.let { return it }
        }
        return null
    }

    /** USLT: encoding(1) language(3) description(null-terminated) text. */
    private fun decodeUslt(data: ByteArray): String? = runCatching {
        if (data.size < 5) return null
        val enc = data[0].toInt()
        val charset = when (enc) { 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; 3 -> Charsets.UTF_8; else -> Charsets.ISO_8859_1 }
        val wide = enc == 1 || enc == 2
        var i = 4
        if (wide) {
            while (i + 1 < data.size && !(data[i] == 0.toByte() && data[i + 1] == 0.toByte())) i += 2
            i += 2
        } else {
            while (i < data.size && data[i] != 0.toByte()) i++
            i += 1
        }
        String(data, i.coerceAtMost(data.size), (data.size - i).coerceAtLeast(0), charset).trimEnd('\u0000')
    }.getOrNull()

    suspend fun sidecar(songKey: String, path: String?): Lyrics? = withContext(Dispatchers.IO) {
        if (path.isNullOrEmpty()) return@withContext null
        val base = path.substringBeforeLast('.')
        // Readable on Android 10 and older, or when the user granted all-files access.
        listOf("$base.lrc", "$base.LRC", "$base.txt").firstNotNullOfOrNull { p ->
            runCatching { File(p).takeIf { it.canRead() }?.readText() }.getOrNull()?.let { parse(songKey, it, "LRC file") }
        }
    }

    private fun cacheFile(context: Context, songKey: String) = File(File(context.filesDir, "lyrics").apply { mkdirs() }, "$songKey.lrc")

    suspend fun cached(context: Context, songKey: String): Lyrics? = withContext(Dispatchers.IO) {
        val f = cacheFile(context, songKey)
        if (f.exists()) parse(songKey, f.readText(), "LRCLIB") else null
    }

    /** Looks the song up on lrclib.net (free, no key). Returns null when nothing matches. */
    suspend fun fetchOnline(context: Context, songKey: String, title: String, artist: String, album: String?, durationMs: Long): Lyrics? =
        withContext(Dispatchers.IO) {
            fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
            val cleanTitle = title.replace(Regex("""_INH\d+|\(.*?(official|lyric|video|audio).*?\)""", RegexOption.IGNORE_CASE), "").trim()
            val q = buildString {
                append("https://lrclib.net/api/get?track_name=").append(enc(cleanTitle))
                if (artist != "Unknown artist") append("&artist_name=").append(enc(artist))
                if (!album.isNullOrBlank() && album != "Unknown album") append("&album_name=").append(enc(album))
                if (durationMs > 0) append("&duration=").append(durationMs / 1000)
            }
            val body = httpGet(q) ?: httpGet("https://lrclib.net/api/search?q=" + enc("$cleanTitle ${if (artist == "Unknown artist") "" else artist}".trim()))
                ?.let { arr -> org.json.JSONArray(arr).optJSONObject(0)?.toString() }
                ?: return@withContext null
            val json = JSONObject(body)
            val raw = json.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                ?: json.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
                ?: return@withContext null
            cacheFile(context, songKey).writeText(raw)
            parse(songKey, raw, "LRCLIB")
        }

    private fun httpGet(url: String): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Tunewell/0.2 (Android music player)")
        try {
            if (c.responseCode != 200) null else c.inputStream.bufferedReader().readText()
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    suspend fun save(context: Context, songKey: String, raw: String) = withContext(Dispatchers.IO) {
        cacheFile(context, songKey).writeText(raw)
    }
}
