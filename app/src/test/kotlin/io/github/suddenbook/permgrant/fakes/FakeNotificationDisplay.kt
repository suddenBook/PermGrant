package io.github.suddenbook.permgrant.fakes

import android.os.DeadObjectException
import io.github.suddenbook.permgrant.core.NotificationDisplaySwitch
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.model.NotificationChannelDescriptor
import io.github.suddenbook.permgrant.root.gateway.NotificationFilterGateway
import io.github.suddenbook.permgrant.root.gateway.NotificationSettingsGateway

/**
 * Notifications on a simulated HyperOS device: a SystemUI with its store for each user, and Android's own settings.
 *
 * SystemUI is modelled by the names under which it stores the switches, so entries get in each other's way here where
 * they would on a device. A change is safe once [letTimePass] was called; a younger one is lost when SystemUI dies.
 */
class FakeNotificationDisplay(private val device: FakeDeviceGateways) :
    NotificationFilterGateway,
    NotificationSettingsGateway {

    /** Every call in order, rendered as "name(arguments)", with a "pause" for each time that was given to SystemUI. */
    val calls: MutableList<String> = ArrayList()

    /** What was asked to change, and what SystemUI changed by itself because it was asked the wrong question. */
    val changes: MutableList<String> = ArrayList()

    /** True models a build for China, where badges and the channels of most apps start switched off. */
    var startsFiltered: Boolean = true

    /** What this version of SystemUI has switches for. */
    var offered: Set<NotificationDisplaySwitch> = NotificationDisplaySwitch.entries.toSet()

    /** Users without a SystemUI that could answer. */
    val usersWithoutSystemUi: MutableSet<Int> = HashSet()

    /** Users whose SystemUI crashes for good as soon as it is asked for a change, and does not come back. */
    val crashingUsers: MutableSet<Int> = HashSet()

    /** SystemUI dies once, at the start of the pause with this number, and comes back with what it had stored. */
    var crashInPause: Int? = null

    /** True models a SystemUI that takes changes only from others. */
    var refusesChanges: Boolean = false

    /** Picks the call during which SystemServer dies. */
    var systemServerDiesAt: (call: String) -> Boolean = { false }

    val parents: MutableMap<Int, Int> = hashMapOf(999 to 0)
    val channels: MutableMap<Pair<Int, String>, List<NotificationChannelDescriptor>> = HashMap()

    /** Channels of the push service by the user it runs for and the package they stand for. */
    val pushChannels: MutableMap<Pair<Int, String>, List<NotificationChannelDescriptor>> = HashMap()

    /** Uid and package of the apps Android does not let have a badge. */
    val barredBadges: MutableSet<Pair<Int, String>> = HashSet()
    val usersWithoutLockScreenNotifications: MutableSet<Int> = HashSet()

    private val stored = HashMap<Pair<Int, String>, Boolean>()
    private val notStoredYet = HashMap<Pair<Int, String>, Boolean>()
    private var pauses = 0

    /** Gives SystemUI the time to store what it has been told. */
    fun letTimePass() {
        calls.add("pause")
        if (++pauses == crashInPause) notStoredYet.clear()
        stored.putAll(notStoredYet)
        notStoredYet.clear()
    }

    /** Switches something off the way a user does it in the settings. */
    fun switchOff(switch: NotificationDisplaySwitch, packageName: String, channelId: String? = null, userId: Int = 0) {
        stored[userId to nameOf(switch, packageName, channelId)] = false
    }

    override fun switchesOf(userId: Int): Set<NotificationDisplaySwitch> {
        observe("switchesOf($userId)")
        return if (userId in usersWithoutSystemUi) emptySet() else offered
    }

    override fun isOn(
        switch: NotificationDisplaySwitch,
        packageName: String,
        channelId: String?,
        userId: Int,
    ): Boolean {
        observe("isOn($switch, ${label(packageName, channelId)}, $userId)")
        failIfGone(userId)
        if (switch == NotificationDisplaySwitch.PERMANENT) return isPermanentOn(packageName, userId)
        val startsOn = switch != NotificationDisplaySwitch.BADGE || !startsFiltered
        val isOnForApp = lookUp(userId, nameOf(switch, packageName, null)) ?: startsOn
        if (!isOnForApp || channelId == null) return isOnForApp
        return lookUp(userId, nameOf(switch, packageName, channelId)) ?: !startsFiltered
    }

    override fun switchOn(switch: NotificationDisplaySwitch, packageName: String, channelId: String?, userId: Int) {
        val change = "$switch ${label(packageName, channelId)} $userId"
        observe("switchOn($switch, ${label(packageName, channelId)}, $userId)")
        failIfGone(userId)
        check(userId !in crashingUsers) { "the provider of user $userId died twice in a row" }
        changes.add(change)
        if (!refusesChanges) notStoredYet[userId to nameOf(switch, packageName, channelId)] = true
    }

    override fun release(userId: Int) {
        calls.add("release($userId)")
    }

    override fun parentOf(userId: Int): Int? = parents[userId]

    override fun listChannels(packageName: String, uid: Int): List<NotificationChannelDescriptor> {
        observe("listChannels($packageName, $uid)")
        return channels[uid to packageName].orEmpty()
    }

    override fun listPushChannels(
        packageNames: Set<String>,
        userId: Int,
    ): Map<String, List<NotificationChannelDescriptor>> {
        observe("listPushChannels($userId)")
        return packageNames.associateWith { pushChannels[userId to it].orEmpty() }.filterValues { it.isNotEmpty() }
    }

    override fun isBadgeAllowed(packageName: String, uid: Int): Boolean {
        observe("isBadgeAllowed($packageName, $uid)")
        // Some versions of Android create an entry for an app they do not know yet.
        if (channels[uid to packageName].isNullOrEmpty()) changes.add("Android creates an entry for $packageName $uid")
        return uid to packageName !in barredBadges
    }

    override fun allowBadge(packageName: String, uid: Int) {
        observe("allowBadge($packageName, $uid)")
        changes.add("badge $packageName $uid")
        barredBadges.remove(uid to packageName)
    }

    override fun hidesLockScreenNotifications(userId: Int): Boolean = userId in usersWithoutLockScreenNotifications

    /** Goes by the op as long as nothing is stored, and stores "off" for good when the op does not say yes. */
    private fun isPermanentOn(packageName: String, userId: Int): Boolean {
        val name = userId to nameOf(NotificationDisplaySwitch.PERMANENT, packageName, null)
        lookUp(name.first, name.second)?.let { return it }
        val app = device.packagesByUser[userId].orEmpty().firstOrNull { it.packageName == packageName }
        val mode = app?.let { device.pkgOpModes[Triple(PERMANENT_NOTIFICATIONS_OP, it.uid, packageName)] ?: 0 }
        if (mode == PermissionFlagConstants.MODE_ALLOWED) return true
        changes.add("SystemUI switches permanent notifications off for $packageName $userId")
        notStoredYet[name] = false
        return false
    }

    private fun observe(call: String) {
        val isTheEnd = systemServerDiesAt(call)
        calls.add(call)
        if (isTheEnd) throw DeadObjectException()
    }

    private fun lookUp(userId: Int, name: String): Boolean? = notStoredYet[userId to name] ?: stored[userId to name]

    private fun failIfGone(userId: Int) =
        check(userId !in usersWithoutSystemUi) { "the provider of user $userId is not available" }

    private fun label(packageName: String, channelId: String?): String =
        if (channelId == null) packageName else "$packageName/$channelId"

    private fun nameOf(switch: NotificationDisplaySwitch, packageName: String, channelId: String?): String {
        // The default channel of old apps has no entry of its own.
        val owner = if (channelId == null || channelId == "miscellaneous") packageName else "${packageName}_$channelId"
        return when (switch) {
            NotificationDisplaySwitch.POP_UP -> if (owner == packageName) owner else "${owner}_channel_flag"
            NotificationDisplaySwitch.LOCK_SCREEN -> "${owner}_keyguard"
            NotificationDisplaySwitch.BADGE -> "${owner}_message"
            NotificationDisplaySwitch.SPOTLIGHT -> "${owner}_focus"
            NotificationDisplaySwitch.PERMANENT -> "${owner}_ongoing"
            NotificationDisplaySwitch.SOUND -> "${owner}_sound"
            NotificationDisplaySwitch.VIBRATION -> "${owner}_vibrate"
            NotificationDisplaySwitch.LIGHT -> "${owner}_led"
        }
    }

    private companion object {
        const val PERMANENT_NOTIFICATIONS_OP = 10026
    }
}
