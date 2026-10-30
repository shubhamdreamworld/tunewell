package app.tunewell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NamesTest {
    @Test fun cleansSourceTagsAndSpaces() {
        assertEquals("Daler Mehndi", Names.cleanArtist(" Daler Mehndi"))
        assertEquals("Shurti Pathak & Naresh Kamath", Names.cleanArtist("[Ds] Shurti Pathak & Naresh Kamath"))
        assertEquals(Names.UNKNOWN_ARTIST, Names.cleanArtist("[unknown]"))
        assertEquals(Names.UNKNOWN_ARTIST, Names.cleanArtist("<unknown>"))
    }

    @Test fun splitsSingers() {
        assertEquals(listOf("Shurti Pathak", "Naresh Kamath"), Names.splitArtists("Shurti Pathak & Naresh Kamath"))
        assertEquals(listOf("Soham Chakraborty", "Shreya Ghoshal"), Names.splitArtists(Names.cleanArtist("[Rp] Soham Chakraborty, Shreya Ghoshal")))
        assertEquals(listOf("Arijit Singh", "Neha Kakkar"), Names.splitArtists("Arijit Singh feat. Neha Kakkar"))
        assertEquals(listOf("A.R. Rahman"), Names.splitArtists("A.R. Rahman"))
        assertEquals(Names.key("Kishore Kumar"), Names.key("kishore  kumar"))
    }

    @Test fun sortsLettersFirstIgnoringSymbols() {
        val names = listOf("13B", " Daler Mehndi", "[Ds] Shurti Pathak", "A.R. Rahman", "aadesh Shrivastava", "Zubeen Garg")
        val sorted = names.sortedWith(Names.comparator { it })
        assertEquals(listOf("A.R. Rahman", "aadesh Shrivastava", " Daler Mehndi", "[Ds] Shurti Pathak", "Zubeen Garg", "13B"), sorted)
    }

    @Test fun unknownSpellingsBecomeOneUnknownArtist() {
        for (raw in listOf(null, "", "   ", "unknown", "Unknown Artist", "various", "N/A", "-", "<unknown>", "[unknown]"))
            assertEquals("'$raw'", Names.UNKNOWN_ARTIST, Names.cleanArtist(raw))
        assertEquals(listOf(Names.UNKNOWN_ARTIST), Names.splitArtists(Names.UNKNOWN_ARTIST))
    }

    @Test fun trailingPunctuationIsTrimmedButInnerDotsKept() {
        assertEquals("A.R. Rahman", Names.cleanArtist("A.R. Rahman, "))
        assertEquals("Mohd. Rafi", Names.cleanArtist("-Mohd. Rafi-"))
        assertEquals("S.P. Balasubrahmanyam", Names.cleanArtist("S.P.   Balasubrahmanyam"))
    }

    @Test fun everySeparatorSplits() {
        assertEquals(listOf("Lata", "Rafi"), Names.splitArtists("Lata / Rafi"))
        assertEquals(listOf("Lata", "Rafi"), Names.splitArtists("Lata; Rafi"))
        assertEquals(listOf("Lata", "Rafi"), Names.splitArtists("Lata + Rafi"))
        assertEquals(listOf("Lata", "Rafi"), Names.splitArtists("Lata ft Rafi"))
        assertEquals(listOf("Lata", "Rafi"), Names.splitArtists("Lata featuring Rafi"))
        assertEquals(listOf("Lata", "Rafi"), Names.splitArtists("Lata x Rafi"))
        assertEquals(listOf("Lata", "Rafi"), Names.splitArtists("Lata AND Rafi"))
        assertEquals(listOf("Lata", "Rafi"), Names.splitArtists("Lata vs. Rafi"))
        assertEquals(listOf("Lata", "Rafi"), Names.splitArtists("Lata with Rafi"))
    }

    @Test fun splitDropsDuplicatesAndUnknownParts() {
        assertEquals(listOf("Lata Mangeshkar"), Names.splitArtists("Lata Mangeshkar & lata mangeshkar"))
        assertEquals(listOf("Kishore Kumar"), Names.splitArtists("Kishore Kumar, unknown"))
        // Nothing usable after splitting: the original is kept rather than returning nothing.
        assertEquals(listOf("X & Y"), Names.splitArtists("X & Y"))
    }

    @Test fun keyIgnoresCaseAccentsDotsAndSpaces() {
        assertEquals(Names.key("A.R. Rahman"), Names.key("ar rahman"))
        assertEquals(Names.key("Béla Fleck"), Names.key("bela fleck"))
        assertEquals(Names.key("Shreya-Ghoshal"), Names.key("shreya ghoshal"))
        assertNotEquals(Names.key("Lata"), Names.key("Asha"))
        assertEquals("", Names.key("..."))
    }

    @Test fun hindiNamesSortAfterLatinLettersButBeforeDigits() {
        val names = listOf("13B", "लता मंगेशकर", "Asha Bhosle", "किशोर कुमार")
        val sorted = names.sortedWith(Names.comparator { it })
        assertEquals("13B", sorted.last())
        assertEquals("Asha Bhosle", sorted.first { it[0].isLetter() && it[0].code < 128 })
        // Devanagari sorts by the collator: किशोर (ki) before लता (la).
        assertTrue(sorted.indexOf("किशोर कुमार") < sorted.indexOf("लता मंगेशकर"))
    }

    @Test fun comparatorIsStableForEqualKeys() {
        val a = "The Beatles"; val b = "Beatles"
        assertEquals(0, Names.comparator<String> { it }.compare(a, b))
    }
}
