package io.github.suddenbook.permgrant.root.binder

import android.os.Bundle
import io.github.suddenbook.permgrant.core.NotificationDisplaySwitch
import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import io.github.suddenbook.permgrant.root.gateway.NotificationFilterGateway

/**
 * Reads and sets the filter through the content provider SystemUI has for the settings pages of HyperOS.
 *
 * The provider gives an empty answer to a request it does not know, to one it refuses and to one it has carried out.
 * An answer without the value that was asked for therefore means that this version does not have the switch.
 */
class SystemUiNotificationFilterGateway(
    private val openProvider: (userId: Int) -> ExternalContentProvider = { userId ->
        ExternalContentProvider(AUTHORITY, userId)
    },
) : NotificationFilterGateway {
    private val providers = HashMap<Int, ExternalContentProvider>()

    override fun switchesOf(userId: Int): Set<NotificationDisplaySwitch> {
        if (!providerOf(userId).isPublished()) return emptySet()
        // Every version has the switch for permanent notifications, and a question about it can turn it off.
        return NotificationDisplaySwitch.entries.filterTo(LinkedHashSet()) { switch ->
            switch == NotificationDisplaySwitch.PERMANENT || read(switch, SYSTEM_UI_PACKAGE, null, userId) != null
        }
    }

    override fun isOn(
        switch: NotificationDisplaySwitch,
        packageName: String,
        channelId: String?,
        userId: Int,
    ): Boolean = read(switch, packageName, channelId, userId)
        ?: error("SystemUI of user $userId did not answer '${accessTo(switch).getter}' for $packageName")

    override fun switchOn(switch: NotificationDisplaySwitch, packageName: String, channelId: String?, userId: Int) {
        val access = accessTo(switch)
        val request = requestFor(packageName, channelId).apply { putBoolean(access.valueName, true) }
        providerOf(userId).call(access.setter, request)
    }

    override fun release(userId: Int) {
        providers.remove(userId)?.close()
    }

    private fun read(
        switch: NotificationDisplaySwitch,
        packageName: String,
        channelId: String?,
        userId: Int,
    ): Boolean? {
        val access = accessTo(switch)
        val answer = providerOf(userId).call(access.getter, requestFor(packageName, channelId))
        return answer?.takeIf { it.containsKey(access.valueName) }?.getBoolean(access.valueName)
    }

    private fun requestFor(packageName: String, channelId: String?) = Bundle().apply {
        putString(KEY_PACKAGE, packageName)
        if (channelId != null) putString(KEY_CHANNEL, channelId)
    }

    private fun providerOf(userId: Int): ExternalContentProvider =
        providers.getOrPut(userId) { openProvider(userId) }

    /** The methods for one switch, and the name its value has in the answer to one and in the request to the other. */
    private class Access(val getter: String, val setter: String, val valueName: String)

    private fun accessTo(switch: NotificationDisplaySwitch): Access = when (switch) {
        NotificationDisplaySwitch.POP_UP -> Access("canFloat", "setFloat", "canShowFloat")
        NotificationDisplaySwitch.LOCK_SCREEN -> Access("canShowOnKeyguard", "setShowOnKeyguard", "canShowOnKeyguard")
        NotificationDisplaySwitch.BADGE -> Access("canShowBadge", "setShowBadge", "canShowBadge")
        NotificationDisplaySwitch.SPOTLIGHT -> Access("canShowFocus", "setShowFocus", "canShowFocus")
        NotificationDisplaySwitch.PERMANENT -> Access("canShowOngoing", "setShowOngoing", "canShowOngoing")
        NotificationDisplaySwitch.SOUND -> Access("canSound", "setSound", "canSound")
        NotificationDisplaySwitch.VIBRATION -> Access("canVibrate", "setVibrate", "canVibrate")
        NotificationDisplaySwitch.LIGHT -> Access("canLights", "setLights", "canLights")
    }

    private companion object {
        const val AUTHORITY = "statusbar.notification"
        const val KEY_PACKAGE = "package"
        const val KEY_CHANNEL = "channel_id"

        /** Stands in for an app where only the presence of a switch is of interest. */
        const val SYSTEM_UI_PACKAGE = "com.android.systemui"
    }
}
