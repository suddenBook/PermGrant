package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.root.gateway.NetworkPolicyGateway

/**
 * Stage 5: Grants unrestricted metered background data via INetworkPolicyManager for application
 * UIDs (appId >= 10000) and enforces RUN_IN_BACKGROUND / RUN_ANY_IN_BACKGROUND AppOps.
 */
class BackgroundDataStage(
    private val networkPolicyGateway: NetworkPolicyGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.BACKGROUND_DATA

    /** Audits or grants unrestricted background data policies and background execution AppOps per user. */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val backgroundOps = BACKGROUND_OP_NAMES.mapNotNull { opName ->
            context.findOpCodeByName(opName)?.let { opCode -> opName to opCode }
        }

        return context.runStage(stageId, onProgress) { pass ->
            val metrics = pass.metrics
            // The network policy belongs to the uid, so packages sharing one are audited once.
            val auditedUids = HashSet<Int>()
            pass.forEachPackage { app ->
                // Core OS uids are unrestricted in network policy and background execution by design.
                if (!UidClassifier.isAppUid(app.uid)) {
                    metrics.skipped()
                    return@forEachPackage
                }
                if (auditedUids.add(app.uid)) {
                    if (context.sharesUidWithOutOfScopePackage(app.uid)) {
                        metrics.skipped(SHARED_UID_OUT_OF_SCOPE_KEY)
                    } else {
                        allowMeteredBackgroundData(app, context.config.dryRun, metrics)
                    }
                }
                for ((opName, opCode) in backgroundOps) {
                    metrics.record(context.appOps.ensureAllowed(opCode, app), app.packageName, opName)
                }
            }
        }
    }

    /** Lifts the metered background restriction of a uid and counts the change only once the policy shows it. */
    private fun allowMeteredBackgroundData(app: InstalledAppDescriptor, dryRun: Boolean, metrics: StageMetricsBuilder) {
        val subject = "${app.packageName} (uid=${app.uid}, netpolicy)"
        val policy = metrics.read(subject) { networkPolicyGateway.getUidPolicy(app.uid) } ?: return
        when {
            isUnrestricted(policy) -> metrics.clean()
            dryRun -> metrics.actionable(UNRESTRICTED_DATA_KEY)
            else -> {
                if (!metrics.write(subject) { networkPolicyGateway.setUidPolicy(app.uid, unrestricted(policy)) }) return
                val policyNow = metrics.read(subject) { networkPolicyGateway.getUidPolicy(app.uid) } ?: return
                if (isUnrestricted(policyNow)) {
                    metrics.actionable(UNRESTRICTED_DATA_KEY)
                } else {
                    metrics.fail("$subject -> policy stayed at 0x${policyNow.toString(HEX_RADIX)} after the change")
                }
            }
        }
    }

    private fun unrestricted(policy: Int): Int =
        (policy and PermissionFlagConstants.NETWORK_POLICY_REJECT_METERED_BACKGROUND.inv()) or
            PermissionFlagConstants.NETWORK_POLICY_ALLOW_METERED_BACKGROUND

    private fun isUnrestricted(policy: Int): Boolean = policy == unrestricted(policy)

    companion object {
        /** Breakdown key for uids whose metered background data restriction was or would be lifted. */
        const val UNRESTRICTED_DATA_KEY: String = "UNRESTRICTED_BACKGROUND_DATA"

        /** Breakdown key for uids left alone because a package outside the run's scope shares them. */
        const val SHARED_UID_OUT_OF_SCOPE_KEY: String = "SHARED_UID_OUT_OF_SCOPE"

        private const val HEX_RADIX: Int = 16

        private val BACKGROUND_OP_NAMES: List<String> = listOf("RUN_IN_BACKGROUND", "RUN_ANY_IN_BACKGROUND")
    }
}
