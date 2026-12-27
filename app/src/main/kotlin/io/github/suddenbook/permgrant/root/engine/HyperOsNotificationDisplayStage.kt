package io.github.suddenbook.permgrant.root.engine

import android.os.Build
import io.github.suddenbook.permgrant.core.HyperOsUsers
import io.github.suddenbook.permgrant.core.NotificationDisplaySwitch
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.NotificationChannelDescriptor
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.root.engine.NotificationFilterSession.Item
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.HyperOsPlatformGateway
import io.github.suddenbook.permgrant.root.gateway.NotificationFilterGateway
import io.github.suddenbook.permgrant.root.gateway.NotificationSettingsGateway

/**
 * HyperOS only: Audits or lifts the filter that keeps notifications from popping up, from the lock screen and from
 * making themselves heard, for every app and for each channel it has created so far.
 *
 * What an app asks for in a channel is left alone, so a channel that is meant to be quiet stays quiet. The report has
 * one item per app and switch, however many channels stand behind it.
 *
 * One SystemUI shows the notifications of a user together with those of the user's profiles. The apps of a profile are
 * therefore settled in the pass of that user, and the pass of the profile only looks after what it has to itself.
 */
class HyperOsNotificationDisplayStage(
    private val filterGateway: NotificationFilterGateway,
    private val settingsGateway: NotificationSettingsGateway,
    private val appOpsGateway: AppOpsGateway,
    private val platformGateway: HyperOsPlatformGateway,
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    private val pause: (ms: Long) -> Unit = Thread::sleep,
) : PermissionStage {
    override val stageId: StageId = StageId.HYPEROS_NOTIFICATION_DISPLAY

    /** Audits or switches on what holds notifications back, one SystemUI after the other. */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val wanted = NotificationDisplaySwitch.entries.filter { switch ->
            sdkInt <= switch.lastSdk && (!switch.isSignal || context.config.stages.includeNotificationSounds)
        }
        // The main user comes first, and what its SystemUI offers shows what this version of HyperOS has.
        var versionOffers: Set<NotificationDisplaySwitch> = emptySet()

        return context.runStage(stageId, onProgress) { pass ->
            val metrics = pass.metrics
            val isProfile = metrics.read("user ${pass.userId} (parent user)") {
                settingsGateway.parentOf(pass.userId) != null
            } ?: return@runStage
            NotificationFilterSession(filterGateway, pass.userId, metrics, context::shouldStop, pause).use { session ->
                val visit = UserVisit(context, pass, session)
                if (isProfile) {
                    visit.settleProfile(wanted.filter { it in versionOffers && isLeftToProfiles(it) })
                } else {
                    val offered = visit.readOffer(isExpected = versionOffers.isNotEmpty())
                    if (pass.userId == HyperOsUsers.MAIN) versionOffers = offered.orEmpty()
                    visit.settleUser(wanted, offered)
                }
            }
        }
    }

    private fun isLeftToProfiles(switch: NotificationDisplaySwitch): Boolean = sdkInt >= switch.firstSdkPerProfile

    /** The work of one pass, done with the SystemUI of the user the pass is for. */
    private inner class UserVisit(
        private val context: StageExecutionContext,
        private val pass: StageUserPass,
        private val session: NotificationFilterSession,
    ) {
        private val metrics = pass.metrics
        private val userId = pass.userId

        /** Asks which switches SystemUI has. There is no answer after a failure, which is counted. */
        fun readOffer(isExpected: Boolean): Set<NotificationDisplaySwitch>? =
            metrics.read("user $userId (SystemUI)") {
                filterGateway.switchesOf(userId).also { check(!isExpected || it.isNotEmpty()) { "did not start" } }
            }

        /** Settles the apps of a user and of the profiles that belong to the user. */
        fun settleUser(wanted: List<NotificationDisplaySwitch>, offered: Set<NotificationDisplaySwitch>?) {
            if (offered.isNullOrEmpty()) {
                val reason = if (offered == null) NO_ANSWER_KEY else NO_FILTER_KEY
                pass.forEachPackage { metrics.skipped(reason) }
                return
            }
            val (switches, missing) = wanted.partition { it in offered }
            missing.forEach { _ -> metrics.skipped(NOT_IN_THIS_VERSION_KEY) }
            val isLockScreenOff = metrics.read("user $userId (lock screen)") {
                settingsGateway.hidesLockScreenNotifications(userId)
            }
            if (isLockScreenOff == true) metrics.skipped(LOCK_SCREEN_OFF_KEY)

            // A profile whose parent cannot be read counts that as a failure in its own pass.
            val profileIds = context.userIds.filter { id ->
                gatewayCall { settingsGateway.parentOf(id) }.getOrNull() == userId
            }
            val inProfiles = profileIds.flatMap { context.packagesByUser[it].orEmpty() }.groupBy { it.packageName }
            val ownNames = pass.packages.mapTo(HashSet()) { it.packageName }
            val pushChannels = readPushChannels(profileIds + userId, ownNames + inProfiles.keys)

            pass.forEachPackage { app ->
                val copies = listOf(app) + inProfiles[app.packageName].orEmpty()
                settleApp(app, copies, switches, pushChannels[app.packageName].orEmpty())
            }
            val switchesForProfiles = switches.filterNot(::isLeftToProfiles)
            for ((packageName, copies) in inProfiles) {
                if (packageName in ownNames) continue
                if (context.shouldStop()) break
                settleApp(null, copies, switchesForProfiles, pushChannels[packageName].orEmpty())
            }
            session.confirm()
        }

        /** Settles what a profile has to itself. For everything else its apps depend on the user it belongs to. */
        fun settleProfile(wanted: List<NotificationDisplaySwitch>) {
            // The SystemUI of a profile starts only to answer, so it is left alone when there is nothing to ask. A
            // profile can also do without one, and then follows its user in everything.
            val offered = if (wanted.isEmpty()) emptySet() else readOffer(isExpected = false).orEmpty()
            val switches = wanted.filter { it in offered }
            pass.forEachPackage { app ->
                if (isLeftOut(listOf(app))) return@forEachPackage
                metrics.skipped(PARENT_USER_DECIDES_KEY)
                settleItems(switches.map { switch -> Item(switch, app.packageName) }, ownCopy = app)
            }
            session.confirm()
        }

        private fun readPushChannels(
            userIds: List<Int>,
            packageNames: Set<String>,
        ): Map<String, List<NotificationChannelDescriptor>> = userIds
            .mapNotNull { id ->
                metrics.read("user $id (push channels)") { settingsGateway.listPushChannels(packageNames, id) }
            }
            .flatMap { it.entries }
            .groupBy({ it.key }, { it.value })
            .mapValues { (_, channels) -> channels.flatten() }

        /**
         * Whether nothing can or should be done for an app, which then is counted as skipped. What is done for one of
         * its [copies] reaches all of them, so a single one whose notifications the user hides holds back the others.
         */
        private fun isLeftOut(copies: List<InstalledAppDescriptor>): Boolean {
            val hiddenKey = NotificationStage.HIDDEN_KEY.takeIf { copies.any { it.hasHiddenNotifications } }
            val reason = session.obstacle ?: hiddenKey
            if (reason == null && UidClassifier.isAppUid(copies.first().uid)) return false
            metrics.skipped(reason)
            return true
        }

        /**
         * Settles an app that has one name for SystemUI, however many [copies] of it there are. [ownCopy] is the one
         * installed for the user of this SystemUI; there is none if only profiles have the app.
         */
        private fun settleApp(
            ownCopy: InstalledAppDescriptor?,
            copies: List<InstalledAppDescriptor>,
            switches: List<NotificationDisplaySwitch>,
            pushChannels: List<NotificationChannelDescriptor>,
        ) {
            if (isLeftOut(copies)) return
            val packageName = copies.first().packageName
            val channelsByCopy = metrics.read("$packageName (channels)") {
                copies.associateWith { copy -> settingsGateway.listChannels(packageName, copy.uid) }
            } ?: return
            val channels = channelsByCopy.values.flatten() + pushChannels
            val channelsThatMatter = channels.groupBy { it.id }.filterValues { sameId ->
                switches.any { switch -> sameId.any(switch::concerns) }
            }
            val coveredIds = channelsThatMatter.keys.take(MAX_CHANNELS_PER_APP)
            // SystemUI stores most switches of a channel under a name that can just as well be that of an app.
            val excludedNames = context.config.scope.excludedPackages
            val takenIds = coveredIds.filterTo(HashSet()) { id -> "${packageName}_$id" in excludedNames }

            if (channels.isEmpty() && !platformGateway.isInternational && copies.any(NotificationStage::mayPost)) {
                metrics.skipped(NO_CHANNELS_YET_KEY)
            }
            if (channels.any { it.isLoweredByHand }) metrics.skipped(LOWERED_BY_HAND_KEY)
            if (channelsThatMatter.size > coveredIds.size) metrics.skipped(TOO_MANY_CHANNELS_KEY)
            if (takenIds.isNotEmpty()) metrics.skipped(NAME_TAKEN_KEY)

            val items = switches.map { switch ->
                // Only the entry for pop-ups says that it belongs to a channel.
                val usableIds = if (switch == NotificationDisplaySwitch.POP_UP) coveredIds else coveredIds - takenIds
                Item(switch, packageName, usableIds.filter { channelsThatMatter.getValue(it).any(switch::concerns) })
            }
            settleItems(items, ownCopy, channelsByCopy.filterValues { it.isNotEmpty() }.keys)
        }

        private fun settleItems(
            items: List<Item>,
            ownCopy: InstalledAppDescriptor?,
            copiesWithChannels: Set<InstalledAppDescriptor> = emptySet(),
        ) {
            for (item in items) {
                if (session.obstacle != null || context.shouldStop()) return
                when (item.switch) {
                    NotificationDisplaySwitch.BADGE -> settleBadge(item, copiesWithChannels)
                    NotificationDisplaySwitch.PERMANENT -> settlePermanent(item, ownCopy)
                    else -> settle(item)
                }
            }
        }

        private fun settle(item: Item) {
            val isOn = session.isOn(item) ?: return
            when {
                isOn -> metrics.clean()
                context.config.dryRun -> metrics.actionable(item.switch.name)
                else -> session.switchOn(item)
            }
        }

        /** Xiaomi's launcher goes by the switch, others go by Android's own setting, so both have to be on. */
        private fun settleBadge(item: Item, copiesWithChannels: Set<InstalledAppDescriptor>) {
            val isOn = session.isOn(item) ?: return
            val barred = metrics.read(item.subject) {
                copiesWithChannels.filterNot { copy -> settingsGateway.isBadgeAllowed(copy.packageName, copy.uid) }
            } ?: return
            when {
                isOn && barred.isEmpty() -> metrics.clean()
                context.config.dryRun -> metrics.actionable(item.switch.name)
                !allowBadge(item, barred) -> Unit // Has been counted as a failure.
                isOn -> metrics.actionable(item.switch.name)
                else -> session.switchOn(item)
            }
        }

        private fun allowBadge(item: Item, barred: List<InstalledAppDescriptor>): Boolean {
            val isWritten = metrics.write(item.subject) {
                barred.forEach { copy -> settingsGateway.allowBadge(copy.packageName, copy.uid) }
            }
            if (!isWritten) return false
            val isAllowed = metrics.read(item.subject) {
                barred.all { copy -> settingsGateway.isBadgeAllowed(copy.packageName, copy.uid) }
            } ?: return false
            if (!isAllowed) metrics.fail("${item.subject} -> Android still bars the badge after the change")
            return isAllowed
        }

        /**
         * SystemUI must not be asked about permanent notifications while their op is not allowed or the app is not
         * installed for its user, because without an entry of its own it answers by switching them off for good. In the
         * first case they count as off, as the next notification of the app would have the same effect. In the second
         * case an audit cannot find out.
         */
        private fun settlePermanent(item: Item, ownCopy: InstalledAppDescriptor?) {
            if (ownCopy == null || !appOpsGateway.isVendorOp(PERMANENT_NOTIFICATIONS_OP)) {
                if (context.config.dryRun) metrics.skipped(PERMANENT_UNVERIFIABLE_KEY) else session.switchOn(item)
                return
            }
            val op = context.appOps.ensureAllowed(PERMANENT_NOTIFICATIONS_OP, ownCopy)
            when (op.status) {
                AppOpModeEnforcer.Status.ALREADY_ALLOWED -> settle(item)
                AppOpModeEnforcer.Status.GRANTED -> session.switchOn(item)
                else -> metrics.record(op, item.packageName, item.switch.name)
            }
        }
    }

    companion object {
        /** Breakdown key for apps on a device whose SystemUI has no such filter. */
        const val NO_FILTER_KEY: String = "NO_HYPEROS_SYSTEM_UI"

        /** Breakdown key for apps left out because SystemUI had failed to answer, which is counted as a failure. */
        const val NO_ANSWER_KEY: String = "NO_ANSWER_FROM_SYSTEM_UI"

        /** Breakdown key for apps left out because SystemUI had kept none of the first changes. */
        const val NO_CHANGE_KEPT_KEY: String = "SYSTEM_UI_KEEPS_NO_CHANGE"

        /** Breakdown key for changes that were cut short or not confirmed because the run ended. */
        const val NOT_CONFIRMED_KEY: String = "CHANGE_NOT_CONFIRMED"

        /** Breakdown key for switches this version of HyperOS does not have. */
        const val NOT_IN_THIS_VERSION_KEY: String = "NOT_IN_THIS_VERSION"

        /** Breakdown key for apps of a profile, most of whose switches are those of the user it belongs to. */
        const val PARENT_USER_DECIDES_KEY: String = "PARENT_USER_DECIDES"

        /** Breakdown key for permanent notifications an audit cannot ask about without switching them off. */
        const val PERMANENT_UNVERIFIABLE_KEY: String = "PERMANENT_UNVERIFIABLE"

        /** Breakdown key for apps that may post but have no channel yet. The first one they create starts filtered. */
        const val NO_CHANNELS_YET_KEY: String = "NO_CHANNELS_YET"

        /** Breakdown key for apps with a channel somebody has turned down by hand. It stays that way. */
        const val LOWERED_BY_HAND_KEY: String = "CHANNEL_LOWERED_BY_HAND"

        /** Breakdown key for apps with more channels than are looked after. */
        const val TOO_MANY_CHANNELS_KEY: String = "TOO_MANY_CHANNELS"

        /** Breakdown key for apps with a channel whose switches SystemUI cannot tell from those of an excluded app. */
        const val NAME_TAKEN_KEY: String = "CHANNEL_SHARED_WITH_EXCLUDED_APP"

        /** Breakdown key for a user who keeps all notifications off the lock screen, whatever its switches say. */
        const val LOCK_SCREEN_OFF_KEY: String = "LOCK_SCREEN_NOTIFICATIONS_OFF"

        /** Some apps create a channel for every chat, and what SystemUI has stored once it never drops again. */
        private const val MAX_CHANNELS_PER_APP: Int = 200

        /** HyperOS's op for permanent notifications, which SystemUI goes by as long as it has no entry for the app. */
        private const val PERMANENT_NOTIFICATIONS_OP: Int = 10026
    }
}
