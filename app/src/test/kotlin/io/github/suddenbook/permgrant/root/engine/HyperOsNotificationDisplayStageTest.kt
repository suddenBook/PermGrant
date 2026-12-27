package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.NotificationDisplaySwitch
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.fakes.FakeNotificationDisplay
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.NotificationChannelDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageToggleConfig
import io.github.suddenbook.permgrant.model.StageUserMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Runs the stage against a simulated SystemUI: what it lifts and what it leaves alone, for whom, at which pace, and
 * what the report says when SystemUI does not play along.
 */
class HyperOsNotificationDisplayStageTest {
    private val device = FakeDeviceGateways().apply {
        vendorOps[PERMANENT_NOTIFICATIONS_OP] = PermissionFlagConstants.MODE_ALLOWED
    }
    private val display = FakeNotificationDisplay(device)
    private var sdkInt = 36
    private var stages = StageToggleConfig()
    private var scope = GrantScopeConfig()
    private var cancellation = RunCancellation()

    @Test
    fun liftsWhatTheChannelsOfAnAppAskForAndNothingElse() {
        install("com.example.chat", MESSAGES, GROUPS, STATUS, MINIMAL, BLOCKED)

        val audit = audit().single()
        assertEquals(
            mapOf("POP_UP" to 1, "LOCK_SCREEN" to 1, "BADGE" to 1, "SOUND" to 1, "VIBRATION" to 1),
            audit.breakdownByKey,
        )
        assertEquals("spotlight and permanent notifications are on from the start", 2, audit.alreadyCleanCount)
        assertEquals(emptyList<String>(), display.changes + device.mutatingCalls)

        val grant = grant().single()
        assertEquals(audit.breakdownByKey, grant.breakdownByKey)
        assertEquals(audit.alreadyCleanCount, grant.alreadyCleanCount)
        assertEquals(
            listOf(
                "POP_UP com.example.chat/messages 0",
                "LOCK_SCREEN com.example.chat/messages 0",
                "LOCK_SCREEN com.example.chat/groups 0",
                "LOCK_SCREEN com.example.chat/status 0",
                "BADGE com.example.chat 0",
                "SOUND com.example.chat/messages 0",
                "SOUND com.example.chat/groups 0",
                "VIBRATION com.example.chat/messages 0",
                "VIBRATION com.example.chat/groups 0",
            ),
            display.changes,
        )

        assertEquals(StageUserMetrics(userId = 0, packagesEvaluated = 1, alreadyCleanCount = 7), audit().single())
    }

    @Test
    fun aLaterRunOnlyTouchesTheChannelsCreatedSince() {
        val chat = install("com.example.chat", MESSAGES)
        grant()
        display.changes.clear()

        display.channels[chat.uid to chat.packageName] = listOf(MESSAGES, GROUPS)
        val grant = grant().single()

        assertEquals(mapOf("LOCK_SCREEN" to 1, "SOUND" to 1, "VIBRATION" to 1), grant.breakdownByKey)
        assertEquals(
            listOf("LOCK_SCREEN", "SOUND", "VIBRATION").map { "$it com.example.chat/groups 0" },
            display.changes,
        )
    }

    @Test
    fun bringsBackWhatWasSwitchedOffForAnAppAsAWholeAndForTheSingleChannelOfAnOldApp() {
        display.startsFiltered = false
        install("com.example.chat", MESSAGES, GROUPS)
        display.switchOff(NotificationDisplaySwitch.LOCK_SCREEN, "com.example.chat")
        install("com.example.old", NotificationChannelDescriptor("miscellaneous", importance = -1000))
        display.switchOff(NotificationDisplaySwitch.POP_UP, "com.example.old")

        val grant = grant().single()

        assertEquals(mapOf("LOCK_SCREEN" to 1, "POP_UP" to 1), grant.breakdownByKey)
        assertEquals(listOf("LOCK_SCREEN com.example.chat 0", "POP_UP com.example.old 0"), display.changes)
    }

