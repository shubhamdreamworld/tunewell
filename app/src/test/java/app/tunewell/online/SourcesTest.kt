package app.tunewell.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

/** URL building and licence labelling of the free-music sources (no network). */
class SourcesTest {
    private val oldHindi = Genres.first { it.label == "Old Hindi 78 rpm" }
    private val lofi = Genres.first { it.label == "Lo-fi" }
    private val live = Genres.first { it.label == "Live concerts" }

    private fun q(url: String): String = URLDecoder.decode(url.substringAfter("?q=").substringBefore("&"), "UTF-8")

    // ---- Internet Archive: query text ----

    @Test fun oldHindiCategoryHasADateFilterOnBothFields() {
        val query = Ia.searchQuery("", oldHindi)
        assertTrue(query, "year:[1800 TO 1965]" in query)
        assertTrue(query, "date:[1800-01-01 TO 1965-12-31]" in query)
        // The filter is a required clause of its own, not an optional part of the collection OR.
        assertTrue(query, " AND (year:[1800 TO 1965] OR date:[1800-01-01 TO 1965-12-31]) " in query)
    }

    @Test fun oldHindiCategoryStillNamesItsCollections() {
        val query = Ia.searchQuery("", oldHindi)
        assertTrue(query.startsWith("mediatype:audio AND (collection:(78rpm OR georgeblood)"))
        assertTrue("excluded collections", "NOT collection:(podcasts OR radioprograms OR audio_bookspoetry OR oldtimeradio)" in query)
    }

    @Test fun dateFilterTracksTheConstant() {
        assertEquals(1965, INDIA_PD_LAST_YEAR)
        assertEquals("(year:[1800 TO 1965] OR date:[1800-01-01 TO 1965-12-31])", Ia.yearFilter(1965))
        assertEquals("(year:[1800 TO 1966] OR date:[1800-01-01 TO 1966-12-31])", Ia.yearFilter(1966))
    }

    @Test fun ordinaryCategoriesHaveNoDateFilterButRequireALicence() {
        val query = Ia.searchQuery("", lofi)
        assertFalse(query, "year:" in query)
        assertTrue(query, "(licenseurl:*creativecommons* OR licenseurl:*publicdomain* OR collection:etree)" in query)
        assertTrue(query, "(subject:(lofi) OR title:(lofi))" in query)
    }

    @Test fun liveCategoryUsesTheLiveMusicArchive() {
        val query = Ia.searchQuery("", live)
        assertTrue(query, " AND collection:etree AND " in query)
    }

    @Test fun freeTextSearchIsAddedAsItsOwnClause() {
        val query = Ia.searchQuery("  lata mangeshkar ", oldHindi)
        assertTrue(query, " AND (lata mangeshkar) AND " in query)
    }

    @Test fun emptySearchWithoutCategoryFallsBackToNetlabels() {
        val query = Ia.searchQuery("", null)
        assertTrue(query, "collection:netlabels" in query)
        assertFalse(query, "year:" in query)
    }

    // ---- Internet Archive: URL ----

    @Test fun archiveUrlIsEncodedAndAsksForYearAndDate() {
        val url = Ia.searchUrl("sitar", oldHindi, 0)
        assertTrue(url.startsWith("https://archive.org/advancedsearch.php?q="))
        assertFalse("spaces must be encoded", ' ' in url)
        assertTrue(url, "&fl%5B%5D=year&fl%5B%5D=date" in url)
        assertTrue(url, "&fl%5B%5D=licenseurl" in url)
        assertTrue(url, "&rows=20&page=1&output=json" in url)
        assertEquals(Ia.searchQuery("sitar", oldHindi), q(url))
    }

    @Test fun archivePagesAreOneBased() {
        assertTrue("&page=3&" in Ia.searchUrl("", null, 2))
    }

    // ---- Internet Archive: year parsing ----

    @Test fun yearComesFromTheYearFieldFirst() {
        assertEquals(1948, Ia.yearOf("1948", "1950-01-01T00:00:00Z"))
        assertEquals(1950, Ia.yearOf(null, "1950-01-01T00:00:00Z"))
        assertEquals(1950, Ia.yearOf("", "1950"))
        assertEquals(1932, Ia.yearOf("[1932]", null))
        assertEquals(1960, Ia.yearOf("ca. 1960", null))
    }

    @Test fun unknownYearIsNull() {
        assertNull(Ia.yearOf(null, null))
        assertNull(Ia.yearOf("", ""))
        assertNull(Ia.yearOf("unknown", "n.d."))
        assertNull("a bare 2-digit year is not trusted", Ia.yearOf("48", null))
    }

    // ---- Internet Archive: licence label ----

    @Test fun publicDomainClaimedOnlyWithAnOldEnoughYear() {
        assertEquals("Public domain in India (recorded 1948)", Ia.licenseLabel(1948, null, false, INDIA_PD_LAST_YEAR))
        assertEquals("Public domain in India (recorded 1965)", Ia.licenseLabel(1965, null, false, INDIA_PD_LAST_YEAR))
        assertEquals(Ia.LICENCE_NOT_STATED, Ia.licenseLabel(1966, null, false, INDIA_PD_LAST_YEAR))
        assertEquals(Ia.LICENCE_NOT_STATED, Ia.licenseLabel(null, null, false, INDIA_PD_LAST_YEAR))
        assertEquals(Ia.LICENCE_NOT_STATED, Ia.licenseLabel(null, "", false, INDIA_PD_LAST_YEAR))
    }

