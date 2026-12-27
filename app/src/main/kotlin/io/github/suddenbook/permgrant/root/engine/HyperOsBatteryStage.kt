package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.HyperOsUsers
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.root.gateway.BatteryStrategyGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway

/**
 * HyperOS only (opt-in): Moves third-party apps to the battery strategy "No restrictions", which exempts them from
 * HyperOS's background freezer. When its battery service starts, HyperOS takes other apps off the Doze allowlist again,
 * so this stage runs before the one that fills it. The app of an active VPN and the current keyboard are kept off that
 * list whatever their strategy is; the freezer spares them for what they do.
 */
class HyperOsBatteryStage(
    private val packageGateway: PackageGateway,
    private val strategyGateway: BatteryStrategyGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.HYPEROS_BATTERY

    /** Audits or sets the battery strategy of the main user's third-party apps, and says what holds for the others. */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult = context.runStage(stageId, onProgress) { pass ->
        // A read that fails is counted, and without its answer no package can be judged.
        val strategies = gatewayCall { strategyGateway.readStrategies() }.getOrElse { error ->
            pass.metrics.fail("battery strategies", error)
            return@runStage
        }.orEmpty()
        if (pass.userId == HyperOsUsers.MAIN) {
            settleMainUser(context, pass, strategies)
        } else {
            pass.forEachPackage { app -> countForOtherUser(app, strategies, pass.metrics) }
        }
    }

    /** The battery saver has no entry for an app the main user lacks, so for such an app nobody decides. */
    private fun countForOtherUser(
        app: InstalledAppDescriptor,
        strategies: Map<String, String>,
        metrics: StageMetricsBuilder,
    ) {
        when {
            !isThirdPartyApp(app) -> metrics.skipped()
            app.packageName in strategies -> metrics.skipped(MAIN_USER_DECIDES_KEY)
            else -> metrics.skipped(NOT_MANAGED_KEY)
        }
    }

    private fun settleMainUser(
        context: StageExecutionContext,
        pass: StageUserPass,
        strategies: Map<String, String>,
    ) {
        val metrics = pass.metrics
        val launchable = metrics.read("launcher entries") { packageGateway.queryLaunchablePackages(pass.userId) }
            ?: return
        var listLength = strategies.entries
            .filter { (_, strategy) -> strategy == BatteryStrategyGateway.UNRESTRICTED }
            .sumOf { (packageName, _) -> packageName.length + LIST_SEPARATOR_LENGTH }
        val keysOfRequested = LinkedHashMap<String, String>()

        pass.forEachPackage { app ->
            val skipKey = reasonToSkip(app, strategies, launchable, context)
            val lengthWithApp = listLength + app.packageName.length + LIST_SEPARATOR_LENGTH
            val strategy = strategies[app.packageName]
            val key = if (strategy in BatteryStrategyGateway.SET_BY_HAND) HAND_SET_LIMIT_KEY else UNRESTRICTED_KEY
            when {
                !isThirdPartyApp(app) -> metrics.skipped()
                strategy == BatteryStrategyGateway.UNRESTRICTED -> metrics.clean()
                skipKey != null -> metrics.skipped(skipKey)
                lengthWithApp > MAX_LIST_LENGTH -> metrics.skipped(LIST_FULL_KEY)
                context.config.dryRun -> {
                    listLength = lengthWithApp
                    metrics.actionable(key)
                }
                metrics.write(app.packageName) { strategyGateway.setUnrestricted(app.packageName) } -> {
                    listLength = lengthWithApp
                    keysOfRequested[app.packageName] = key
                }
            }
        }
        if (keysOfRequested.isNotEmpty()) countSettled(keysOfRequested, metrics)
    }

    private fun isThirdPartyApp(app: InstalledAppDescriptor): Boolean =
        !app.isSystemApp && UidClassifier.isAppUid(app.uid)

    /** Names what keeps the strategy of a package from being changed for good, or null when nothing does. */
    private fun reasonToSkip(
        app: InstalledAppDescriptor,
        strategies: Map<String, String>,
        launchable: Set<String>,
        context: StageExecutionContext,
    ): String? = when {
        app.packageName !in strategies -> NOT_MANAGED_KEY
        // HyperOS puts these back to its default every time its battery service starts.
        app.packageName !in launchable -> NO_LAUNCHER_ENTRY_KEY
        // The exemption applies to the app id, so it would reach an excluded package that shares it.
        context.sharesAppIdWithOutOfScopePackage(app.uid) -> BackgroundDataStage.SHARED_UID_OUT_OF_SCOPE_KEY
        else -> null
    }

    /** Reads all strategies back once and counts each package by what they say, a changed one under its own key. */
    private fun countSettled(keysOfRequested: Map<String, String>, metrics: StageMetricsBuilder) {
        val reread = gatewayCall { strategyGateway.readStrategies() }
        val strategiesNow = reread.getOrNull().orEmpty()
        val detail = reread.exceptionOrNull()?.let { " (${describeError(it)})" }.orEmpty()
        for ((packageName, key) in keysOfRequested) {
            val strategy = strategiesNow[packageName]
            if (strategy == BatteryStrategyGateway.UNRESTRICTED) {
                metrics.actionable(key)
            } else {
                metrics.fail("$packageName -> battery strategy is ${strategy ?: "unknown"} after the change$detail")
            }
        }
    }

    companion object {
        /** Breakdown key for packages that were or would be moved to "No restrictions" from HyperOS's own choice. */
        const val UNRESTRICTED_KEY: String = "NO_RESTRICTIONS"

        /** Breakdown key for packages that were or would be moved there from a limit somebody had set by hand. */
        const val HAND_SET_LIMIT_KEY: String = "HAND_SET_LIMIT"

        /** Breakdown key for packages the battery saver has no entry for. */
        const val NOT_MANAGED_KEY: String = "NOT_MANAGED_BY_BATTERY_SAVER"

        /** Breakdown key for packages without a launch intent, whose strategy HyperOS resets. */
        const val NO_LAUNCHER_ENTRY_KEY: String = "NO_LAUNCHER_ENTRY"

        /** Breakdown key for packages of other users, where what is set for the main user holds. */
        const val MAIN_USER_DECIDES_KEY: String = "MAIN_USER_DECIDES"

        /** Breakdown key for packages left out because HyperOS's list of exempt apps has no room for more. */
        const val LIST_FULL_KEY: String = "EXEMPTION_LIST_FULL"

        /**
         * HyperOS joins the names of all exempt packages into one system setting. Its battery service shares a budget
         * of 20,000 characters with everything else it stores there and crashes once that is used up, so the list is
         * kept to half of it.
         */
        internal const val MAX_LIST_LENGTH: Int = 10_000
        private const val LIST_SEPARATOR_LENGTH: Int = 2
    }
}
