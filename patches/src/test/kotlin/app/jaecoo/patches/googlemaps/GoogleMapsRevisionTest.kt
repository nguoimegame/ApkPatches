package app.jaecoo.patches.googlemaps

import app.morphe.patcher.patch.PatchException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Document
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

class GoogleMapsRevisionTest {
    private fun manifest(versionName: String?): Document {
        val attribute = versionName?.let { """android:versionName="$it"""" } ?: ""
        val xml = """<manifest xmlns:android="http://schemas.android.com/apk/res/android" $attribute/>"""
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(InputSource(StringReader(xml)))
    }

    @Test
    fun `bundled revision is positive`() {
        assertTrue(GOOGLE_MAPS_REVISION > 0)
    }

    @Test
    fun `appends the revision to versionName so jstore sees a new build`() {
        val doc = manifest("26.49.00.1032234246")

        appendGoogleMapsRevision(doc, 2)

        assertEquals("26.49.00.1032234246.2", doc.documentElement.getAttribute("android:versionName"))
    }

    @Test
    fun `fails when versionName is missing or a resource reference`() {
        assertThrows(PatchException::class.java) { appendGoogleMapsRevision(manifest(null), 1) }
        assertThrows(PatchException::class.java) { appendGoogleMapsRevision(manifest("@string/v"), 1) }
    }
}
