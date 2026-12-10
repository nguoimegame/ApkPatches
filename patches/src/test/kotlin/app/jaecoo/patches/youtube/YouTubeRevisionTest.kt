package app.jaecoo.patches.youtube

import app.morphe.patcher.patch.PatchException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class YouTubeRevisionTest {

    @Test
    fun bundledRevisionIsPositive() {
        assertTrue(YOUTUBE_REVISION > 0)
    }

    @Test
    fun revisionParsesTrimmedNumbers() {
        assertEquals(3, parseYouTubeRevision(" 3\n"))
        assertFailsWith<PatchException> { parseYouTubeRevision("0") }
        assertFailsWith<PatchException> { parseYouTubeRevision("r2") }
    }

    @Test
    fun versionNameGetsTheRevisionAsAFourthPart() {
        assertEquals("21.35.448.2", youTubeVersionName("21.35.448", 2))
        assertFailsWith<PatchException> { youTubeVersionName("@string/version", 2) }
        assertFailsWith<PatchException> { youTubeVersionName("", 2) }
    }
}
