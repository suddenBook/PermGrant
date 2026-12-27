package io.github.suddenbook.permgrant.root.binder

import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Build
import io.github.suddenbook.permgrant.core.HyperOsRuntimePermissions
import io.github.suddenbook.permgrant.core.HyperOsUsers
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import io.github.suddenbook.permgrant.root.gateway.HyperOsPlatformGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The records up to Android 15: a table with a row per package, which holds the user's decisions as bit masks.
 *
 * Changing a row does more than to record. The permission manager then applies the whole row, and what nobody has
 * decided it turns off, on builds for China runtime permissions too. A row is therefore changed in one go that carries
 * everything the app holds.
 *
 * It applies the rows later, one after the other. Builds for China clear the flag USER_SET of each permission they
 * allow while doing so. That flag is set right before a row is changed: Once it is gone, the row has been applied, and
 * so has every row before it. International builds leave runtime permissions alone, so there is no flag to watch and
 * the table alone counts.
 *
 * What waits for its turn is a row as it was when it was changed. The Security app changes rows too, as soon as it sees
 * certain switches being opened, so states of a row can be waiting that leave out what an app holds. They take that
 * back, until the row with everything on it returns it. A permission that is gone is therefore no sign that the row
 * that was changed here has had its turn.
 */
internal class LbeTableRecords(
    private val provider: ExternalContentProvider,
    private val hostUserId: Int,
    private val packageGateway: PackageGateway,
    private val permissionGateway: PermissionGateway,
    private val platformGateway: HyperOsPlatformGateway,
    private val readLimitMs: Long = READ_LIMIT_MS,
) : LbeRecords {
    private class Row(
        val packageName: String,
        /** Null in versions in which a package and its dual app share a row. */
        val userId: Int?,
        val managed: Long,
        val allowed: Long,
        val allowedWhileOpen: Long,
        val ask: Long,
        val denied: Long,
        val allowedByDefault: Long,
    )

    /** One installation of a package. */
    private data class Copy(val packageName: String, val userId: Int)

    private var table: Map<String, List<Row>>? = null
    private var hasUserColumn = false
    private var isStuck = false

    /** The rows still to be applied in the order they were changed, each with the permissions that will show it. */
    private val inProgress = LinkedHashMap<Copy, List<String>>()

    /** Whether a dual app and its original have rows of their own that do not affect each other. */
    private val keepsDualAppsApart: Boolean by lazy {
        !platformGateway.isInternational &&
            packageGateway.readManifestFlags(SECURITY_APP, setOf(DUAL_APPS_APART_FLAG), hostUserId).isNotEmpty()
    }

    override fun ensureReadable() {
        readTable()
    }

    /** What was requested counts as missing until it has been applied, because only then nothing is taken back anymore. */
    override fun findMissing(app: InstalledAppDescriptor, numbers: Set<Int>): Set<Int>? {
        val rows = rowsOf(app, readTable()[app.packageName].orEmpty()) ?: return null
        val isInProgress = Copy(app.packageName, app.userId) in inProgress
        return numbers.filterTo(LinkedHashSet()) { number ->
            rows.any { row -> bitOf(number, row) != 0L && (isInProgress || !isOnRecord(number, app, row)) }
        }
    }

    /**
     * Changes the rows of an app. They are read once more right before, because the permission manager and the user
     * change them as well, and a change replaces what they hold.
     */
    override fun record(app: InstalledAppDescriptor, numbers: Set<Int>): Boolean {
        val uri = Uri.withAppendedPath(LbeRecords.URI, app.packageName)
        val rows = checkNotNull(rowsOf(app, read(uri))) { "HyperOS has no record of ${app.packageName}" }
        val everything = numbers + numbersOfOtherCopy(app, rows)
        val whileOpen = numbersHeldWhileOpen(app, rows)
        val copy = Copy(app.packageName, app.userId)
        // Changed again while there is still no sign of the first time: A few apps are left out when rows are applied,
        // so for them the table has to do.
        val witnesses = if (copy in inProgress) emptyList() else witnessesOf(app, everything, rows)
        witnesses.forEach { permission -> permissionGateway.markAsDecided(app, permission) }
        for (row in rows) change(uri, row, app, everything, whileOpen)
        inProgress.remove(copy)
        inProgress[copy] = witnesses
        return witnesses.isNotEmpty()
    }

    override fun refresh() {
        table = null
    }

    /** Picks the rows that decide about an app; null when the app itself has none. */
    private fun rowsOf(app: InstalledAppDescriptor, rows: List<Row>): List<Row>? {
        if (rows.none { it.userId == null || it.userId == app.userId }) return null
        return rows.filter { row -> row.userId == null || row.userId == app.userId || sharesDecisions(app, row.userId) }
    }

    /** Without rows that are kept apart, the row that is applied last decides for a dual app and its original. */
    private fun sharesDecisions(app: InstalledAppDescriptor, otherUserId: Int): Boolean =
        app.userId in MAIN_AND_DUAL_APPS && otherUserId in MAIN_AND_DUAL_APPS && !keepsDualAppsApart

    /** Names the user of the other copy of an app where changing the rows of this one decides about both. */
    private fun userOfOtherCopy(app: InstalledAppDescriptor, rows: List<Row>): Int? {
        val isShared = app.userId in MAIN_AND_DUAL_APPS && (rows.size > 1 || rows.single().userId == null)
        return if (isShared) MAIN_AND_DUAL_APPS.first { it != app.userId } else null
    }

    /** Numbers of what the other copy of an app holds, so that a decision about both takes nothing from it. */
    private fun numbersOfOtherCopy(app: InstalledAppDescriptor, rows: List<Row>): Set<Int> {
        if (platformGateway.isInternational) return emptySet()
        val otherUserId = userOfOtherCopy(app, rows) ?: return emptySet()
        return app.requestedPermissions
            .filter { permission ->
                permission in NUMBERS && packageGateway.isGranted(app.packageName, permission, otherUserId)
            }
            .mapTo(HashSet()) { permission -> NUMBERS.getValue(permission) }
    }

    /**
     * Numbers of the permissions Android splits in two, where the app asks for both halves and no copy of it holds more
     * than the one for the time it is open. Allowed without that limit, HyperOS would grant the other half as well.
     */
    private fun numbersHeldWhileOpen(app: InstalledAppDescriptor, rows: List<Row>): Set<Int> {
        val userIds = listOfNotNull(app.userId, userOfOtherCopy(app, rows))
        return BACKGROUND_PERMISSIONS.filterValues { permission ->
            permission in app.requestedPermissions &&
                userIds.none { userId -> packageGateway.isGranted(app.packageName, permission, userId) }
        }.keys
    }

    /**
     * Finds the bit a number has in a row; 0 when the permission manager does not manage it for the app. Early versions
     * have one bit for receiving and reading messages and one for reading and writing the calendar.
     */
    private fun bitOf(number: Int, row: Row): Long {
        val bit = (1L shl number) and row.managed
        if (bit != 0L) return bit
        return (1L shl (NUMBERS_ONCE_JOINED[number] ?: return 0L)) and row.managed
    }

    private fun isOnRecord(number: Int, app: InstalledAppDescriptor, row: Row): Boolean {
        val bit = bitOf(number, row)
        if (bit and row.allowed != 0L) return true
        if (bit and row.allowedWhileOpen != 0L) return isLimitedToOpenApps(number, app, row)
        return number in FORGOTTEN_NUMBERS && bit and (row.ask or row.denied) == 0L && bit and row.allowedByDefault != 0L
    }

    /** Whether an app has no more than the time it is open anyway, so that a record of that much is complete. */
    private fun isLimitedToOpenApps(number: Int, app: InstalledAppDescriptor, row: Row): Boolean {
        if (number in LIMITED_NUMBERS) return true
        val backgroundPermission = BACKGROUND_PERMISSIONS[number] ?: return false
        return !packageGateway.isGranted(app.packageName, backgroundPermission, row.userId ?: app.userId)
    }

    /** Allows [numbers] in a row, those in [whileOpen] for the time the app is open. */
    private fun change(uri: Uri, row: Row, app: InstalledAppDescriptor, numbers: Set<Int>, whileOpen: Set<Int>) {
        fun maskOf(numbers: Collection<Int>) = numbers.fold(0L) { mask, number -> mask or bitOf(number, row) }

        val missing = numbers.filterNot { number -> isOnRecord(number, app, row) }
        val (limited, unlimited) = missing.partition { number -> number in whileOpen }
        val untouched = maskOf(missing).inv()
        val changedRows = provider.update(
            uri = uri,
            values = ContentValues().apply {
                put(LbeRecords.COLUMN_ALLOWED, row.allowed or maskOf(unlimited))
                put(COLUMN_ALLOWED_WHILE_OPEN, (row.allowedWhileOpen and untouched) or maskOf(limited))
                put(COLUMN_ASK, row.ask and untouched)
                put(COLUMN_DENIED, row.denied and untouched)
            },
            selection = row.userId?.let { userId -> "${LbeRecords.COLUMN_USER}=$userId" },
        )
        check(changedRows > 0) { "HyperOS has no record of ${row.packageName}" }
    }

    /**
     * Picks the permissions whose flag shows that the rows were applied. They have to be the app's own: with a shared
     * uid the flag is shared too, and the row of another package would clear it early.
     */
    private fun witnessesOf(app: InstalledAppDescriptor, numbers: Set<Int>, rows: List<Row>): List<String> {
        val isApplied = !platformGateway.isInternational && !platformGateway.isPermissionLayerSuspended()
        val clearsFlags = !app.isSystemApp && app.targetSdkVersion >= Build.VERSION_CODES.M
        if (!isApplied || !clearsFlags || !app.hasDedicatedUid) return emptyList()
        return app.requestedPermissions.filter { permission ->
            val number = NUMBERS[permission]
            number in numbers && permission !in UNRELIABLE_WITNESSES &&
                rows.any { row -> bitOf(checkNotNull(number), row) != 0L } &&
                packageGateway.isGranted(app.packageName, permission, app.userId)
        }
    }

    /** Takes off the list what has been applied. Rows without a witness are done with the next one that has some. */
    private fun settle() {
        val changes = inProgress.entries.map { (copy, witnesses) -> copy to witnesses }
        val lastApplied = changes.indexOfLast { (copy, witnesses) ->
            witnesses.isNotEmpty() && witnesses.all { permission -> isAllowedByRow(copy, permission) }
        }
        changes.take(lastApplied + 1).forEach { (copy) -> inProgress.remove(copy) }
        if (inProgress.values.all { it.isEmpty() }) inProgress.clear()
    }

    private fun readTable(): Map<String, List<Row>> = table ?: run {
        settle()
        read(LbeRecords.URI).groupBy { it.packageName }.also { table = it }
    }

    /** Reads rows of every user. Where rows carry a user at all, others than the main user's have to be asked for. */
    private fun read(uri: Uri): List<Row> {
        if (!hasUserColumn) {
            val rows = query(uri, selection = null)
            if (rows.none { it.userId != null }) return rows
            hasUserColumn = true
        }
        return query(uri, selection = "${LbeRecords.COLUMN_USER}>=0")
    }

    /**
     * Queries with a time limit, because the permission manager leaves the question open for as long as it is busy with
     * its own start, and on a device that is not set up for good. After that it is not asked again.
     */
    private fun query(uri: Uri, selection: String?): List<Row> {
        check(!isStuck) { STUCK_MESSAGE }
        val answer = FutureTask { provider.query(uri, selection = selection, readRow = ::readRow) }
        Thread(answer, "permission-manager-query").apply { isDaemon = true }.start()
        val rows = try {
            answer.get(readLimitMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            isStuck = true
            error(STUCK_MESSAGE)
        } catch (failure: ExecutionException) {
            throw failure.cause ?: failure
        }
        return rows.filterNotNull()
    }

    /** Reads a row; null for a package that is no longer installed. */
    private fun readRow(cursor: Cursor): Row? {
        fun read(column: String): Long = cursor.getLong(cursor.getColumnIndexOrThrow(column))
        if (read(COLUMN_INSTALLED) == 0L) return null
        val userColumn = cursor.getColumnIndex(LbeRecords.COLUMN_USER)
        return Row(
            packageName = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_PACKAGE)),
            userId = if (userColumn >= 0) cursor.getInt(userColumn) else null,
            managed = read(COLUMN_MANAGED),
            allowed = read(LbeRecords.COLUMN_ALLOWED),
            allowedWhileOpen = read(COLUMN_ALLOWED_WHILE_OPEN),
            ask = read(COLUMN_ASK),
            denied = read(COLUMN_DENIED),
            allowedByDefault = read(COLUMN_ALLOWED_BY_DEFAULT),
        )
    }

    /** Whether a witness is granted and has lost its flag. A row without it can take the flag away as well. */
    private fun isAllowedByRow(copy: Copy, permission: String): Boolean =
        packageGateway.isGranted(copy.packageName, permission, copy.userId) &&
            permissionGateway.getPermissionFlags(copy.packageName, permission, copy.userId) and
            PermissionFlagConstants.FLAG_PERMISSION_USER_SET == 0

    private companion object {
        const val COLUMN_PACKAGE = "pkgName"
        const val COLUMN_INSTALLED = "present"
        const val COLUMN_MANAGED = "permMask"
        const val COLUMN_ALLOWED_WHILE_OPEN = "userForeground"
        const val COLUMN_ASK = "userPrompt"
        const val COLUMN_DENIED = "userReject"
        const val COLUMN_ALLOWED_BY_DEFAULT = "suggestAccept"

        /** The Security app says whether dual apps are kept apart, and the permission manager asks it too. */
        const val SECURITY_APP = "com.miui.securitycenter"
        const val DUAL_APPS_APART_FLAG = "miui.supportMultiUserPermission"
        val MAIN_AND_DUAL_APPS: Set<Int> = setOf(HyperOsUsers.MAIN, HyperOsUsers.DUAL_APPS)

        val NUMBERS: Map<String, Int> = HyperOsRuntimePermissions.RECORD_NUMBERS

        /** Numbers that early versions join with another one. */
        val NUMBERS_ONCE_JOINED: Map<Int, Int> = mapOf(7 to 28, 23 to 24)

        /** Camera, microphone and reading the clipboard. No app gets more of them than the time it is open. */
        val LIMITED_NUMBERS: Set<Int> = setOf(12, 17, 38)

        /** Location and body sensors, which Android splits into two permissions. */
        val BACKGROUND_PERMISSIONS: Map<Int, String> = mapOf(
            5 to "android.permission.ACCESS_BACKGROUND_LOCATION",
            46 to "android.permission.BODY_SENSORS_BACKGROUND",
        )

        /** Switching Wi-Fi and Bluetooth. Most versions forget these at a restart, and then their default counts. */
        val FORGOTTEN_NUMBERS: Set<Int> = setOf(21, 22)

        /** Permissions some versions allow without a trace in the flags. */
        val UNRELIABLE_WITNESSES: Set<String> = setOf(
            PermissionFlagConstants.PERMISSION_POST_NOTIFICATIONS,
            "android.permission.RECEIVE_MMS",
        )

        const val READ_LIMIT_MS = 30_000L
        const val STUCK_MESSAGE = "The permission manager has not answered. It may still be busy with its own start"
    }
}
