package app.tunewell.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLongArray
import kotlin.coroutines.coroutineContext

/**
 * Download accelerator: when the server supports byte ranges, a file is fetched over several
 * connections at once (servers like the Internet Archive cap the speed of each connection),
 * and every part resumes from where it stopped after a drop or an app restart.
 */
object SegmentedHttp {
    private const val BUFFER = 128 * 1024
    private const val MIN_SPLIT = 3L * 1024 * 1024

    /** [onProgress] gets (bytes done, total bytes or -1, bytes per second). */
    /**
     * How many connections a host may get. Wikimedia's file servers block clients that open
     * several at once ("too many requests"), so it gets one; others get at most three.
     */
    fun connectionsFor(url: String): Int {
        val host = runCatching { URL(url).host.lowercase() }.getOrDefault("")
        return if (host.endsWith("wikimedia.org") || host.endsWith("wikipedia.org")) 1 else 3
    }

    /** What an earlier, interrupted attempt wrote next to the part file (`<part>.json`). */
    data class SavedMeta(val url: String, val total: Long, val done: List<Long>)

    /**
     * Splits [total] bytes into one range per connection — only when the server honours byte
     * ranges, the file is worth splitting (>= 3 MB) and the host allows more than one connection.
     * An unknown length (total <= 0) gives a single open-ended range.
     */
    fun planSegments(total: Long, ranges: Boolean, maxConnections: Int): List<LongRange> =
        if (ranges && total >= MIN_SPLIT && maxConnections > 1) {
            val n = maxConnections
            val size = total / n
            List(n) { i -> (i * size) until (if (i == n - 1) total else (i + 1) * size) }
        } else {
            listOf(0L until (if (total > 0) total else Long.MAX_VALUE))
        }

    /**
     * Bytes already fetched per segment that can be reused, or null when the earlier attempt
     * must be thrown away: a different URL or length, a server that no longer honours ranges, a
     * part file that is gone, or a different number of segments. Offsets are clamped to their
     * segment so a corrupt counter can never make a part skip bytes.
     */
    fun resumeOffsets(saved: SavedMeta?, url: String, total: Long, ranges: Boolean, partExists: Boolean, segments: List<LongRange>): List<Long>? {
        if (saved == null || saved.total != total || saved.url != url || !ranges || !partExists) return null
        if (saved.done.size != segments.size) return null
        return saved.done.mapIndexed { i, d -> d.coerceIn(0L, segments[i].last - segments[i].first + 1) }
    }

    /** The `Range` header for a segment that already has [done] bytes; open-ended when the length is unknown. */
    fun rangeHeader(range: LongRange, done: Long): String {
        val end = if (range.last >= Long.MAX_VALUE - 1) "" else range.last.toString()
        return "bytes=${range.first + done}-$end"
    }

    /** The full length from a `Content-Range: bytes 0-0/12345` header, or -1 when the server did not say. */
    fun totalFromContentRange(header: String?): Long = header?.substringAfter('/', "")?.trim()?.toLongOrNull() ?: -1

    internal fun parseMeta(text: String?): SavedMeta? = runCatching {
        val o = JSONObject(text ?: return null)
        val arr = o.optJSONArray("done") ?: return null
        SavedMeta(o.optString("url"), o.optLong("total"), (0 until arr.length()).map { arr.optLong(it) })
    }.getOrNull()

    suspend fun download(url: String, part: File, onProgress: (Long, Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val maxConnections = connectionsFor(url)
        part.parentFile?.mkdirs()
        val meta = File(part.path + ".json")
        val probe = probe(url)
        val total = probe.total
        val segments = planSegments(total, probe.ranges, maxConnections)

        // Resume: reuse bytes already fetched when the earlier attempt had the same layout.
        val done = AtomicLongArray(segments.size)
        val saved = parseMeta(runCatching { meta.readText() }.getOrNull())
        val offsets = resumeOffsets(saved, url, total, probe.ranges, part.exists(), segments)
        if (offsets != null) offsets.forEachIndexed { i, d -> done.set(i, d) } else part.delete()
        if (total > 0) RandomAccessFile(part, "rw").use { it.setLength(total) }

        fun doneSum(): Long { var s = 0L; for (i in 0 until done.length()) s += done.get(i); return s }
        fun saveMeta() = runCatching {
            meta.writeText(JSONObject().put("url", url).put("total", total).put("done", JSONArray((0 until done.length()).map { done.get(it) })).toString())
        }

        coroutineScope {
            val reporter = launch {
                var lastBytes = doneSum()
                var lastTime = System.nanoTime()
                var speed = 0.0
                while (isActive) {
                    delay(500)
                    val now = System.nanoTime()
                    val bytes = doneSum()
                    val inst = (bytes - lastBytes) * 1e9 / (now - lastTime).coerceAtLeast(1)
                    speed = if (speed == 0.0) inst else speed * 0.7 + inst * 0.3
                    lastBytes = bytes
                    lastTime = now
                    onProgress(bytes, total, speed.toLong())
                    saveMeta()
                }
            }
            segments.mapIndexed { i, range ->
                async { fetchRange(probe.finalUrl, part, range, i, done, ranged = probe.ranges) }
            }.awaitAll()
            reporter.cancel()
        }
        if (total > 0 && part.length() != total) throw IOException("Incomplete download")
        onProgress(doneSum(), total, 0)
        meta.delete()
    }

    private suspend fun fetchRange(url: String, part: File, range: LongRange, index: Int, done: AtomicLongArray, ranged: Boolean) {
        var failures = 0
        while (true) {
            val from = range.first + done.get(index)
            if (range.last != Long.MAX_VALUE - 1 && from > range.last) return
            try {
                val c = open(url)
                if (ranged || from > 0) c.setRequestProperty("Range", rangeHeader(range, done.get(index)))
                try {
                    val code = c.responseCode
                    if (code !in 200..299) throw IOException("HTTP $code")
                    // A server that ignores Range sends the whole file: start that part over.
                    if (from > 0 && code == 200) done.set(index, 0)
                    RandomAccessFile(part, "rw").use { raf ->
                        raf.seek(range.first + done.get(index))
                        c.inputStream.use { input ->
                            val buf = ByteArray(BUFFER)
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                raf.write(buf, 0, n)
                                done.addAndGet(index, n.toLong())
                            }
                        }
                    }
                    return
                } finally {
                    c.disconnect()
                }
            } catch (e: IOException) {
                // "Too many requests": stop now; the job retries later with a longer back-off.
                if (e.message == "HTTP 429" || e.message == "HTTP 403") throw e
                if (++failures > 4) throw e
                delay(1000L * failures)
            }
        }
    }

    private class Probe(val finalUrl: String, val total: Long, val ranges: Boolean)

    private fun probe(url: String): Probe {
        val c = open(url)
        c.setRequestProperty("Range", "bytes=0-0")
        try {
            val code = c.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            val finalUrl = c.url.toString()
            return if (code == 206) {
                val total = totalFromContentRange(c.getHeaderField("Content-Range"))
                Probe(finalUrl, total, total > 0)
            } else {
                Probe(finalUrl, c.contentLengthLong, false)
            }
        } finally {
            c.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 20_000
        readTimeout = 30_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", USER_AGENT)
        setRequestProperty("Accept-Encoding", "identity")
    }
}
