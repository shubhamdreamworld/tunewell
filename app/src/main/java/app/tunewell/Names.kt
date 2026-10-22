package app.tunewell

import java.text.Collator
import java.util.Locale

/** Cleaning, splitting and sorting of artist/song/album names. */
object Names {
    const val UNKNOWN_ARTIST = "Unknown artist"

    /** Tags some download sites prefix, e.g. "[Ds] Shruti Pathak", "(Rp) Soham". */
    private val sourceTag = Regex("""^\s*[\[(][^\])]{1,6}[\])]\s*""")
    private val unknown = setOf("", "<unknown>", "[unknown]", "unknown", "unknown artist", "various", "na", "n/a", "-")

    /** Splits "A & B", "A, B", "A feat. B", "A ft B", "A x B", "A / B", "A and B". */
    private val separators = Regex("""\s*(?:,|;|/|&|\+|\s+feat\.?\s+|\s+ft\.?\s+|\s+featuring\s+|\s+x\s+|\s+and\s+|\s+with\s+|\s+vs\.?\s+)\s*""", RegexOption.IGNORE_CASE)

    fun cleanArtist(raw: String?): String {
        val s = raw.orEmpty().replace(sourceTag, "").replace(Regex("\\s+"), " ").trim().trim('-', '_', '.', ',')
        return if (s.lowercase() in unknown) UNKNOWN_ARTIST else s
    }

    fun splitArtists(artist: String): List<String> {
        if (artist == UNKNOWN_ARTIST) return listOf(UNKNOWN_ARTIST)
        val parts = artist.split(separators).map { cleanArtist(it) }.filter { it != UNKNOWN_ARTIST && it.length > 1 }
        return parts.distinctBy { key(it) }.ifEmpty { listOf(artist) }
    }

    /** Grouping key: case, accents, dots and spacing don't make two different singers. */
    fun key(name: String): String =
        java.text.Normalizer.normalize(name.lowercase(Locale.ROOT), java.text.Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
            .replace(Regex("""[^\p{L}\p{Nd}]+"""), "")

    private val collator: Collator = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }

    /** Text used for ordering: leading spaces, quotes, brackets and "The " don't count. */
    private fun sortText(s: String): String =
        s.replace(sourceTag, "").trimStart { !it.isLetterOrDigit() }.removePrefix("The ").removePrefix("the ")

    /** A–Z by letters first, then names starting with numbers/symbols; Hindi etc. sort correctly. */
    fun <T> comparator(selector: (T) -> String): Comparator<T> = Comparator { a, b ->
        val x = sortText(selector(a))
        val y = sortText(selector(b))
        val gx = if (x.firstOrNull()?.isLetter() == true) 0 else 1
        val gy = if (y.firstOrNull()?.isLetter() == true) 0 else 1
        if (gx != gy) gx - gy else collator.compare(x, y)
    }
}