    @Test
    fun neverAsksAQuestionThatSwitchesPermanentNotificationsOff() {
        val denied = install("com.example.denied")
        device.pkgOpModes[Triple(PERMANENT_NOTIFICATIONS_OP, denied.uid, denied.packageName)] =
            PermissionFlagConstants.MODE_IGNORED
        install("com.example.workonly", userId = WORK_PROFILE)
        display.parents[WORK_PROFILE] = 0

        val audit = audit().first()
        assertEquals(1, audit.breakdownByKey["PERMANENT"])
        assertEquals(1, audit.breakdownByKey[HyperOsNotificationDisplayStage.PERMANENT_UNVERIFIABLE_KEY])
        assertEquals(emptyList<String>(), display.changes + device.mutatingCalls)

        assertEquals(2, grant().first().breakdownByKey["PERMANENT"])
        assertEquals(listOf("setMode(10026, ${denied.uid}, com.example.denied, 0)"), device.mutatingCalls)
        assertEquals(
            listOf("PERMANENT com.example.denied 0", "PERMANENT com.example.workonly 0"),
            display.changes.filter { "PERMANENT" in it || "SystemUI" in it },
        )

        val afterwards = audit().first()
        assertEquals(0, afterwards.actionableCount)
        assertEquals(1, afterwards.breakdownByKey[HyperOsNotificationDisplayStage.PERMANENT_UNVERIFIABLE_KEY])

        // From Android 17 on the profile itself decides, where the app is installed and can be asked about.
        sdkInt = 37
        assertEquals(null, audit().first().breakdownByKey[HyperOsNotificationDisplayStage.PERMANENT_UNVERIFIABLE_KEY])
        assertTrue("isOn(PERMANENT, com.example.workonly, 10)" in display.calls)

        // Without the op there is no way to tell whether the question would do harm.
        device.vendorOps.clear()
        display.calls.clear()
        assertEquals(1, audit().first().breakdownByKey[HyperOsNotificationDisplayStage.PERMANENT_UNVERIFIABLE_KEY])
        assertTrue(display.calls.none { it.startsWith("isOn(PERMANENT") })
    }

    @Test
    fun settlesTheAppsOfAProfileWithTheUserItBelongsTo() {
        display.parents[WORK_PROFILE] = 0
        install("com.example.chat", MESSAGES)
        install("com.example.chat", GROUPS, userId = DUAL_APPS)
        install("com.example.workonly", STATUS, userId = WORK_PROFILE)
        install("com.example.chat", MESSAGES, userId = SECOND_SPACE)

        val grant = grant().associateBy { it.userId }

        assertEquals(
            mapOf(
                "POP_UP" to setOf("com.example.chat/messages 0", "com.example.chat/messages 11"),
                "LOCK_SCREEN" to setOf(
                    "com.example.chat/messages 0",
                    "com.example.chat/groups 0",
                    "com.example.workonly/status 0",
                    "com.example.chat/messages 11",
                ),
                "BADGE" to setOf("com.example.chat 0", "com.example.workonly 0", "com.example.chat 11"),
            ),
            display.changes.groupBy({ it.substringBefore(' ') }, { it.substringAfter(' ') })
                .mapValues { it.value.toSet() }
                .filterKeys { it in setOf("POP_UP", "LOCK_SCREEN", "BADGE") },
        )
        for (profile in listOf(WORK_PROFILE, DUAL_APPS)) {
            val metrics = grant.getValue(profile)
            assertEquals(mapOf(HyperOsNotificationDisplayStage.PARENT_USER_DECIDES_KEY to 1), metrics.breakdownByKey)
            assertEquals("the spotlight is its own", 1, metrics.alreadyCleanCount)
        }
        assertEquals(0, audit().sumOf { it.actionableCount })
    }

    @Test
    fun leavesTheSpotlightToEachProfileAndFromAndroid17OnPermanentNotificationsToo() {
        install("com.example.chat", MESSAGES)
        install("com.example.chat", MESSAGES, userId = DUAL_APPS)
        display.switchOff(NotificationDisplaySwitch.SPOTLIGHT, "com.example.chat", userId = DUAL_APPS)
        display.switchOff(NotificationDisplaySwitch.PERMANENT, "com.example.chat", userId = DUAL_APPS)

        assertEquals(1, audit().last().actionableCount)
        sdkInt = 37
        assertEquals(setOf("PARENT_USER_DECIDES", "SPOTLIGHT", "PERMANENT"), grant().last().breakdownByKey.keys)

        assertEquals(
            setOf("SPOTLIGHT com.example.chat 999", "PERMANENT com.example.chat 999"),
            display.changes.filterTo(HashSet()) { it.endsWith(" 999") },
        )
        // The SystemUI of a profile only runs for as long as it is held.
        assertEquals("release(999)", display.calls.last())
    }

