package app.jaecoo.patches.googlemaps

import app.morphe.patcher.patch.PatchException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

class GoogleMapsPatchesTest {
    private fun parse(xml: String): Document =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(InputSource(StringReader(xml)))

    @Test
    fun `removes sharedUserId and disables gwpAsanMode`() {
        val doc = parse(
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="com.google.android.apps.maps"
                android:sharedUserId="com.google.android.apps.maps"
                android:sharedUserMaxSdkVersion="32">
                <application android:gwpAsanMode="always" android:label="Maps" />
            </manifest>
            """.trimIndent(),
        )

        patchGoogleMapsManifest(doc)

        assertFalse(doc.documentElement.hasAttribute("android:sharedUserId"))
        assertFalse(doc.documentElement.hasAttribute("android:sharedUserMaxSdkVersion"))
        val app = doc.documentElement.getElementsByTagName("application").item(0) as Element
        assertEquals("never", app.getAttribute("android:gwpAsanMode"))
        assertEquals("Maps", app.getAttribute("android:label"))
    }

    @Test
    fun `sets gwpAsanMode never when attribute was absent`() {
        val doc = parse(
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="com.google.android.apps.maps">
                <application android:label="Maps" />
            </manifest>
            """.trimIndent(),
        )

        patchGoogleMapsManifest(doc)

        val app = doc.documentElement.getElementsByTagName("application").item(0) as Element
        assertEquals("never", app.getAttribute("android:gwpAsanMode"))
    }

    @Test
    fun `moves components pinned to the stock package process into the main process`() {
        val doc = parse(
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="app.morphe.android.apps.maps">
                <application>
                    <service android:name="Car" android:process="com.google.android.apps.maps" />
                    <service android:name="Learning" android:process=":learning_bg" />
                </application>
            </manifest>
            """.trimIndent(),
        )

        patchGoogleMapsManifest(doc)

        val services = doc.documentElement.getElementsByTagName("service")
        assertFalse((services.item(0) as Element).hasAttribute("android:process"))
        assertEquals(":learning_bg", (services.item(1) as Element).getAttribute("android:process"))
    }

    @Test
    fun `throws when manifest has no application element`() {
        val doc = parse("""<manifest package="com.google.android.apps.maps" />""")
        assertThrows(PatchException::class.java) { patchGoogleMapsManifest(doc) }
    }
}
