package app.jaecoo.patches.chatgpt

import app.jaecoo.patches.vietmap.ensureQueriesPackage
import app.morphe.patcher.patch.PatchException
import org.w3c.dom.Document
import org.w3c.dom.Element

/** Google Play services package as ChatGPT's Play services libraries spell it. */
internal const val GMS_PACKAGE = "com.google.android.gms"

/** microG RE, the GmsCore build the JaecooServer store distributes (same as for Google Maps). */
internal const val MICROG_PACKAGE = "app.revanced.android.gms"

private const val GOOGLE_PREFIX = "com.google."
private const val MICROG_PREFIX = "app.revanced."

/**
 * SHA-1 of the certificate ChatGPT is signed with on Google Play (`CN=Android, O=Google Inc.`,
 * the Play App Signing key; SHA-256 `b24f4bfb…40473c`), read with `apksigner verify --print-certs`
 * from the APKPure base APK of 1.2026.307. Google only issues ID tokens for OpenAI's OAuth client
 * to this certificate, and the patched app is re-signed, so microG RE reports this one instead.
 */
internal const val CHATGPT_SIGNATURE_SHA1 = "51a2f260766c9c1a83b7dd5b4572040ac23e4aea"

/** Meta-data names microG RE 7.4.0 reads (`org.microg.gms.common.PackageSpoofUtils`). */
internal const val SPOOFED_PACKAGE_NAME_KEY = "$MICROG_PACKAGE.SPOOFED_PACKAGE_NAME"
internal const val SPOOFED_PACKAGE_SIGNATURE_KEY = "$MICROG_PACKAGE.SPOOFED_PACKAGE_SIGNATURE"
internal const val MICROG_PACKAGE_NAME_KEY = "${MICROG_PREFIX}MICROG_PACKAGE_NAME"

internal const val MICROG_NAMES_RESOURCE = "app/jaecoo/patches/chatgpt/microg-names.txt"

private object MicrogNamesResource

/** The Google spellings of every action, permission and authority microG RE serves (resource file). */
internal val MICROG_NAMES: Set<String> by lazy {
    val text = MicrogNamesResource::class.java.classLoader.getResourceAsStream(MICROG_NAMES_RESOURCE)
        ?.use { it.readBytes().toString(Charsets.UTF_8) }
        ?: throw PatchException("Missing bundled $MICROG_NAMES_RESOURCE")
    parseMicrogNames(text)
}

internal fun parseMicrogNames(text: String): Set<String> =
    text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .toSet()

/**
 * The microG RE spelling of [value], or null to leave it alone: the GMS package itself, any
 * action / permission / authority in [names], and `content://` URIs on such an authority.
 * Everything else (bundle keys, AIDL descriptors, dynamite module names, `com.google.android.gms.version`)
 * keeps its Google spelling, because microG RE uses the same ones.
 */
internal fun microgString(value: String, names: Set<String> = MICROG_NAMES): String? {
    if (value == GMS_PACKAGE) return MICROG_PACKAGE
    if (value in names) return MICROG_PREFIX + value.removePrefix(GOOGLE_PREFIX)
    if (value.startsWith("content://")) {
        val rest = value.removePrefix("content://")
        val authority = rest.substringBefore('/')
        if (authority in names) {
            return "content://" + MICROG_PREFIX + authority.removePrefix(GOOGLE_PREFIX) +
                rest.removePrefix(authority)
        }
    }
    return null
}

private val REWRITTEN_ATTRIBUTES = listOf("android:name", "android:permission")

/**
 * Points ChatGPT's manifest at microG RE: Firebase Cloud Messaging's c2dm action and permissions
 * use microG RE's spelling, `<queries>` lists microG RE (Android 11 package visibility), and
 * `<application>` carries the meta-data microG RE reads to report ChatGPT's Play certificate.
 * Running it twice changes nothing more.
 */
internal fun patchChatGptManifestForMicrog(manifest: Document, names: Set<String> = MICROG_NAMES) {
    val root = manifest.documentElement
    val packageName = root.getAttribute("package").ifEmpty {
        throw PatchException("No package in the decoded manifest")
    }

    val all = root.getElementsByTagName("*")
    for (i in 0 until all.length) {
        val element = all.item(i) as Element
        for (attribute in REWRITTEN_ATTRIBUTES) {
            val value = element.getAttribute(attribute)
            if (value.startsWith("com.google.android.c2dm.") && value in names) {
                element.setAttribute(attribute, MICROG_PREFIX + value.removePrefix(GOOGLE_PREFIX))
            }
        }
    }

    ensureQueriesPackage(manifest, MICROG_PACKAGE)

    val application = root.getElementsByTagName("application").item(0) as? Element
        ?: throw PatchException("No <application> in the decoded manifest")
    setMetaData(manifest, application, SPOOFED_PACKAGE_NAME_KEY, packageName)
    setMetaData(manifest, application, SPOOFED_PACKAGE_SIGNATURE_KEY, CHATGPT_SIGNATURE_SHA1)
    setMetaData(manifest, application, MICROG_PACKAGE_NAME_KEY, MICROG_PACKAGE)
}

private fun setMetaData(manifest: Document, application: Element, name: String, value: String) {
    val children = application.childNodes
    for (i in 0 until children.length) {
        val node = children.item(i) as? Element ?: continue
        if (node.tagName == "meta-data" && node.getAttribute("android:name") == name) {
            node.setAttribute("android:value", value)
            return
        }
    }
    application.appendChild(
        manifest.createElement("meta-data").apply {
            setAttribute("android:name", name)
            setAttribute("android:value", value)
        },
    )
}