    @Test
    fun givesSystemUiAPauseAfterEveryFiftyChangesAndCountsWhatIsStillThereAfterwards() {
        repeat(40) { index -> install("com.example.app$index", MESSAGES) }

        val grant = grant().single()

        assertEquals(200, grant.actionableCount)
        val changesBetweenPauses = display.calls.joinToString("\n").split("pause")
            .map { stretch -> stretch.lines().count { it.startsWith("switchOn(") } }
        assertEquals(listOf(50, 50, 50, 50, 0), changesBetweenPauses)
    }

    @Test
    fun countsChangesASystemUiLostInACrashAsFailedAndGoesOn() {
        repeat(40) { index -> install("com.example.app$index", MESSAGES) }
        display.crashInPause = 2

        val grant = grant().single()

        assertEquals(50, grant.failedCount)
        assertEquals(150, grant.actionableCount)
        assertEquals("com.example.app10 | POP_UP -> still off after the change", grant.errorSamples.first())
        assertEquals(50, grant().single().actionableCount)
        assertEquals(0, audit().single().actionableCount)
    }

    @Test
    fun givesUpOnASystemUiThatKeepsNothingOfTheFirstBatch() {
        repeat(40) { index -> install("com.example.app$index", MESSAGES) }
        display.refusesChanges = true

        val grant = grant().single()

        assertEquals(50, display.changes.size)
        assertEquals(50, grant.failedCount)
        assertEquals(0, grant.actionableCount)
        assertEquals(mapOf(HyperOsNotificationDisplayStage.NO_CHANGE_KEPT_KEY to 30), grant.breakdownByKey)
    }

    @Test
    fun leavesASystemUiAloneThatStaysAwayAndGoesOnWithTheNextUser() {
        repeat(3) { index -> install("com.example.app$index", MESSAGES) }
        install("com.example.chat", MESSAGES, userId = SECOND_SPACE)
        display.crashingUsers.add(0)

        val (main, second) = grant()

        assertEquals(1, main.failedCount)
        assertEquals(2, main.breakdownByKey[HyperOsNotificationDisplayStage.NO_ANSWER_KEY])
        assertEquals(1, display.calls.count { it.startsWith("switchOn(") && it.endsWith(", 0)") })
        assertEquals(5, second.actionableCount)
        assertEquals(0, second.failedCount)
    }

    @Test
    fun tellsASystemUiWithoutAFilterFromOneThatDoesNotStart() {
        install("com.example.chat", MESSAGES)
        install("com.example.chat", MESSAGES, userId = SECOND_SPACE)

        display.usersWithoutSystemUi.add(SECOND_SPACE)
        val second = grant().last()
        assertEquals(1, second.failedCount)
        assertEquals(mapOf(HyperOsNotificationDisplayStage.NO_ANSWER_KEY to 1), second.breakdownByKey)

        display.usersWithoutSystemUi.add(0)
        for (user in grant()) {
            assertEquals(0, user.failedCount)
            assertEquals(mapOf(HyperOsNotificationDisplayStage.NO_FILTER_KEY to 1), user.breakdownByKey)
        }
    }

    @Test
    fun reportsASwitchAnOlderVersionLacksOnceAndDoesNotStartAProfilesSystemUiForIt() {
        repeat(3) { index -> install("com.example.app$index", MESSAGES) }
        install("com.example.app0", MESSAGES, userId = DUAL_APPS)
        display.offered -= NotificationDisplaySwitch.SPOTLIGHT

        val audit = audit()

        assertEquals(1, audit.first().breakdownByKey[HyperOsNotificationDisplayStage.NOT_IN_THIS_VERSION_KEY])
        assertTrue(display.calls.none { "SPOTLIGHT" in it || it == "switchesOf(999)" })
    }

