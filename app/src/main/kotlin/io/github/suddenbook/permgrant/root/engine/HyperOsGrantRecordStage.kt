package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.GrantRecordGateway
import io.github.suddenbook.permgrant.root.gateway.HyperOsPlatformGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway

/**
 * HyperOS only: Puts what is allowed on record as the user's own decision, because HyperOS may take back the rest.
 *
 * It looks at what each app holds at that moment and not at which stage allowed it, so it runs after all stages that
 * grant something HyperOS could take back. An audit also counts what those stages are about to allow. In a grant run
 * some of that may be gone again by now: The permission manager restores its own idea of every app when it starts, and
 * the question for the first record can be what starts it.
 *
 * So however the pass of a user ends, it ends with a look at every app HyperOS can take something from. What is gone is
 * given back, and an app that could not be put right is named in the report. That holds for apps that get no record as
 * well, and for those whose turn does not come because the run is cancelled.
 *
 * The first apps with something to lose are tried out: Each has to come out of its own record unharmed before the next
 * request is sent. Should a version answer a record by taking grants back, that happens to a few apps and not to all.
 */
class HyperOsGrantRecordStage(
    private val packageGateway: PackageGateway,
    private val permissionGateway: PermissionGateway,
    private val appOpsGateway: AppOpsGateway,
    private val recordGateway: GrantRecordGateway,
    private val platformGateway: HyperOsPlatformGateway,
    private val pause: (ms: Long) -> Unit = Thread::sleep,
) : PermissionStage {
    override val stageId: StageId = StageId.HYPEROS_GRANT_RECORD

    /** What HyperOS takes back from an app without a record. */
    private enum class Reach { NOTHING, AUTOSTART, EVERYTHING }

    /** Audits or completes the records of every package in scope, one item per package. */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val keeper = HoldingsKeeper(context, packageGateway, permissionGateway, appOpsGateway, platformGateway)
        return context.runStage(stageId, onProgress, visitsUsersAfterCancel = !context.config.dryRun) { pass ->
            UserRecording(context, pass, keeper).run()
        }
    }

    /**
     * Preinstalled apps keep what they come with. Of those, HyperOS takes autostart from the ones it holds back like
     * any other app, and everything from the ones that list the permissions they need.
     */
    private fun reachOf(app: InstalledAppDescriptor): Reach = when {
        !UidClassifier.isAppUid(app.uid) -> Reach.NOTHING
        !app.isSystemApp || listsPermissionsItNeeds(app) -> Reach.EVERYTHING
        platformGateway.restrictsAutostart(app.packageName) -> Reach.AUTOSTART
        else -> Reach.NOTHING
    }

    private fun listsPermissionsItNeeds(app: InstalledAppDescriptor): Boolean = !platformGateway.isInternational &&
        packageGateway.declaresMetaData(app.packageName, REQUIRED_PERMISSIONS_META_DATA, app.userId)

    /** The pass of one user. */
    private inner class UserRecording(
        private val context: StageExecutionContext,
        private val pass: StageUserPass,
        private val keeper: HoldingsKeeper,
    ) {
        private val isAudit = context.config.dryRun
        private val metrics = pass.metrics
        private val recorder = GrantRecorder(
            context = context,
            userId = pass.userId,
            keeper = keeper,
            recordGateway = recordGateway,
            packageGateway = packageGateway,
            platformGateway = platformGateway,
            pause = pause,
        )

        /** The apps HyperOS can take something from. They are counted at the end, when nothing is on its way. */
        private val records = ArrayList<AppRecord>()

        /** Breakdown key for why the apps from here on get no record; null while there is no reason. */
        private var obstacle: String? = null
        private var trialsLeft = MAX_TRIALS

        /** False while records may still be on their way. */
        private var isSettled = false

        fun run() {
            try {
                visitAll()
                isSettled = true
            } finally {
                // What was asked for belongs in the report even if SystemServer has died and ends the run. A report
                // describes only so many failures, so those that left an app without something come first.
                records.sortedBy { record -> record.gone.isEmpty() }.forEach(::count)
            }
        }

        /** Visits every package and, in a grant run, does not leave before all is settled. */
        private fun visitAll() {
            obstacle = findObstacle()
            var visited = 0
            pass.forEachPackage { app ->
                visit(app)
                visited++
            }
            if (isAudit) return
            // Only a cancel leaves packages out.
            val unreached = pass.packages.drop(visited)
            if (unreached.isNotEmpty()) obstacle = obstacle ?: NOT_REACHED_KEY
            unreached.forEach(::visit)
            recorder.settle(records)
        }

        /** Finds out once per user why no record can be read there; null when there is no reason. */
        private fun findObstacle(): String? {
            if (context.shouldStop()) return null
            val availability = metrics.read("user ${pass.userId} (permission manager)") {
                recordGateway.availability(pass.userId)
            } ?: return NO_ANSWER_KEY
            return when (availability) {
                GrantRecordGateway.Availability.READY -> null
                GrantRecordGateway.Availability.NOT_INSTALLED -> NO_PERMISSION_MANAGER_KEY
                GrantRecordGateway.Availability.UNREACHABLE -> USER_LOCKED_KEY
            }
        }

        /** Finds out what an app holds and has it recorded. An app that HyperOS leaves alone is counted right away. */
        private fun visit(app: InstalledAppDescriptor) {
            val passObstacle = obstacle
            if (passObstacle != null && (isAudit || passObstacle in WITHOUT_PERMISSION_MANAGER)) {
                metrics.skipped(passObstacle)
                return
            }
            val subject = subjectOf(app)
            val reach = metrics.read(subject) { reachOf(app) } ?: return
            if (reach == Reach.NOTHING) {
                metrics.skipped()
                return
            }
            // Some records change ops of the whole uid, which would reach a package that is to be left alone.
            val key = passObstacle ?: BackgroundDataStage.SHARED_UID_OUT_OF_SCOPE_KEY
                .takeIf { context.sharesUidWithOutOfScopePackage(app.uid) }
            if (isAudit && key != null) {
                metrics.skipped(key)
                return
            }
            val holdings = metrics.read(subject) {
                if (reach == Reach.EVERYTHING) keeper.read(app) else keeper.readAutostart(app)
            } ?: return
            val record = AppRecord(holdings, key)
            if (key == null) complete(record) else records.add(record)
        }

        /**
         * Asks for the record of an app if it is incomplete. An audit only counts it, and announces none that would come
         * to nothing: While the permission layer of an international build is switched off, it takes nothing back, and
         * from Android 16 on it drops what is to be recorded.
         */
        private fun complete(record: AppRecord) {
            recorder.check(record)
            val missing = record.missing
            val failure = record.failure
            when {
                missing == null -> metrics.skipped(NOT_LOOKED_AFTER_KEY)
                !isAudit -> {
                    records.add(record)
                    if (missing.isEmpty()) return
                    recorder.request(record)
                    if (trialsLeft > 0 && record.showsWhenDone && record.holdings.hasPermissions) tryOut(record)
                }
                failure != null -> metrics.fail(subjectOf(record.holdings.app), failure)
                missing.isEmpty() -> metrics.clean()
                platformGateway.isInternational && recorder.isSuspended ->
                    metrics.skipped(PERMISSION_LAYER_SUSPENDED_KEY)
                else -> metrics.actionable()
            }
        }

        /**
         * Settles one of the first apps before the next request goes out. Ops do not count here: A rule from Xiaomi can
         * close one of them for a single app, and then it closes it whatever is on record.
         */
        private fun tryOut(record: AppRecord) {
            recorder.settle(listOf(record))
            val hasLostPermissions = record.takenBack.any { it is Holding.Permission }
            when {
                // An app that was uninstalled meanwhile says nothing about recording.
                record.missing == null -> return
                !hasLostPermissions -> trialsLeft = 0
                --trialsLeft == 0 -> {
                    obstacle = RECORDING_STOPPED_KEY
                    recorder.isStopped = true
                }
            }
        }

        /** Counts an app by what has become of it and of its record. */
        private fun count(record: AppRecord) {
            val missing = record.missing
            when {
                record.gone.isNotEmpty() -> fail(record)
                record.obstacle != null -> metrics.skipped(record.obstacle)
                missing == null -> metrics.skipped(NOT_LOOKED_AFTER_KEY)
                record.takenBack.isNotEmpty() -> fail(record)
                missing.isEmpty() -> if (record.requests > 0) metrics.actionable() else metrics.clean()
                record.failure != null -> fail(record)
                !isSettled || context.shouldStop() -> metrics.skipped(NOT_CONFIRMED_KEY)
                recorder.isSuspended -> metrics.skipped(PERMISSION_LAYER_SUSPENDED_KEY)
                else -> fail(record)
            }
        }

        /** Counts a failure and says all that is known about it, the worst first. */
        private fun fail(record: AppRecord) {
            val restored = record.takenBack - record.gone
            val missing = record.missing.orEmpty()
            val problems = listOfNotNull(
                "HyperOS took back ${namesOf(record.gone)}, which could not be allowed again"
                    .takeIf { record.gone.isNotEmpty() },
                "allowed again after HyperOS took back ${namesOf(restored)}".takeIf { restored.isNotEmpty() },
                record.failure?.let(::describeError),
                "HyperOS did not record ${record.holdings.namesOf(missing).joinToString()} and may take that back"
                    .takeIf { missing.isNotEmpty() && record.failure == null },
            )
            metrics.fail("${subjectOf(record.holdings.app)} -> ${problems.joinToString("; ")}")
        }

        private fun namesOf(holdings: Set<Holding>): String = holdings.map { it.name }.distinct().joinToString()
    }

    companion object {
        /** Breakdown key for a user without a permission manager, where nothing takes a grant back either. */
        const val NO_PERMISSION_MANAGER_KEY: String = "NO_PERMISSION_MANAGER"

        /** Breakdown key for a user whose permission manager can only be asked once the user has unlocked the device. */
        const val USER_LOCKED_KEY: String = "USER_LOCKED"

        /** Breakdown key for packages left out because the question for the permission manager failed. */
        const val NO_ANSWER_KEY: String = "NO_ANSWER_FROM_PERMISSION_MANAGER"

        /** Breakdown key for packages the permission manager does not know, whose grants it leaves alone. */
        const val NOT_LOOKED_AFTER_KEY: String = "NOT_MANAGED_BY_HYPEROS"

        /** Breakdown key for records that were still on their way when the run was cancelled or SystemServer died. */
        const val NOT_CONFIRMED_KEY: String = "RECORD_NOT_CONFIRMED"

        /** Breakdown key for packages whose turn had not come when the run was cancelled. */
        const val NOT_REACHED_KEY: String = "RECORD_NOT_REACHED"

        /** Breakdown key for records that were not taken because the option "MIUI optimization" is off. */
        const val PERMISSION_LAYER_SUSPENDED_KEY: String = "MIUI_OPTIMIZATION_OFF"

        /** Breakdown key for packages left alone after recording had cost the first apps their grants. */
        const val RECORDING_STOPPED_KEY: String = "RECORDING_STOPPED"

        /** Users of whom no permission manager is running that could take something back. */
        private val WITHOUT_PERMISSION_MANAGER: Set<String> = setOf(NO_PERMISSION_MANAGER_KEY, USER_LOCKED_KEY)

        private const val REQUIRED_PERMISSIONS_META_DATA: String = "required_permissions"

        /** Apps that may lose permissions before recording stops. One alone can be down to a rule for that app. */
        private const val MAX_TRIALS: Int = 2

        private fun subjectOf(app: InstalledAppDescriptor): String = "${app.packageName} (record)"
    }
}
