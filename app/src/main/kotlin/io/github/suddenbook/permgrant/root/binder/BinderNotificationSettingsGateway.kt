package io.github.suddenbook.permgrant.root.binder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.os.DeadObjectException
import android.os.IInterface
import io.github.suddenbook.permgrant.core.HyperOsUsers
import io.github.suddenbook.permgrant.model.NotificationChannelDescriptor
import io.github.suddenbook.permgrant.root.binder.common.BinderServiceLookup
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver.requireMethod
import io.github.suddenbook.permgrant.root.binder.common.SecureSettings
import io.github.suddenbook.permgrant.root.binder.common.unwrapParceledListSlice
import io.github.suddenbook.permgrant.root.gateway.NotificationSettingsGateway
import java.lang.reflect.Method

/**
 * Binder adapter over the services that keep Android's side of the notification settings: INotificationManager for
 * channels and badges, IUserManager for profiles, IPackageManager for the uid of the push service and the settings
 * provider for the lock screen.
 */
class BinderNotificationSettingsGateway(
    private val notificationService: Any = BinderServiceLookup.requireService(
        serviceName = "notification",
        interfaceClassName = "android.app.INotificationManager",
    ),
    private val userManagerService: Any = BinderServiceLookup.requireService(
        serviceName = "user",
        interfaceClassName = "android.os.IUserManager",
    ),
    private val packageManagerService: Any = BinderServiceLookup.requireService(
        serviceName = "package",
        interfaceClassName = "android.content.pm.IPackageManager",
    ),
    private val secureSettings: SecureSettings = SecureSettings(),
) : NotificationSettingsGateway {
    private val intType = Int::class.javaPrimitiveType!!
    private val boolType = Boolean::class.javaPrimitiveType!!

    private val getChannelGroupsMethod by lazy {
        requireMethod(
            notificationService,
            "getNotificationChannelGroupsForPackage",
            String::class.java,
            intType,
            boolType,
        )
    }
    private val canShowBadgeMethod by lazy {
        requireMethod(notificationService, "canShowBadge", String::class.java, intType)
    }
    private val setShowBadgeMethod by lazy {
        requireMethod(notificationService, "setShowBadge", String::class.java, intType, boolType)
    }
    private val getProfileParentMethod by lazy { requireMethod(userManagerService, "getProfileParent", intType) }
    private val getPackageUidMethod by lazy {
        requireMethod(
            packageManagerService,
            "getPackageUid",
            String::class.java,
            Long::class.javaPrimitiveType!!,
            intType,
        )
    }

    // Two getters of a class of the public SDK that are not public themselves.
    private val getUserLockedFieldsMethod =
        ReflectionMethodResolver.findMethodOrNull(NotificationChannel::class.java, "getUserLockedFields")
    private val getOriginalImportanceMethod =
        ReflectionMethodResolver.findMethodOrNull(NotificationChannel::class.java, "getOriginalImportance")

    override fun parentOf(userId: Int): Int? {
        // SystemUI knows the user of the dual apps by its number alone.
        if (userId == HyperOsUsers.DUAL_APPS) return HyperOsUsers.MAIN
        val parent = ReflectionMethodResolver.invokeUnwrapped(getProfileParentMethod, userManagerService, userId)
            ?: return null
        return parent.javaClass.getField("id").getInt(parent)
    }

    override fun listChannels(packageName: String, uid: Int): List<NotificationChannelDescriptor> {
        val channels = readChannels(packageName, uid)
        if (packageName != PUSH_SERVICE_PACKAGE) return channels
        return channels.filterNot { channel -> channel.id.startsWith(PUSH_CHANNEL_PREFIX) }
    }

    override fun listPushChannels(
        packageNames: Set<String>,
        userId: Int,
    ): Map<String, List<NotificationChannelDescriptor>> {
        val uid = ReflectionMethodResolver.invokeUnwrapped(
            getPackageUidMethod,
            packageManagerService,
            PUSH_SERVICE_PACKAGE,
            0L,
            userId,
        ) as Int
        if (uid < 0) return emptyMap()
        val channels = readChannels(PUSH_SERVICE_PACKAGE, uid).filter { it.id.startsWith(PUSH_CHANNEL_PREFIX) }
        return packageNames
            .associateWith { name -> channels.filter { it.id.startsWith("$PUSH_CHANNEL_PREFIX${name}_") } }
            .filterValues { it.isNotEmpty() }
    }

    override fun isBadgeAllowed(packageName: String, uid: Int): Boolean =
        ReflectionMethodResolver.invokeUnwrapped(canShowBadgeMethod, notificationService, packageName, uid) as Boolean

    override fun allowBadge(packageName: String, uid: Int) {
        ReflectionMethodResolver.invokeUnwrapped(setShowBadgeMethod, notificationService, packageName, uid, true)
    }

    /** As long as nobody has touched the setting, the lock screen shows notifications. */
    override fun hidesLockScreenNotifications(userId: Int): Boolean =
        secureSettings.read(LOCK_SCREEN_SETTING, userId) == "0"

    /**
     * Lists the channels that are not deleted. Of the queries Android has, this one never creates an entry for an app
     * it does not know, but it puts all channels of a group into one answer.
     */
    private fun readChannels(packageName: String, uid: Int): List<NotificationChannelDescriptor> {
        val groups = try {
            ReflectionMethodResolver.invokeUnwrapped(
                getChannelGroupsMethod,
                notificationService,
                packageName,
                uid,
                false,
            )
        } catch (failure: DeadObjectException) {
            // An answer that is too large to be delivered looks like the end of the service.
            if (!isAlive(notificationService)) throw failure
            error("$packageName has more channels than fit into one answer")
        } ?: error("INotificationManager.getNotificationChannelGroupsForPackage returned no list")
        return unwrapParceledListSlice(groups).filterIsInstance<NotificationChannelGroup>().flatMap { group ->
            group.channels.filterNot(::isMadeForOneConversation).map { channel -> describe(channel, group.isBlocked) }
        }
    }

    private fun isAlive(service: Any): Boolean = (service as? IInterface)?.asBinder()?.pingBinder() == true

    /**
     * Android copies a channel for a conversation that somebody gives settings of its own. The notifications go on
     * naming the channel it was copied from, so SystemUI never looks for the copy.
     */
    private fun isMadeForOneConversation(channel: NotificationChannel): Boolean =
        channel.conversationId != null && channel.id == "${channel.parentChannelId} : ${channel.conversationId}"

    private fun describe(channel: NotificationChannel, isInBlockedGroup: Boolean) = NotificationChannelDescriptor(
        id = channel.id,
        importance = if (isInBlockedGroup) NotificationManager.IMPORTANCE_NONE else channel.importance,
        hasSound = channel.sound != null,
        vibrates = channel.shouldVibrate(),
        showsLight = channel.shouldShowLights(),
        isLoweredByHand = !isInBlockedGroup && isLoweredByHand(channel),
    )

    /** Android keeps the importance an app asked for at first, and which fields somebody has set by hand since. */
    private fun isLoweredByHand(channel: NotificationChannel): Boolean {
        val setByHand = readHidden(getUserLockedFieldsMethod, channel) ?: return false
        val askedForPopUps = (readHidden(getOriginalImportanceMethod, channel) ?: channel.importance) >=
            NotificationManager.IMPORTANCE_HIGH
        val lostPopUps = askedForPopUps && (setByHand and LOCKED_IMPORTANCE) != 0 &&
            channel.importance in NotificationManager.IMPORTANCE_MIN..NotificationManager.IMPORTANCE_DEFAULT
        val leftLockScreen = (setByHand and LOCKED_VISIBILITY) != 0 &&
            channel.lockscreenVisibility == Notification.VISIBILITY_SECRET
        return lostPopUps || leftLockScreen
    }

    private fun readHidden(getter: Method?, channel: NotificationChannel): Int? =
        getter?.let { ReflectionMethodResolver.invokeUnwrapped(it, channel) as Int }

    private companion object {
        /** Mi Push. It delivers messages for other apps and can post them as notifications in their place. */
        const val PUSH_SERVICE_PACKAGE = "com.xiaomi.xmsf"

        /** Followed by the name of the package a channel is kept for. */
        const val PUSH_CHANNEL_PREFIX = "mipush_"

        /** Bits of NotificationChannel.getUserLockedFields. */
        const val LOCKED_VISIBILITY = 0x2
        const val LOCKED_IMPORTANCE = 0x4

        const val LOCK_SCREEN_SETTING = "lock_screen_show_notifications"
    }
}