    @Test
    fun leavesSoundVibrationAndLightAloneWhereTheyAreNotWantedOrHaveNoEffect() {
        install("com.example.chat", MESSAGES.copy(showsLight = true), GROUPS)

        stages = stages.copy(includeNotificationSounds = false)
        assertEquals(setOf("POP_UP", "LOCK_SCREEN", "BADGE"), grant().single().breakdownByKey.keys)
        stages = stages.copy(includeNotificationSounds = true)
        assertEquals(setOf("SOUND", "VIBRATION"), grant().single().breakdownByKey.keys)
        sdkInt = 35
        display.changes.clear()
        assertEquals(setOf("LIGHT"), grant().single().breakdownByKey.keys)
        assertEquals(listOf("LIGHT com.example.chat/messages 0"), display.changes)
    }

    @Test
    fun treatsWhatThePushServiceKeepsForAnAppAsChannelsOfTheApp() {
        install("com.example.news")
        display.pushChannels[0 to "com.example.news"] = listOf(STATUS.copy(id = "mipush_com.example.news_1"))

        grant()

        assertEquals(
            listOf("LOCK_SCREEN com.example.news/mipush_com.example.news_1 0", "BADGE com.example.news 0"),
            display.changes,
        )
    }

    @Test
    fun saysWhatItLeavesAloneAndWhy() {
        val postNotifications = PermissionFlagConstants.PERMISSION_POST_NOTIFICATIONS
        install("com.example.never.opened", permission = postNotifications)
        install("com.example.theme")
        install("com.example.lowered", STATUS.copy(isLoweredByHand = true))
        install("com.example.crowded", *Array(201) { STATUS.copy(id = "chat$it") })
        install("com.example.app", STATUS.copy(id = "pro"), MESSAGES)
        scope = GrantScopeConfig(excludedPackages = setOf("com.example.app_pro"))
        display.usersWithoutLockScreenNotifications.add(0)

        val notes = grant().single().breakdownByKey - SWITCH_NAMES

        assertEquals(
            mapOf(
                HyperOsNotificationDisplayStage.NO_CHANNELS_YET_KEY to 1,
                HyperOsNotificationDisplayStage.LOWERED_BY_HAND_KEY to 1,
                HyperOsNotificationDisplayStage.TOO_MANY_CHANNELS_KEY to 1,
                HyperOsNotificationDisplayStage.NAME_TAKEN_KEY to 1,
                HyperOsNotificationDisplayStage.LOCK_SCREEN_OFF_KEY to 1,
            ),
            notes,
        )
        assertEquals(200, display.changes.count { it.startsWith("LOCK_SCREEN com.example.crowded/") })
        assertTrue(display.changes.none { "com.example.app/pro" in it })
        assertTrue("LOCK_SCREEN com.example.app/messages 0" in display.changes)

        device.isInternational = true
        assertEquals(null, audit().single().breakdownByKey[HyperOsNotificationDisplayStage.NO_CHANNELS_YET_KEY])
    }

    @Test
    fun leavesAnAppAloneAsSoonAsOneCopyOfItHidesItsNotifications() {
        install("com.example.bank", MESSAGES)
        install("com.example.chat", MESSAGES)
        install("com.example.chat", MESSAGES, userId = DUAL_APPS)
        hideNotificationsOf("com.example.bank", userId = 0)
        hideNotificationsOf("com.example.chat", userId = DUAL_APPS)

        val hidden = mapOf(NotificationStage.HIDDEN_KEY to 2)
        assertEquals(listOf(hidden, mapOf(NotificationStage.HIDDEN_KEY to 1)), grant().map { it.breakdownByKey })
        assertEquals(emptyList<String>(), display.changes)
        assertTrue(display.calls.none { it.startsWith("isOn(") })
    }

    @Test
    fun allowsTheBadgeOnAndroidsSideTooButDoesNotAskAboutAppsAndroidDoesNotKnowYet() {
        val chat = install("com.example.chat", MESSAGES)
        install("com.example.never.opened")
        display.barredBadges.add(chat.uid to chat.packageName)
        display.startsFiltered = false

        assertEquals(mapOf("BADGE" to 1), audit().single().breakdownByKey)
        assertEquals(emptyList<String>(), display.changes)
        assertEquals(mapOf("BADGE" to 1), grant().single().breakdownByKey)
        assertEquals(listOf("badge com.example.chat ${chat.uid}"), display.changes)
    }

