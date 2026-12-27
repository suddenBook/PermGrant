package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.HyperOsUsers
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.root.gateway.NetworkAccessGateway
import io.github.suddenbook.permgrant.root.gateway.NetworkAccessGateway.Network

/**
 * HyperOS only: Reconnects apps that were cut off from Wi-Fi or mobile data in the Security app. A block that goes back
 * to an official order looks like any other and is lifted as well, although HyperOS may set it again.
 *
 * Rules for mobile data belong to a SIM card, so only the cards in the device are covered. The Security app may have to
 * start before it can answer. The stage waits for that, and as long as there is no answer it assumes nothing.
 */
class HyperOsNetworkStage(
    private val networkAccessGateway: NetworkAccessGateway,
    private val pause: (ms: Long) -> Unit = Thread::sleep,
) : PermissionStage {
    override val stageId: StageId = StageId.HYPEROS_NETWORK

    /** Audits or restores network access. An item is a network an app is cut off from, or an app with all of them. */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val run = Run(context)
        return context.runStage(stageId, onProgress) { pass ->
            pass.forEachPackage { app -> run.visit(app, pass.metrics) }
        }
    }

    /** One run of the stage. What it finds out about the Security app holds for all users, as does its patience. */
    private inner class Run(private val context: StageExecutionContext) {
        private var networks: List<Network>? = null

        /** Breakdown key for the reason why there is no point in asking any further. */
        private var obstacle: String? = null
        private var patienceMs = PATIENCE_MS

        /** What an audit has counted for a whole uid, by uid and network, so that no other package counts it again. */
        private val countedForUid = HashSet<Pair<Int, Network>>()

        fun visit(app: InstalledAppDescriptor, metrics: StageMetricsBuilder) {
            val skipKey = obstacle
            when {
                !canHaveNetworkAccess(app) -> metrics.skipped()
                // The rule of the main user serves the same app of every other user. Only dual apps have their own.
                app.userId != HyperOsUsers.MAIN && app.userId != HyperOsUsers.DUAL_APPS ->
                    metrics.skipped(HyperOsBatteryStage.MAIN_USER_DECIDES_KEY)
                skipKey != null -> metrics.skipped(skipKey)
                else -> settle(app, metrics)
            }
        }

        private fun settle(app: InstalledAppDescriptor, metrics: StageMetricsBuilder) {
            val networks = findNetworks(metrics) ?: return
            val cutOffFrom = networks.filter { network ->
                val isCutOff = ask(subjectOf(app, network), metrics) { networkAccessGateway.isCutOff(app, network) }
                    ?: return
                isCutOff && Pair(app.uid, network) !in countedForUid
            }
            val changesWithItsUid = changesWithItsUid(app)
            when {
                cutOffFrom.isEmpty() -> metrics.clean()
                // The rules of a uid hold for its app id, and with it for every user but the one with the dual apps.
                changesWithItsUid && context.sharesAppIdWithOutOfScopePackage(app.uid) ->
                    cutOffFrom.forEach { _ -> metrics.skipped(BackgroundDataStage.SHARED_UID_OUT_OF_SCOPE_KEY) }
                context.config.dryRun -> cutOffFrom.forEach { network ->
                    metrics.actionable(network.name)
                    if (changesWithItsUid) countedForUid.add(Pair(app.uid, network))
                }
                else -> cutOffFrom.forEach { network -> reconnect(app, network, metrics) }
            }
        }

        /** Finds out once which networks have rules. Null when none has or nobody answers, which is then counted. */
        private fun findNetworks(metrics: StageMetricsBuilder): List<Network>? {
            networks?.let { return it }
            val found = ask("network rules", metrics, networkAccessGateway::findNetworks)
            when {
                found == null -> obstacle = NO_ANSWER_KEY
                found.isEmpty() -> {
                    obstacle = NO_SECURITY_APP_KEY
                    metrics.skipped(NO_SECURITY_APP_KEY)
                }
                else -> networks = found
            }
            return networks
        }

        /**
         * Lifts one block and counts it by the rule that holds afterwards. Being refused twice with the rule unchanged
         * means that another app keeps the block in place. Once is not enough: the Security app also refuses while it
         * is starting, and the question in between has waited until it was done with that.
         */
        private fun reconnect(app: InstalledAppDescriptor, network: Network, metrics: StageMetricsBuilder) {
            obstacle?.let { skipKey ->
                metrics.skipped(skipKey)
                return
            }
            val subject = subjectOf(app, network)
            repeat(REFUSALS_THAT_COUNT) {
                val isAccepted = gatewayCall { networkAccessGateway.reconnect(app, network) }.getOrElse { error ->
                    metrics.fail(subject, error)
                    return
                }
                val isCutOff = ask(subject, metrics) { networkAccessGateway.isCutOff(app, network) } ?: return
                if (!isCutOff) {
                    metrics.actionable(network.name)
                    return
                }
                if (isAccepted) {
                    metrics.fail("$subject -> cut off again right after the change")
                    return
                }
            }
            metrics.skipped(HELD_BY_ANOTHER_APP_KEY)
        }

        /**
         * Asks the Security app and repeats the question while it is starting. Null means that there is no answer, and
         * that the item the question was about has been counted.
         */
        private fun <T : Any> ask(subject: String, metrics: StageMetricsBuilder, question: () -> T?): T? {
            while (true) {
                val answer = gatewayCall(question).getOrElse { error ->
                    metrics.fail(subject, error)
                    // The next package starts with the first question again, which ends the stage if that fails too.
                    networks = null
                    return null
                }
                when {
                    answer != null -> return answer
                    context.shouldStop() -> {
                        metrics.skipped(NO_ANSWER_KEY)
                        return null
                    }
                    patienceMs <= 0 -> {
                        obstacle = NO_ANSWER_KEY
                        metrics.fail("$subject -> no answer from the Security app within ${PATIENCE_MS / 1_000} s")
                        return null
                    }
                }
                pause(POLL_INTERVAL_MS)
                patienceMs -= POLL_INTERVAL_MS
            }
        }
    }

    /** A package that shares its uid can reach the network without asking for it, through what another one asks for. */
    private fun canHaveNetworkAccess(app: InstalledAppDescriptor): Boolean =
        INTERNET_PERMISSION in app.requestedPermissions || !app.hasDedicatedUid

    /** The Security app changes a system app, or what runs on a core uid, together with every package of its uid. */
    private fun changesWithItsUid(app: InstalledAppDescriptor): Boolean =
        app.userId == HyperOsUsers.MAIN && (app.isSystemApp || !UidClassifier.isAppUid(app.uid))

    private fun subjectOf(app: InstalledAppDescriptor, network: Network): String =
        "${app.packageName} | ${network.name}"

    companion object {
        /** Breakdown key for packages on a device without the Security app, where nothing cuts an app off. */
        const val NO_SECURITY_APP_KEY: String = "NO_SECURITY_APP"

        /** Breakdown key for packages that were left out because the Security app does not answer. */
        const val NO_ANSWER_KEY: String = "NO_ANSWER_FROM_SECURITY_APP"

        /** Breakdown key for blocks another app keeps in place for a while, which an audit cannot tell from others. */
        const val HELD_BY_ANOTHER_APP_KEY: String = "HELD_BY_ANOTHER_APP"

        /** How long a run waits for the Security app, all questions together. */
        internal const val PATIENCE_MS: Long = 20_000L
        private const val POLL_INTERVAL_MS: Long = 200L
        private const val REFUSALS_THAT_COUNT: Int = 2
        private const val INTERNET_PERMISSION: String = "android.permission.INTERNET"
    }
}
