package app.jaecoo.patches.vietmap

import app.morphe.patcher.patch.PatchException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VietmapAlertFilterPatchTest {

    /** The 75 instructions at 0x1f5c2a8 of Vietmap 3.5.0's libapp.so, outside calls included. */
    private val filter350 = (
        "a9bf79fd aa0f03fd d10021ef f9401f50 eb1001ff 540000e9 f9400bb0 f90001f0 94000006 aa1d03ef a8c179fd d65f03c0 " +
            "$OUT 17fffff9 a9bf79fd aa0f03fd d10021ef f9401f50 eb1001ff 540001a9 f9400bb0 f90001f0 94000025 372000a0 " +
            "f9400bb0 f90001f0 94000008 14000002 9100c2c0 aa1d03ef a8c179fd d65f03c0 $OUT 17fffff3 a9bf79fd aa0f03fd " +
            "d10061ef f9401f50 eb1001ff 54000249 f9400bb0 f90001f0 $OUT aa0003e2 f9400ba0 f8423003 937f7860 eb80047f " +
            "54000060 $OUT f8007003 a90089e0 f90001f6 $OUT aa1d03ef a8c179fd d65f03c0 $OUT 17ffffee a9bf79fd aa0f03fd " +
            "d10021ef f9401f50 eb1001ff 54000129 f9400bb0 f90001f0 $OUT f90001e0 $OUT aa1d03ef a8c179fd d65f03c0 $OUT 17fffff7"
        ).split(' ').map { it.toLong(16).toInt() }

    private fun bytes(words: List<Int>) = ByteArray(words.size * 4) { (words[it / 4] ushr (8 * (it % 4))).toByte() }

    private fun library(vararg blocks: List<Int>) = bytes(listOf(NOP, NOP, NOP) + blocks.toList().flatten() + NOP)

    @Test
    fun `only the closure's call becomes true`() {
        val lib = library(filter350)
        val expected = library(filter350.toMutableList().also { it[8] = 0x910082C0.toInt() })
        assertEquals(listOf(12), findAlertFilters(lib))
        assertTrue(disableAlertFilter(lib))
        assertContentEquals(expected, lib)
    }

    @Test
    fun `a library without the filter is left alone`() {
        val changed = filter350.toMutableList().also { it[22] = 0x94000026.toInt() }
        for (lib in listOf(library(), library(changed), ByteArray(0))) {
            val before = lib.copyOf()
            assertFalse(disableAlertFilter(lib))
            assertContentEquals(before, lib)
        }
    }

    @Test
    fun `an ambiguous match is refused`() {
        assertFailsWith<PatchException> { disableAlertFilter(library(filter350, filter350)) }
    }

    @Test
    fun `versions from 3_5_0 on must have the filter`() {
        for (old in listOf("3.4.4", "3.4.5", "2.9")) assertFalse(filtersAlerts(old), old)
        for (new in listOf("3.5.0", "3.5", "3.10.1", "4.0.0", "beta")) assertTrue(filtersAlerts(new), new)
    }

    private companion object {
        const val NOP = 0xD503201F.toInt()
        const val OUT = "944d8efd"
    }
}