    @Test
    fun stopsInTheMiddleOfAnAppAndStillReportsWhatItHadChanged() {
        install("com.example.chat", MESSAGES)
        install("com.example.crowded", *Array(60) { MESSAGES.copy(id = "chat$it") })
        cancellation = RunCancellation { display.changes.size >= 20 }

        val grant = grant().single()

        assertEquals(20, display.changes.size)
        assertEquals(5, grant.actionableCount)
        assertEquals(mapOf(HyperOsNotificationDisplayStage.NOT_CONFIRMED_KEY to 1), grant.breakdownByKey - SWITCH_NAMES)
    }

    @Test
    fun reportsTheChangesItCouldNotConfirmBecauseSystemServerDied() {
        repeat(2) { index -> install("com.example.app$index", MESSAGES) }
        // The first question after the pause is answered, the second one is not.
        display.systemServerDiesAt = { display.calls.takeLast(2).firstOrNull() == "pause" }

        val abort = assertThrows(RunAbortedException::class.java) { grant() }

        val metrics = abort.partialStage!!.perUserMetrics.single()
        assertEquals(mapOf(HyperOsNotificationDisplayStage.NOT_CONFIRMED_KEY to 10), metrics.breakdownByKey)
        assertEquals(0, metrics.actionableCount + metrics.failedCount)
    }

    @Test
    fun anAuditOfALargeDeviceStaysWithinThirtyQuestionsPerApp() {
        val channels = listOf(MESSAGES, MESSAGES, GROUPS, GROUPS, GROUPS, GROUPS, STATUS, MINIMAL)
            .mapIndexed { index, channel -> channel.copy(id = "channel$index") }
        repeat(300) { index -> install("com.example.app$index", *channels.toTypedArray()) }

        audit()
        val firstTime = display.calls.size + device.calls.size
        display.startsFiltered = false
        display.calls.clear()
        device.calls.clear()
        audit()
        val settled = display.calls.size + device.calls.size

        assertTrue("$firstTime calls while everything is off", firstTime < 300 * 11)
        assertTrue("$settled calls once everything is on", settled < 300 * 30)
    }

    private fun audit(): List<StageUserMetrics> = run(dryRun = true)

    private fun grant(): List<StageUserMetrics> = run(dryRun = false)

    private fun run(dryRun: Boolean): List<StageUserMetrics> =
        HyperOsNotificationDisplayStage(display, display, device, device, sdkInt, pause = { display.letTimePass() })
            .execute(
                device.stageContext(RunConfiguration(scope, stages, dryRun), cancellation = cancellation),
            ) { _, _, _ -> }
            .perUserMetrics

    /** Installs an app that has created the given channels. A package has the same app id for every user. */
    private fun install(
        packageName: String,
        vararg channels: NotificationChannelDescriptor,
        userId: Int = 0,
        permission: String? = null,
    ): InstalledAppDescriptor {
        val known = device.packagesByUser.values.flatten().associate { it.packageName to it.uid % 100_000 }
        val app = InstalledAppDescriptor(
            packageName = packageName,
            userId = userId,
            uid = userId * 100_000 + (known[packageName] ?: (10_300 + known.size)),
            isSystemApp = false,
            targetSdkVersion = 36,
            requestedPermissions = listOfNotNull(permission),
        )
        device.packagesByUser.getOrPut(userId) { ArrayList() }.add(app)
        if (channels.isNotEmpty()) display.channels[app.uid to packageName] = channels.toList()
        return app
    }

    private fun hideNotificationsOf(packageName: String, userId: Int) =
        device.packagesByUser.getValue(userId).replaceAll { app ->
            if (app.packageName == packageName) app.copy(hasHiddenNotifications = true) else app
        }

    private companion object {
        const val PERMANENT_NOTIFICATIONS_OP = 10026
        const val WORK_PROFILE = 10
        const val SECOND_SPACE = 11
        const val DUAL_APPS = 999

        val SWITCH_NAMES = NotificationDisplaySwitch.entries.map { it.name }.toSet()

        /** Channels in the order of what they ask for: everything, a sound, a place in the list, and hardly that. */
        val MESSAGES = NotificationChannelDescriptor("messages", importance = 4, hasSound = true, vibrates = true)
        val GROUPS = NotificationChannelDescriptor("groups", importance = 3, hasSound = true)
        val STATUS = NotificationChannelDescriptor("status", importance = 2)
        val MINIMAL = NotificationChannelDescriptor("minimal", importance = 1)
        val BLOCKED = NotificationChannelDescriptor("blocked", importance = 0, hasSound = true, vibrates = true)
    }
}
