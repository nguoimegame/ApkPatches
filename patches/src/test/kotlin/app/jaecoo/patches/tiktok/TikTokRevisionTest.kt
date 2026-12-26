package app.jaecoo.patches.tiktok

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TikTokRevisionTest {

    @Test
    fun bundledRevisionIsPositive() {
        assertTrue(TIKTOK_REVISION > 0)
    }

    @Test
    fun versionNameGetsTheRevisionAsAFourthPart() {
        assertEquals("40.4.25.1", tikTokVersionName("40.4.25", 1))
    }
}
