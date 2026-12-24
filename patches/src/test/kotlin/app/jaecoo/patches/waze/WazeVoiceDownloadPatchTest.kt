package app.jaecoo.patches.waze

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WazeVoiceDownloadPatchTest {

    private val uri = "Landroid/net/Uri;"

    private fun method(parameters: List<String>, callee: String, returnType: String = "Ljava/lang/Object;"): Method {
        val ref = ImmutableMethodReference("Landroid/app/DownloadManager;", callee, emptyList(), "J")
        val call = ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 0, 0, 0, 0, 0, ref)
        return ImmutableMethod(
            "Lx/Y;", "a", parameters.map { ImmutableMethodParameter(it, null, null) }, returnType,
            AccessFlags.PUBLIC.value, null, null, ImmutableMethodImplementation(8, listOf(call), null, null),
        )
    }

    @Test
    fun matchesTheSuspendingDownload() {
        assertTrue(isDownloadManagerDownload(method(listOf(uri, uri, "Lg/d/e;"), "enqueue")))
    }

    @Test
    fun ignoresOtherMethods() {
        assertFalse(isDownloadManagerDownload(method(listOf(uri, uri, "Lg/d/e;"), "query")))
        assertFalse(isDownloadManagerDownload(method(listOf(uri, "Lg/d/e;"), "enqueue")))
        assertFalse(isDownloadManagerDownload(method(listOf(uri, uri, "Lg/d/e;"), "enqueue", "V")))
    }
}
