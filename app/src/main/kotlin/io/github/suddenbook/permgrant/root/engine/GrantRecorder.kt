package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.root.gateway.GrantRecordGateway
import io.github.suddenbook.permgrant.root.gateway.HyperOsPlatformGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway

/**
 * One app HyperOS can take something from, with what has become of its record so far.
 *
 * @param obstacle breakdown key for why the app gets no record; null when one is asked for.
 */
internal class AppRecord(val holdings: Holdings, val obstacle: String? = null) {
    /** Numbers that are not on record as far as known; null if HyperOS does not look after the app, or not any more. */
    var missing: Set<Int>? = emptySet()

    /** What HyperOS took back since the last request. As far as possible the app has it again. */
    var takenBack: Set<Holding> = emptySet()

    /** What the last look found taken back, whether or not the app has it again. */
    var lost: Set<Holding> = emptySet()

    /** What the app could not be given again. */
    var gone: Set<Holding> = emptySet()

    /** Why the last question or request came to nothing; null when all is well. */
    var failure: Throwable? = null

    /** How often the record was asked for. */
    var requests: Int = 0

    /** Whether the numbers stay missing until the last request has been carried out. */
    var showsWhenDone: Boolean = false

    /** True from a request until the wait for it is over. */
    var isAwaited: Boolean = false
}

/**
 * Asks the permission manager for the records of one user's apps and sees to it that the apps keep what they hold.
 *
 * The permission manager works through requests on its own time, and it can take something back meanwhile: because it
 * has just started and still follows an earlier idea of the app, because the app is updated at that moment, or because
 * its version answers a record in a way nobody has seen yet. It can also die and forget what it had confirmed. So once
 * the records had their time, every app is looked at, whatever became of its record.
 */
