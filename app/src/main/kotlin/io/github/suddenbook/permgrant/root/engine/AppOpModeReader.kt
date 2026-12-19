package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway

/**
 * Answers "what is the mode of this op for this app" for one run. On a settled device almost every answer is
 * ALLOWED, and one batch read per uid plus one per package can show that without a round trip for each op.
 *
 * A snapshot only ever stands in for an ALLOWED answer; every other mode is asked from the platform op by op. A
 * wrong snapshot can therefore leave a grant out, but it can never cause a write. For the first packages of each
 * user both answers are fetched and compared, and the first disagreement switches the snapshots off for the rest
 * of the run. A uid whose modes the run has written is asked op by op from then on.
 */
class AppOpModeReader(
    private val appOpsGateway: AppOpsGateway,
    catalog: List<AppOpDescriptor> = emptyList(),
    snapshotSwitchOps: Set<Int> = emptySet(),
    private val canaryPackagesPerUser: Int = CANARY_PACKAGES_PER_USER,
) {
    private val descriptorsByCode: Map<Int, AppOpDescriptor> = catalog.associateBy { it.opCode }
    private val coveredSwitchOps: Set<Int> = snapshotSwitchOps.toHashSet()
    private val snapshotOpCodes: IntArray = snapshotSwitchOps.sorted().toIntArray()
    private val snapshotsByUid = HashMap<Int, UidSnapshot>()
    private val writtenUids = HashSet<Int>()
    private val canariesByUser = HashMap<Int, MutableSet<String>>()
    private var snapshotsUsable = snapshotOpCodes.isNotEmpty()

    /** Says which op of which package made the snapshots disagree with the platform; null while they agree. */
    var mismatchWarning: String? = null
        private set

    /** Reads the mode an op evaluates to for an app, from the snapshot where it shows ALLOWED. */
    fun read(opCode: Int, app: InstalledAppDescriptor): Int {
        val snapshotMode = snapshotModeOrNull(opCode, app) ?: return readFromPlatform(opCode, app)
        if (isCanary(app)) {
            val platformMode = readFromPlatform(opCode, app)
            if (platformMode != snapshotMode) switchOff(opCode, app, snapshotMode, platformMode)
            return platformMode
        }
        return if (snapshotMode == PermissionFlagConstants.MODE_ALLOWED) snapshotMode else readFromPlatform(opCode, app)
    }

    /** Drops the snapshot of a uid for good, because a mode of one of its packages is being written. */
    fun onModeWritten(uid: Int) {
        writtenUids.add(uid)
        snapshotsByUid.remove(uid)
    }

    private fun readFromPlatform(opCode: Int, app: InstalledAppDescriptor): Int =
        appOpsGateway.checkOperationRaw(opCode, app.uid, app.packageName)

    /**
     * Evaluates an op from the snapshot the way the platform does without restrictions: the uid-level mode when
     * there is one, else the package-level mode, else the op default. Null when the snapshot cannot answer.
     */
    private fun snapshotModeOrNull(opCode: Int, app: InstalledAppDescriptor): Int? {
        if (!snapshotsUsable || app.uid in writtenUids) return null
        val switchOp = descriptorsByCode[opCode]?.switchOp?.takeIf { it >= 0 } ?: opCode
        if (switchOp !in coveredSwitchOps) return null
        val defaultMode = descriptorsByCode[switchOp]?.defaultMode ?: return null

        val uidSnapshot = snapshotsByUid[app.uid] ?: run {
            val uidModes = gatewayCall { appOpsGateway.getUidOpModes(app.uid, snapshotOpCodes) }.getOrNull()
                ?: return stopUsingSnapshots()
            UidSnapshot(uidModes).also { snapshotsByUid[app.uid] = it }
        }
        val packageModes = uidSnapshot.packageModes[app.packageName] ?: run {
            val modes = gatewayCall {
                appOpsGateway.getPackageOpModes(app.uid, app.packageName, snapshotOpCodes)
            }.getOrNull() ?: return stopUsingSnapshots()
            modes.also { uidSnapshot.packageModes[app.packageName] = it }
        }
        return uidSnapshot.uidModes[switchOp] ?: packageModes[switchOp] ?: defaultMode
    }

    private fun isCanary(app: InstalledAppDescriptor): Boolean {
        val canaries = canariesByUser.getOrPut(app.userId) { HashSet() }
        if (app.packageName in canaries) return true
        return canaries.size < canaryPackagesPerUser && canaries.add(app.packageName)
    }

    private fun switchOff(opCode: Int, app: InstalledAppDescriptor, snapshotMode: Int, platformMode: Int) {
        val opName = descriptorsByCode[opCode]?.opName?.takeIf { it.isNotEmpty() } ?: "op $opCode"
        mismatchWarning = "AppOps batch reads were switched off for this run: for $opName of ${app.packageName} " +
            "(uid ${app.uid}) they gave mode $snapshotMode where checkOperationRaw gave $platformMode."
        stopUsingSnapshots()
    }

    /** Ends the use of snapshots for the run, so that every later mode is asked op by op; answers "no snapshot". */
    private fun stopUsingSnapshots(): Int? {
        snapshotsUsable = false
        snapshotsByUid.clear()
        return null
    }

    private class UidSnapshot(val uidModes: Map<Int, Int>) {
        val packageModes = HashMap<String, Map<Int, Int>>()
    }

    companion object {
        /** Packages per user whose snapshot answers are all checked against the platform. */
        const val CANARY_PACKAGES_PER_USER: Int = 20
    }
}
