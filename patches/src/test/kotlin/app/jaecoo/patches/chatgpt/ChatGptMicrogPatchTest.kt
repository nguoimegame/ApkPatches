package app.jaecoo.patches.chatgpt

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction31c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatGptMicrogPatchTest {

    private fun parse(xml: String): Document =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(InputSource(StringReader(xml)))

    @Test
    fun bundledNamesCoverSignInAndSkipMetaData() {
        assertTrue(IDENTITY_SIGN_IN_ACTION in MICROG_NAMES)
        assertTrue("com.google.android.gms.auth.api.signin.service.START" in MICROG_NAMES)
        assertTrue("com.google.android.c2dm.intent.RECEIVE" in MICROG_NAMES)
        assertTrue("com.google.android.gms.chimera" in MICROG_NAMES)
        assertFalse("com.google.android.gms.version" in MICROG_NAMES, "meta-data names keep the Google spelling")
        assertFalse(GMS_PACKAGE in MICROG_NAMES, "the package is mapped on its own")
        assertTrue(MICROG_NAMES.all { it.startsWith("com.google.") }, "every name is a Google spelling")
    }

    @Test
    fun parseSkipsCommentsAndBlanks() {
        assertEquals(setOf("com.google.a", "com.google.b"), parseMicrogNames("# x\n\ncom.google.a\n  com.google.b  \n"))
    }

    @Test
    fun stringMapping() {
        assertEquals(MICROG_PACKAGE, microgString(GMS_PACKAGE))
        assertEquals(
            "app.revanced.android.gms.auth.api.identity.service.signin.START",
            microgString(IDENTITY_SIGN_IN_ACTION),
        )
        assertEquals("app.revanced.android.c2dm.permission.SEND", microgString("com.google.android.c2dm.permission.SEND"))
        assertEquals(
            "content://app.revanced.android.gms.chimera/api/x",
            microgString("content://com.google.android.gms.chimera/api/x"),
        )
        assertNull(microgString("com.google.android.gms.version"))
        assertNull(microgString("com.google.android.gms.common.internal.IGmsServiceBroker"))
        assertNull(microgString("com.google.android.gms.signin.internal.serverClientId"))
        assertNull(microgString("content://com.openai.chatgpt.provider/x"))
        assertNull(microgString("com.google.android.gms.vision.dynamite"))
    }

    @Test
    fun constStringRewriteKeepsRegisterAndWidth() {
        val narrow = ImmutableInstruction21c(Opcode.CONST_STRING, 7, ImmutableStringReference(GMS_PACKAGE))
        assertEquals("const-string v7, \"app.revanced.android.gms\"", microgConstString(narrow))
        val jumbo = ImmutableInstruction31c(Opcode.CONST_STRING_JUMBO, 200, ImmutableStringReference(IDENTITY_SIGN_IN_ACTION))
        assertEquals(
            "const-string/jumbo v200, \"app.revanced.android.gms.auth.api.identity.service.signin.START\"",
            microgConstString(jumbo),
        )
        val other = ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("hello"))
        assertNull(microgConstString(other))
    }

    @Test
    fun manifestPointsAtMicrogAndSpoofsSignature() {
        val doc = parse(
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.openai.chatgpt">
                <queries><package android:name="com.google.android.gms"/></queries>
                <uses-permission android:name="com.google.android.c2dm.permission.RECEIVE"/>
                <uses-permission android:name="com.google.android.gms.permission.AD_ID"/>
                <application>
                    <meta-data android:name="com.google.android.gms.version" android:value="1"/>
                    <receiver android:name="com.google.firebase.iid.FirebaseInstanceIdReceiver"
                        android:permission="com.google.android.c2dm.permission.SEND">
                        <intent-filter><action android:name="com.google.android.c2dm.intent.RECEIVE"/></intent-filter>
                    </receiver>
                </application>
            </manifest>
            """.trimIndent(),
        )

        patchChatGptManifestForMicrog(doc)
        patchChatGptManifestForMicrog(doc) // idempotent

        val names = (0 until doc.getElementsByTagName("*").length)
            .map { doc.getElementsByTagName("*").item(it) as Element }
        fun attr(tag: String, a: String = "android:name") =
            names.filter { it.tagName == tag }.map { it.getAttribute(a) }

        assertEquals(listOf("com.google.android.gms", MICROG_PACKAGE), attr("package"))
        assertEquals(
            listOf("app.revanced.android.c2dm.permission.RECEIVE", "com.google.android.gms.permission.AD_ID"),
            attr("uses-permission"),
        )
        assertEquals(listOf("app.revanced.android.c2dm.permission.SEND"), attr("receiver", "android:permission"))
        assertEquals(listOf("com.google.firebase.iid.FirebaseInstanceIdReceiver"), attr("receiver"))
        assertEquals(listOf("app.revanced.android.c2dm.intent.RECEIVE"), attr("action"))

        val meta = names.filter { it.tagName == "meta-data" }.associate {
            it.getAttribute("android:name") to it.getAttribute("android:value")
        }
        assertEquals(4, names.count { it.tagName == "meta-data" })
        assertEquals("1", meta["com.google.android.gms.version"])
        assertEquals("com.openai.chatgpt", meta["app.revanced.android.gms.SPOOFED_PACKAGE_NAME"])
        assertEquals(CHATGPT_SIGNATURE_SHA1, meta["app.revanced.android.gms.SPOOFED_PACKAGE_SIGNATURE"])
        assertEquals(MICROG_PACKAGE, meta["app.revanced.MICROG_PACKAGE_NAME"])
    }

    @Test
    fun signatureIsLowercaseSha1Hex() {
        assertTrue(Regex("[0-9a-f]{40}").matches(CHATGPT_SIGNATURE_SHA1))
    }
}