internal class GrantRecorder(
    private val context: StageExecutionContext,
    private val userId: Int,
    private val keeper: HoldingsKeeper,
    private val recordGateway: GrantRecordGateway,
    private val packageGateway: PackageGateway,
    private val platformGateway: HyperOsPlatformGateway,
    private val pause: (ms: Long) -> Unit,
) {
    /** While its permission layer is switched off, HyperOS takes nothing back, and a record it ignores never shows. */
    val isSuspended: Boolean by lazy {
        gatewayCall { platformGateway.isPermissionLayerSuspended() }.getOrDefault(false)
    }

    /** True once recording has cost apps their permissions. From then on no record is asked for a second time. */
    var isStopped: Boolean = false

    /**
     * Finds out what is missing from the record of an app. That is always asked about all of it, because a permission
     * manager that died may have forgotten what it had confirmed.
     */
    fun check(record: AppRecord) {
        val holdings = record.holdings
        gatewayCall { recordGateway.findMissing(holdings.app, holdings.numbers) }
            .onSuccess { missing -> record.missing = missing }
            .onFailure { error ->
                record.missing = holdings.numbers
                record.failure = error
            }
    }

    /** Asks for the record of an app. A failure is not final, because the next request may go through. */
    fun request(record: AppRecord) {
        val holdings = record.holdings
        record.requests++
        record.missing = holdings.numbers
        record.takenBack = emptySet()
        gatewayCall { recordGateway.record(holdings.app, holdings.numbers) }
            .onSuccess { showsWhenDone ->
                record.failure = null
                record.showsWhenDone = showsWhenDone
                record.isAwaited = true
            }
            .onFailure { error -> record.failure = error }
    }

    /**
     * Waits for the records, then looks at every app and gives back what is gone. An app whose record is missing, or
     * did not keep HyperOS from taking something, is recorded once more.
     *
     * After a loss there is always another look. HyperOS carries out a little later what its permission manager has
     * decided, so where one app has just lost something, the next one may be about to. One or two apps that lack the same
     * as at the look before are the exception, because that says something about them and nothing about the others.
     *
     * After a cancel nothing is waited for or asked for any more. The looks remain, because a run that ends while apps
     * are losing what it has allowed would leave them worse off than before.
     */
    fun settle(records: List<AppRecord>) {
        for (round in 1..MAX_ROUNDS) {
            await(records.filter { it.isAwaited })
            val mayLoseMore = lookAt(records)
            if (round == MAX_ROUNDS) return
            val incomplete = records.filter(::needsAnotherRequest)
            val mayRequest = incomplete.isNotEmpty() && !context.shouldStop()
            if (!mayLoseMore && !mayRequest) return
            if (mayRequest) incomplete.forEach(::request)
            if (mayLoseMore) pause(LOSS_INTERVAL_MS)
        }
    }

    private fun needsAnotherRequest(record: AppRecord): Boolean {
        val missing = record.missing
        val isIncomplete = missing != null && (missing.isNotEmpty() || record.takenBack.isNotEmpty())
        val mayRepeat = !isStopped && !isSuspended && record.requests < MAX_REQUESTS
        return isIncomplete && mayRepeat && record.obstacle == null
    }

    /** Waits until the records show, for as long as there is progress. */
    private fun await(records: List<AppRecord>) {
        val patienceMs = if (isSuspended) SUSPENDED_PATIENCE_MS else PATIENCE_MS
        var open = records
        var lastProgressMs = context.nowMs()
        while (open.isNotEmpty()) {
            gatewayCall { recordGateway.refresh(userId) }
            for (record in open) {
                val before = record.missing.orEmpty()
                val now = gatewayCall { recordGateway.findMissing(record.holdings.app, before) }.getOrDefault(before)
                if (now?.size != before.size) lastProgressMs = context.nowMs()
                record.missing = now
            }
            open = open.filter { record -> !record.missing.isNullOrEmpty() }
            if (open.isEmpty() || context.nowMs() - lastProgressMs >= patienceMs || context.shouldStop()) break
            pause(POLL_INTERVAL_MS)
        }
        val hasUnseenWork = records.any { record -> !record.showsWhenDone }
        if (hasUnseenWork && !context.shouldStop()) pause(UNSEEN_WORK_MS)
    }

    /**
     * Looks at every app and tells whether HyperOS is still taking things back. It is if an app has lost something that
     * was there at the look before, or if several apps have lost once more what they had been given back.
     */
    private fun lookAt(records: List<AppRecord>): Boolean {
        gatewayCall { recordGateway.refresh(userId) }
        val installedPackages by lazy {
            gatewayCall { packageGateway.getInstalledPackages(userId).mapTo(HashSet()) { it.packageName } }.getOrNull()
        }
        var hasNewLoss = false
        var appsLosing = 0
        for (record in records) {
            record.isAwaited = false
            if (record.requests > 0 || record.failure != null) check(record)
            val lost = keeper.findLost(record.holdings)
            val isInOrder = lost.isEmpty() && record.missing.isNullOrEmpty()
            if (!isInOrder && installedPackages?.contains(record.holdings.app.packageName) == false) {
                // An app that was uninstalled meanwhile has lost nothing.
                record.missing = null
                record.takenBack = emptySet()
                record.gone = emptySet()
                continue
            }
            if (!record.gone.containsAll(lost)) appsLosing++
            if (!record.lost.containsAll(lost)) hasNewLoss = true
            record.lost = lost
            if (lost.isNotEmpty()) keeper.giveBack(record.holdings.app, lost)
            record.takenBack += lost
            record.gone = if (lost.isEmpty()) emptySet() else keeper.findLost(record.holdings)
        }
        return hasNewLoss || appsLosing > MAX_APPS_APART
    }

    private companion object {
        /** How often a record is asked for. The second time makes up for a request that was lost or came too early. */
        const val MAX_REQUESTS = 2

        /** Ends the looks at the apps even if there is something to give back every time. */
        const val MAX_ROUNDS = 10

        /** Apps that can lack the same at every look without a sign that the others are losing something too. */
        const val MAX_APPS_APART = 2

        const val POLL_INTERVAL_MS = 200L

        /** Leaves room for a permission manager that has just started and works through all apps by itself first. */
        const val PATIENCE_MS = 30_000L
        const val SUSPENDED_PATIENCE_MS = 1_000L

        /** Time for requests that are carried out without a sign. */
        const val UNSEEN_WORK_MS = 1_000L

        /** Time between a loss and the next look, in which HyperOS gets through a good number of apps. */
        const val LOSS_INTERVAL_MS = 2_000L
    }
}
