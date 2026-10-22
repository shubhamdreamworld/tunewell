package app.tunewell

import org.junit.Assert.assertEquals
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
}
