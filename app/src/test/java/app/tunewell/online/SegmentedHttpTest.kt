package app.tunewell.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The planning and resume arithmetic of the segmented downloader (no sockets). */
class SegmentedHttpTest {
    private val mb = 1024L * 1024

    @Test fun smallFilesUseOneConnection() {
        assertEquals(listOf(0L until 2 * mb), SegmentedHttp.planSegments(2 * mb, ranges = true, maxConnections = 3))
    }

    @Test fun bigFilesSplitIntoContiguousSegments() {
        val total = 10 * mb + 7
        val segs = SegmentedHttp.planSegments(total, ranges = true, maxConnections = 3)
        assertEquals(3, segs.size)
        assertEquals(0L, segs.first().first)
        assertEquals(total - 1, segs.last().last)
        for (i in 1 until segs.size) assertEquals("segment $i starts where ${i - 1} ended", segs[i - 1].last + 1, segs[i].first)
        assertEquals(total, segs.sumOf { it.last - it.first + 1 })
    }

    @Test fun noRangesOrOneConnectionMeansOneSegment() {
        assertEquals(listOf(0L until 10 * mb), SegmentedHttp.planSegments(10 * mb, ranges = false, maxConnections = 3))
        assertEquals(listOf(0L until 10 * mb), SegmentedHttp.planSegments(10 * mb, ranges = true, maxConnections = 1))
    }

    @Test fun unknownLengthIsOpenEnded() {
        val segs = SegmentedHttp.planSegments(-1, ranges = false, maxConnections = 3)
        assertEquals(1, segs.size)
        assertEquals(Long.MAX_VALUE - 1, segs[0].last)
        assertEquals("bytes=0-", SegmentedHttp.rangeHeader(segs[0], 0))
        assertEquals("bytes=4096-", SegmentedHttp.rangeHeader(segs[0], 4096))
    }

    @Test fun rangeHeaderResumesInsideTheSegment() {
        assertEquals("bytes=1000-1999", SegmentedHttp.rangeHeader(1000L..1999L, 0))
        assertEquals("bytes=1500-1999", SegmentedHttp.rangeHeader(1000L..1999L, 500))
    }

    @Test fun contentRangeTotal() {
        assertEquals(12345L, SegmentedHttp.totalFromContentRange("bytes 0-0/12345"))
        assertEquals(-1L, SegmentedHttp.totalFromContentRange("bytes 0-0/*"))
        assertEquals(-1L, SegmentedHttp.totalFromContentRange(null))
        assertEquals(-1L, SegmentedHttp.totalFromContentRange("garbage"))
    }

    private val url = "https://archive.org/download/x/y.mp3"
    private val total = 9 * mb
    private val segs = SegmentedHttp.planSegments(total, true, 3)

    @Test fun resumeReusesMatchingMeta() {
        val saved = SegmentedHttp.SavedMeta(url, total, listOf(100, 200, 300))
        assertEquals(listOf(100L, 200L, 300L), SegmentedHttp.resumeOffsets(saved, url, total, ranges = true, partExists = true, segments = segs))
    }

    @Test fun resumeIsRefusedWhenAnythingChanged() {
        val saved = SegmentedHttp.SavedMeta(url, total, listOf(100, 200, 300))
        assertNull("no meta", SegmentedHttp.resumeOffsets(null, url, total, true, true, segs))
        assertNull("other url", SegmentedHttp.resumeOffsets(saved, "$url?x", total, true, true, segs))
        assertNull("other length", SegmentedHttp.resumeOffsets(saved, url, total + 1, true, true, segs))
        assertNull("server stopped honouring ranges", SegmentedHttp.resumeOffsets(saved, url, total, false, true, segs))
        assertNull("part file gone", SegmentedHttp.resumeOffsets(saved, url, total, true, false, segs))
        assertNull("different segment count", SegmentedHttp.resumeOffsets(saved, url, total, true, true, segs.take(1)))
    }

    @Test fun resumeOffsetsAreClampedToTheirSegment() {
        val saved = SegmentedHttp.SavedMeta(url, total, listOf(-5, 3 * mb + 99, 3 * mb))
        val seg = segs[1].last - segs[1].first + 1
        assertEquals(listOf(0L, seg, 3 * mb), SegmentedHttp.resumeOffsets(saved, url, total, true, true, segs))
    }

    @Test fun wikimediaGetsOneConnectionOthersThree() {
        assertEquals(1, SegmentedHttp.connectionsFor("https://upload.wikimedia.org/wikipedia/commons/a/b.ogg"))
        assertEquals(1, SegmentedHttp.connectionsFor("https://en.wikipedia.org/x.ogg"))
        assertEquals(3, SegmentedHttp.connectionsFor("https://archive.org/download/x/y.mp3"))
        assertEquals(3, SegmentedHttp.connectionsFor("not a url"))
    }
}
