package io.github.suddenbook.permgrant.root.binder

import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import io.github.suddenbook.permgrant.core.HyperOsRuntimePermissions
import io.github.suddenbook.permgrant.core.HyperOsUsers
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway

/**
 * The records from Android 16 on. Each has a number and is asked for by itself, and a new one takes nothing back.
 *
 * For a runtime permission Android's own flag USER_SET is enough, because the permission manager takes it for the
 * user's decision too. For a switch it needs a request, which it carries out later and drops without an error when it
 * has no use for it.
 */
internal class LbeNumberedRecords(
    private val provider: ExternalContentProvider,
    private val packageGateway: PackageGateway,
    private val permissionGateway: PermissionGateway,
) : LbeRecords {
    /** The user and package of every app something was requested for. */
    private val requested = HashSet<Pair<Int, String>>()

    /** What the permission manager has no use for, by user and package. */
    private val useless = HashMap<Pair<Int, String>, Set<Int>>()

    private val packagesOfMainUser: Set<String> by lazy {
        packageGateway.getInstalledPackages(HyperOsUsers.MAIN).mapTo(HashSet()) { it.packageName }
    }

    /**
     * Asks for each number. A dual app without its original is not looked after, because the permission manager looks
     * up every app in the main user.
     */
    override fun findMissing(app: InstalledAppDescriptor, numbers: Set<Int>): Set<Int>? {
        if (app.userId == HyperOsUsers.DUAL_APPS && app.packageName !in packagesOfMainUser) return null
        val needless = useless[keyOf(app)].orEmpty() + KEPT_WITHOUT_RECORD
        return numbers.filterTo(LinkedHashSet()) { number ->
            number !in needless && !ask(METHOD_IS_RECORDED, app, number)
        }
    }

    /**
     * Records what is missing. When something is still missing after an earlier request, the permission manager is asked
     * whether the app has a use for it at all. That question can turn switches off which the app declines in its
     * manifest, so it is asked here and never where only reading is expected.
     *
     * There is always a sign that it is done: A switch is on record once its request has been carried out, and with the
     * flag of a permission nothing else changes.
     */
    override fun record(app: InstalledAppDescriptor, numbers: Set<Int>): Boolean {
        var missing = findMissing(app, numbers).orEmpty()
        if (!requested.add(keyOf(app))) {
            val (inUse, notInUse) = missing.partition { number -> ask(METHOD_IS_IN_USE, app, number) }
            useless.merge(keyOf(app), notInUse.toSet()) { known, more -> known + more }
            missing = inUse.toSet()
        }
        var switches = 0L
        for (number in missing) {
            val permissions = app.requestedPermissions.filter { permission ->
                HyperOsRuntimePermissions.RECORD_NUMBERS[permission] == number &&
                    packageGateway.isGranted(app.packageName, permission, app.userId)
            }
            permissions.forEach { permission -> permissionGateway.markAsDecided(app, permission) }
            if (permissions.isEmpty() && number !in PERMISSION_NUMBERS) switches = switches or (1L shl number)
        }
        if (switches != 0L) {
            provider.update(
                uri = Uri.withAppendedPath(LbeRecords.URI, app.packageName),
                values = ContentValues().apply {
                    put(LbeRecords.COLUMN_ALLOWED, switches)
                    put(LbeRecords.COLUMN_USER, app.userId)
                },
            )
        }
        return true
    }

    private fun ask(method: String, app: InstalledAppDescriptor, number: Int): Boolean {
        val answer = provider.call(
            method = method,
            extras = Bundle().apply {
                putString(EXTRA_PACKAGE, app.packageName)
                putLong(EXTRA_NUMBER, number.toLong())
                putInt(EXTRA_USER, app.userId)
            },
        )
        check(answer != null && answer.containsKey(RESULT)) { "The permission manager does not answer method $method" }
        return answer.getBoolean(RESULT)
    }

    private fun keyOf(app: InstalledAppDescriptor): Pair<Int, String> = app.userId to app.packageName

    private companion object {
        const val METHOD_IS_RECORDED = "23"
        const val METHOD_IS_IN_USE = "24"
        const val EXTRA_PACKAGE = "extra_package"
        const val EXTRA_NUMBER = "extra_permissionId"
        const val EXTRA_USER = "extra_user_id"
        const val RESULT = "extra_data"

        /**
         * The blurred location and the hidden folders. Not every version knows a record for them, and one that does not
         * says no for ever. Only a rule from Xiaomi closes them again.
         */
        val KEPT_WITHOUT_RECORD: Set<Int> = setOf(33, 35, 36)

        /** Numbers that stand for a permission and nothing else, so that without the permission there is no record. */
        val PERMISSION_NUMBERS: Set<Int> = HyperOsRuntimePermissions.RECORD_NUMBERS
            .filterKeys { permission -> permission !in HyperOsRuntimePermissions.ENFORCING_OPS }
            .values
            .toSet()
    }
}
