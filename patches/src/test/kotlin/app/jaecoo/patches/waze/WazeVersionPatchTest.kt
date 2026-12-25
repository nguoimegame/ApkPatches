package app.jaecoo.patches.waze

import app.morphe.patcher.patch.PatchException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

class WazeVersionPatchTest {
    @Test
    fun `reads the WazeMod version as two parts`() {
        assertEquals("17.3", wazeModVersion("V17.3 Build b1867be\n"))
        assertEquals("18.0", wazeModVersion("V18 Build 2be5156 Android\n"))
        assertEquals("18.10", wazeModVersion("V18.10"))
    }

    @Test
    fun `fails on a version it cannot order`() {
        for (text in listOf("", "Build 2be5156", "V18.1.2 Build x", "V18beta")) {
            assertThrows(PatchException::class.java) { wazeModVersion(text) }
        }
    }

    @Test
    fun `appends mod version and revision to versionName`() {
        assertTrue(WAZE_REVISION > 0)
        val xml = """<manifest xmlns:android="http://schemas.android.com/apk/res/android" android:versionName="5.27.90.900"/>"""
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(InputSource(StringReader(xml)))

        appendWazeVersion(doc, "18.0", 3)

        assertEquals("5.27.90.900.18.0.3", doc.documentElement.getAttribute("android:versionName"))
    }
}