    @Test fun tooNewItemsFallBackToTheirOwnLicence() {
        assertEquals("CC BY 4.0", Ia.licenseLabel(1990, "https://creativecommons.org/licenses/by/4.0/", false, INDIA_PD_LAST_YEAR))
        assertEquals("Public domain", Ia.licenseLabel(null, "http://creativecommons.org/publicdomain/mark/1.0/", false, INDIA_PD_LAST_YEAR))
    }

    @Test fun noDateFilterMeansNoPublicDomainClaimFromAge() {
        // An ordinary category: an old year alone proves nothing without the Archive's licence.
        assertEquals(Ia.LICENCE_NOT_STATED, Ia.licenseLabel(1940, null, false, null))
        assertEquals("CC BY-SA 3.0", Ia.licenseLabel(1940, "https://creativecommons.org/licenses/by-sa/3.0/", false, null))
    }

    @Test fun liveMusicArchiveWithoutLicenceUrl() {
        assertEquals(Ia.LIVE_MUSIC_ARCHIVE, Ia.licenseLabel(null, null, true, null))
        assertEquals("CC BY-NC-ND 2.5", Ia.licenseLabel(null, "https://creativecommons.org/licenses/by-nc-nd/2.5/", true, null))
    }

    // ---- licence names ----

    @Test fun licenseNamesFromOpenverseCodes() {
        assertEquals("CC BY 3.0", licenseName("by", "3.0"))
        assertEquals("CC BY-NC-SA 3.0", licenseName("by-nc-sa", "3.0"))
        assertEquals("CC BY-NC-ND", licenseName("BY-NC-ND", null))
        assertEquals("CC BY-NC", licenseName("by-nc", ""))
        assertEquals("CC BY-ND 4.0", licenseName("by-nd", "4.0"))
        assertEquals("CC BY-SA", licenseName("by-sa"))
        assertEquals("CC Sampling+ 1.0", licenseName("sampling+", "1.0"))
    }

    @Test fun publicDomainCodesIgnoreTheVersion() {
        assertEquals("CC0 (public domain)", licenseName("cc0", "1.0"))
        assertEquals("Public domain", licenseName("pdm", "1.0"))
        assertEquals("Public domain", licenseName("publicdomain"))
        assertEquals("Free licence", licenseName(null))
        assertEquals("Custom", licenseName("Custom"))
    }

    @Test fun licenseFromUrls() {
        assertEquals("CC BY-NC-SA 4.0", licenseFromUrl("https://creativecommons.org/licenses/by-nc-sa/4.0/"))
        assertEquals("CC BY 3.0", licenseFromUrl("HTTP://CREATIVECOMMONS.ORG/LICENSES/BY/3.0/"))
        assertEquals("Public domain", licenseFromUrl("https://creativecommons.org/publicdomain/mark/1.0/"))
        assertEquals("CC0 (public domain)", licenseFromUrl("https://creativecommons.org/publicdomain/zero/1.0/"))
        assertEquals("Free licence", licenseFromUrl(null))
        assertEquals("Free licence", licenseFromUrl("  "))
    }

    // ---- Jamendo (Openverse) ----

    @Test fun jamendoUrlCombinesQueryAndCategory() {
        val url = JamendoSource.searchUrl("rain", lofi, 0)
        assertTrue(url.startsWith("https://api.openverse.org/v1/audio/?q=rain+lofi&"))
        assertTrue(url, "&source=jamendo&category=music&page_size=20&page=1" in url)
    }

    @Test fun jamendoEmptySearchAsksForMusicAndPagesFromOne() {
        assertTrue("?q=music&" in JamendoSource.searchUrl("", null, 0))
        assertTrue("&page=4" in JamendoSource.searchUrl("", null, 3))
        assertTrue("?q=%E0%A4%B2%E0%A4%A4%E0%A4%BE&" in JamendoSource.searchUrl("लता", null, 0))
    }

    // ---- Wikimedia Commons ----

    @Test fun wikimediaUrlSearchesAudioFilesWithOffset() {
        val url = WikimediaSource.searchUrl("raga", null, 2)
        assertTrue(url.startsWith("https://commons.wikimedia.org/w/api.php?action=query&format=json&generator=search"))
        assertTrue(url, "&gsrsearch=raga+filetype%3Aaudio&gsrnamespace=6&gsrlimit=20&gsroffset=40" in url)
        assertTrue(url, "LicenseShortName%7CLicenseUrl" in url)
    }

    @Test fun wikimediaEmptySearchHasADefault() {
        assertTrue("gsrsearch=classical+music+performance+filetype%3Aaudio" in WikimediaSource.searchUrl("", null, 0))
    }

    // ---- titles ----

    @Test fun prettyArchiveTitles() {
        assertEquals("Vintage Indian Music 37", prettyIa("www.VintageSense.com-Vintage-Indian-Music-37"))
        assertEquals("Aaj Ki Raat", prettyIa("Aaj_Ki_Raat.mp3"))
        assertEquals("Mera Joota Hai Japani", prettyIa("Mera Joota Hai Japani_INH12345"))
        assertEquals("Shree 420", prettyIa("  Shree  420 "))
        assertEquals("Already-fine", prettyIa("Already-fine"))
    }

    @Test fun categoriesAreConsistent() {
        // Every category with its own Archive query must also carry a year limit (no unproven public-domain claim).
        Genres.filter { it.iaQuery != null }.forEach { g -> assertTrue("${g.label} needs iaMaxYear", g.iaMaxYear != null) }
        assertEquals(setOf(SourceId.InternetArchive), oldHindi.sources)
        assertEquals(Genres.size, Genres.distinctBy { it.label }.size)
    }
}
