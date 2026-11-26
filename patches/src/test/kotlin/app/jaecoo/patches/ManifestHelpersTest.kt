package app.jaecoo.patches

import app.jaecoo.patches.chatgpt.clampMinSdk
import app.jaecoo.patches.vietmap.ensureQueriesPackage
import app.morphe.patcher.patch.PatchException
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ManifestHelpersTest {

    private fun parseXml(xml: String): Document =
        DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(InputSource(StringReader(xml)))

    @Test
    fun ensureQueriesPackageCreatesQueriesAndIsIdempotent() {
        val doc = parseXml("""<manifest package="vn.vietmap.live"><application/></manifest>""")
        ensureQueriesPackage(doc, "com.example.jaecooapp")
        ensureQueriesPackage(doc, "com.example.jaecooapp")

        val queries = doc.getElementsByTagName("queries")
        assertEquals(1, queries.length)
        val packages = doc.getElementsByTagName("package")
        assertEquals(1, packages.length)
        assertEquals("com.example.jaecooapp", (packages.item(0) as Element).getAttribute("android:name"))
    }

    @Test
    fun ensureQueriesPackagePreservesExistingEntries() {
        val doc = parseXml(
            """<manifest package="vn.vietmap.live">
                <queries><package android:name="com.other.app"/></queries>
            </manifest>""",
        )
        ensureQueriesPackage(doc, "com.example.jaecooapp")

        val packages = doc.getElementsByTagName("package")
        assertEquals(2, packages.length)
        val names = (0 until packages.length).map { (packages.item(it) as Element).getAttribute("android:name") }
        assertEquals(listOf("com.other.app", "com.example.jaecooapp"), names)
    }

    @Test
    fun clampMinSdkLowersHigherValueAndPreservesLowerValue() {
        val high = parseXml("""<manifest><uses-sdk android:minSdkVersion="32"/></manifest>""")
        clampMinSdk(high, 30)
        assertEquals("30", (high.getElementsByTagName("uses-sdk").item(0) as Element).getAttribute("android:minSdkVersion"))

        val low = parseXml("""<manifest><uses-sdk android:minSdkVersion="28"/></manifest>""")
        clampMinSdk(low, 30)
        assertEquals("28", (low.getElementsByTagName("uses-sdk").item(0) as Element).getAttribute("android:minSdkVersion"))
    }

    @Test
    fun clampMinSdkFailsWhenUsesSdkMissing() {
        val missing = parseXml("""<manifest><application/></manifest>""")
        assertFailsWith<PatchException> {
            clampMinSdk(missing, 30)
        }
    }
}
