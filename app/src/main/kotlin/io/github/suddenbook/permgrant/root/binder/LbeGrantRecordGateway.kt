package io.github.suddenbook.permgrant.root.binder

import android.net.Uri
import androidx.core.net.toUri
import io.github.suddenbook.permgrant.core.HyperOsUsers
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import io.github.suddenbook.permgrant.root.gateway.GrantRecordGateway
import io.github.suddenbook.permgrant.root.gateway.HyperOsPlatformGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway

/**
 * Reaches the records of HyperOS's permission manager, the app com.lbe.security.miui, through its content provider.
 *
 * Two generations of it are in use. From Android 16 on it numbers its records and answers for each one; before, it
 * kept a table of bit masks and applied a whole row of it with every change. The manifest of the app says which one a
 * device has, the version of HyperOS does not.
 */
class LbeGrantRecordGateway(
    private val packageGateway: PackageGateway,
    private val permissionGateway: PermissionGateway,
    private val platformGateway: HyperOsPlatformGateway,
    private val openProvider: (userId: Int) -> ExternalContentProvider = { userId ->
        ExternalContentProvider(AUTHORITY, userId)
    },
) : GrantRecordGateway, AutoCloseable {
    private class Instance(val provider: ExternalContentProvider, val records: LbeRecords)

    private val instances = HashMap<Int, Instance>()

    override fun availability(userId: Int): GrantRecordGateway.Availability {
        val hostUserId = hostOf(userId)
        val instance = instanceOf(hostUserId)
        if (instance.provider.isPublished()) {
            instance.records.ensureReadable()
            return GrantRecordGateway.Availability.READY
        }
        val isInstalled = packageGateway.getInstalledPackages(hostUserId).any { it.packageName == PACKAGE_NAME }
        return if (isInstalled) {
            GrantRecordGateway.Availability.UNREACHABLE
        } else {
            GrantRecordGateway.Availability.NOT_INSTALLED
        }
    }

    override fun findMissing(app: InstalledAppDescriptor, numbers: Set<Int>): Set<Int>? =
        instanceOf(hostOf(app.userId)).records.findMissing(app, numbers)

    override fun record(app: InstalledAppDescriptor, numbers: Set<Int>): Boolean =
        instanceOf(hostOf(app.userId)).records.record(app, numbers)

    override fun refresh(userId: Int) = instanceOf(hostOf(userId)).records.refresh()

    /** Lets go of the permission managers of all users, and of everything that was learned from them. */
    override fun close() {
        instances.values.forEach { it.provider.close() }
        instances.clear()
    }

    /** Every user has a permission manager of its own, except that the one of the main user looks after dual apps. */
    private fun hostOf(userId: Int): Int = if (userId == HyperOsUsers.DUAL_APPS) HyperOsUsers.MAIN else userId

    private fun instanceOf(hostUserId: Int): Instance = instances.getOrPut(hostUserId) {
        val provider = openProvider(hostUserId)
        val numbersRecords = packageGateway
            .readManifestFlags(PACKAGE_NAME, setOf(NUMBERED_RECORDS_FLAG), hostUserId)
            .isNotEmpty()
        val records = if (numbersRecords) {
            LbeNumberedRecords(provider, packageGateway, permissionGateway)
        } else {
            LbeTableRecords(provider, hostUserId, packageGateway, permissionGateway, platformGateway)
        }
        Instance(provider, records)
    }

    internal companion object {
        const val PACKAGE_NAME: String = "com.lbe.security.miui"
        const val AUTHORITY: String = "com.lbe.security.miui.permmgr"

        private const val NUMBERED_RECORDS_FLAG: String = "supportNewArchitectureVersion"
    }
}

/** The records one permission manager keeps for the users it looks after, in the form of its generation. */
internal interface LbeRecords {
    /** Fails when the records cannot be read at all, so that this is found out once and not for every package. */
    fun ensureReadable() = Unit

    /** Answers [GrantRecordGateway.findMissing]. */
    fun findMissing(app: InstalledAppDescriptor, numbers: Set<Int>): Set<Int>?

    /** Carries out [GrantRecordGateway.record]. */
    fun record(app: InstalledAppDescriptor, numbers: Set<Int>): Boolean

    /** Forgets what was read, so that the next question gets a fresh answer. */
    fun refresh() = Unit

    companion object {
        /** What is written to: one entry per package, by its name. */
        val URI: Uri = "content://${LbeGrantRecordGateway.AUTHORITY}/active".toUri()

        /** Holds the numbers the user allowed as a bit mask, also in the generation that goes by single numbers. */
        const val COLUMN_ALLOWED: String = "userAccept"
        const val COLUMN_USER: String = "userId"
    }
}

/** Whether a package holds a permission at this moment. */
internal fun PackageGateway.isGranted(packageName: String, permission: String, userId: Int): Boolean =
    checkPermission(permission, packageName, userId) == PermissionFlagConstants.PERMISSION_GRANTED

/** Sets Android's own flag that says that a granted permission is what the user decided. */
internal fun PermissionGateway.markAsDecided(app: InstalledAppDescriptor, permission: String) = updatePermissionFlags(
    packageName = app.packageName,
    permissionName = permission,
    flagMask = PermissionFlagConstants.FLAG_PERMISSION_USER_SET,
    flagValues = PermissionFlagConstants.FLAG_PERMISSION_USER_SET,
    userId = app.userId,
)
