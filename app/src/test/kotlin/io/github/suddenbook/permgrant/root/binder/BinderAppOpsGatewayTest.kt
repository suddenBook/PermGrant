package io.github.suddenbook.permgrant.root.binder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the batch reads of stored AppOps modes: what IAppOpsService returns is flattened to op code and mode,
 * and a read the platform cannot serve is reported as unavailable instead of as "nothing stored". Also verifies which
 * numbers pass for ops of HyperOS.
 */
class BinderAppOpsGatewayTest {
    @Suppress("unused")
    private class SyntheticOpEntry(private val op: Int, private val mode: Int) {
        fun getOp(): Int = op
        fun getMode(): Int = mode
    }

    @Suppress("unused")
    private class SyntheticPackageOps(private val entries: List<SyntheticOpEntry>) {
        fun getOps(): List<SyntheticOpEntry> = entries
    }

    @Suppress("unused")
    private open class SyntheticAppOpsService {
        fun checkOperation(code: Int, uid: Int, packageName: String): Int = 0
        fun setMode(code: Int, uid: Int, packageName: String, mode: Int) = Unit
        fun setUidMode(code: Int, uid: Int, mode: Int) = Unit
    }

    @Suppress("unused")
    private class SyntheticBatchAppOpsService : SyntheticAppOpsService() {
        val requests = ArrayList<String>()
        var uidOps: List<SyntheticPackageOps>? = null
        var packageOps: List<SyntheticPackageOps>? = null
        var failing = false

        fun getUidOps(uid: Int, ops: IntArray?): List<SyntheticPackageOps>? {
            requests.add("uid:$uid:${ops?.joinToString(",")}")
            if (failing) throw SecurityException("not for this caller")
            return uidOps
        }

        fun getOpsForPackage(uid: Int, packageName: String, ops: IntArray?): List<SyntheticPackageOps>? {
            requests.add("package:$uid:$packageName:${ops?.joinToString(",")}")
            if (failing) throw SecurityException("not for this caller")
            return packageOps
        }
    }

    /** The bounds as the framework of HyperOS 2 on Android 15 states them. */
    @Suppress("unused")
    private class AppOpsManagerOfHyperOs2 {
        companion object {
            @JvmField
            val MIUI_OP_START: Int = 10_000

            @JvmField
            val MIUI_OP_END: Int = 10_053
        }
    }

    @Test
    fun takesOnlyNumbersBetweenTheBoundsOfTheRunningBuildForOpsOfHyperOs() {
        val opCodes = readVendorOpCodes(AppOpsManagerOfHyperOs2::class.java)

        assertEquals(listOf(10_001, 10_052), listOf(opCodes.first, opCodes.last))
        // Without the bounds there is no telling, and asking the service for an op it does not have is an error.
        assertTrue(readVendorOpCodes(SyntheticOpEntry::class.java).isEmpty())
        assertFalse(BinderAppOpsGateway(SyntheticAppOpsService()).isVendorOp(10_008))
    }

    @Test
    fun flattensTheStoredModesOfAUidAndOfAPackage() {
        val service = SyntheticBatchAppOpsService()
        service.uidOps = listOf(SyntheticPackageOps(listOf(SyntheticOpEntry(63, 1), SyntheticOpEntry(92, 0))))
        service.packageOps = listOf(
            SyntheticPackageOps(listOf(SyntheticOpEntry(24, 0))),
            SyntheticPackageOps(listOf(SyntheticOpEntry(70, 2))),
        )
        val gateway = BinderAppOpsGateway(service)

        assertEquals(mapOf(63 to 1, 92 to 0), gateway.getUidOpModes(10_123, intArrayOf(63, 92)))
        assertEquals(mapOf(24 to 0, 70 to 2), gateway.getPackageOpModes(10_123, "com.example.app", intArrayOf(24, 70)))
        assertEquals(listOf("uid:10123:63,92", "package:10123:com.example.app:24,70"), service.requests)
    }

    @Test
    fun readsAnAbsentResultAsNothingStored() {
        val service = SyntheticBatchAppOpsService()
        val gateway = BinderAppOpsGateway(service)

        assertEquals(emptyMap<Int, Int>(), gateway.getUidOpModes(10_123, intArrayOf(63)))
        assertEquals(emptyMap<Int, Int>(), gateway.getPackageOpModes(10_123, "com.example.app", intArrayOf(63)))

        service.uidOps = listOf(SyntheticPackageOps(emptyList()))
        assertEquals(emptyMap<Int, Int>(), gateway.getUidOpModes(10_123, intArrayOf(63)))
    }

    @Test
    fun reportsAFailedOrMissingBatchReadAsUnavailable() {
        val failing = BinderAppOpsGateway(SyntheticBatchAppOpsService().apply { failing = true })
        assertNull(failing.getUidOpModes(10_123, intArrayOf(63)))
        assertNull(failing.getPackageOpModes(10_123, "com.example.app", intArrayOf(63)))

        val withoutBatchReads = BinderAppOpsGateway(SyntheticAppOpsService())
        assertNull(withoutBatchReads.getUidOpModes(10_123, intArrayOf(63)))
        assertNull(withoutBatchReads.getPackageOpModes(10_123, "com.example.app", intArrayOf(63)))
    }
}
