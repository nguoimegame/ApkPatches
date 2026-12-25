package app.jaecoo.patches.vietmap

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_VIETMAP
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.rawResourcePatch
import java.util.logging.Logger

private val logger = Logger.getLogger("ApkPatches.Vietmap")

private const val LIBAPP = "lib/arm64-v8a/libapp.so"

/** First version whose Dart code filters the alerts before handing them to the floating window. */
private const val FIRST_FILTERED_VERSION = "3.5.0"

/** A `bl` to code outside the pattern: its target moves with every build. */
private const val CALL = "BL"

private const val BL_OPCODE_MASK = 0xFC000000.toInt()
private const val BL_OPCODE = 0x94000000.toInt()

/**
 * The filter in Vietmap 3.5.0's AOT code, four functions in a row: the `where` closure (alert) =>
 * shown(alert); shown = enabled(alert) && near(alert); near; enabled. Only calls that leave the
 * pattern are left open, calls inside it must match, which makes it unique in the 60 MB library.
 */
private val FILTER_PATTERN: List<String> = """
    a9bf79fd aa0f03fd d10021ef f9401f50 eb1001ff 540000e9 f9400bb0 f90001f0
    94000006 aa1d03ef a8c179fd d65f03c0 BL 17fffff9
    a9bf79fd aa0f03fd d10021ef f9401f50 eb1001ff 540001a9 f9400bb0 f90001f0
    94000025 372000a0 f9400bb0 f90001f0 94000008 14000002 9100c2c0
    aa1d03ef a8c179fd d65f03c0 BL 17fffff3
    a9bf79fd aa0f03fd d10061ef f9401f50 eb1001ff 54000249 f9400bb0 f90001f0
    BL aa0003e2 f9400ba0 f8423003 937f7860 eb80047f 54000060 BL f8007003
    a90089e0 f90001f6 BL aa1d03ef a8c179fd d65f03c0 BL 17ffffee
    a9bf79fd aa0f03fd d10021ef f9401f50 eb1001ff 54000129 f9400bb0 f90001f0
    BL f90001e0 BL aa1d03ef a8c179fd d65f03c0 BL 17fffff7
""".trim().split(Regex("\\s+"))

private val PATTERN_WORDS = IntArray(FILTER_PATTERN.size) {
    if (FILTER_PATTERN[it] == CALL) BL_OPCODE else FILTER_PATTERN[it].toLong(16).toInt()
}
private val PATTERN_MASKS = IntArray(FILTER_PATTERN.size) { if (FILTER_PATTERN[it] == CALL) BL_OPCODE_MASK else -1 }

/** The closure's `bl shown`. */
private const val CALL_INDEX = 8

/** `add x0, x22, #0x20`: Dart's `true` is 0x20 past null, which x22 always holds. */
private const val LOAD_TRUE = 0x910082C0.toInt()

private fun ByteArray.word(offset: Int): Int =
    (this[offset].toInt() and 0xFF) or
        ((this[offset + 1].toInt() and 0xFF) shl 8) or
        ((this[offset + 2].toInt() and 0xFF) shl 16) or
        ((this[offset + 3].toInt() and 0xFF) shl 24)

private fun ByteArray.putWord(offset: Int, value: Int) {
    for (i in 0 until 4) this[offset + i] = (value ushr (8 * i)).toByte()
}

/** File offsets of [FILTER_PATTERN] in [lib]; instructions are 4-byte aligned. */
internal fun findAlertFilters(lib: ByteArray): List<Int> =
    (0..lib.size - PATTERN_WORDS.size * 4 step 4).filter { start ->
        PATTERN_WORDS.indices.all { lib.word(start + it * 4) and PATTERN_MASKS[it] == PATTERN_WORDS[it] }
    }

/** Makes the filter keep every alert. Returns false, changing nothing, when [lib] has no such filter. */
internal fun disableAlertFilter(lib: ByteArray): Boolean {
    val matches = findAlertFilters(lib)
    if (matches.isEmpty()) return false
    if (matches.size > 1) throw PatchException("Vietmap alert filter matches ${matches.size} places in $LIBAPP")
    lib.putWord(matches.single() + CALL_INDEX * 4, LOAD_TRUE)
    return true
}

/** Whether [version] should have the filter; a version we cannot read counts as new. */
internal fun filtersAlerts(version: String): Boolean {
    fun parts(text: String) = text.split('.').map { it.toIntOrNull() }
    val actual = parts(version)
    if (null in actual) return true
    val first = parts(FIRST_FILTERED_VERSION)
    for (i in first.indices) {
        val difference = (actual.getOrNull(i) ?: 0) - (first[i] ?: 0)
        if (difference != 0) return difference > 0
    }
    return true
}

/**
 * Since 3.5.0 Vietmap drops alerts from `updateUpcommingAlerts` by its own per-type settings (switch,
 * "sound only", distance), so JaecooApp never saw them. This sends all of them again, as 3.4.4 did.
 * Vietmap's check of what the account may use comes before the filter and stays. See docs/vietmap.md.
 */
@Suppress("unused")
val vietmapAlertFilterPatch = rawResourcePatch(
    name = "Vietmap unfiltered alerts",
    description = "Send every alert to the floating window and JaecooApp, whatever Vietmap's per-type alert settings.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_VIETMAP)

    execute {
        val version = packageMetadata.versionName
        val file = get(LIBAPP)
        if (!file.exists()) {
            if (filtersAlerts(version)) throw PatchException("$LIBAPP is missing: only arm64 Vietmap $version is supported")
            return@execute
        }
        val lib = file.readBytes()
        if (disableAlertFilter(lib)) {
            file.writeBytes(lib)
            logger.info("Vietmap $version: alert filter disabled")
        } else if (filtersAlerts(version)) {
            throw PatchException("Vietmap $version: alert filter not found in $LIBAPP, update FILTER_PATTERN")
        } else {
            logger.info("Vietmap $version: no alert filter in this version")
        }
    }
}
