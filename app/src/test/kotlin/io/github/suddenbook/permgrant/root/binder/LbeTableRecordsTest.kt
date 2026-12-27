package io.github.suddenbook.permgrant.root.binder

import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteException
import android.net.Uri
import io.github.suddenbook.permgrant.core.HyperOsRuntimePermissions
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.fakes.FakeProviderHost
import io.github.suddenbook.permgrant.fakes.FakeRemoteProvider
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import java.util.concurrent.CountDownLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies the contract with the permission manager up to Android 15, whose stand-in applies whole rows and revokes
 * what they leave out: Nothing an app holds may get lost, and a record counts only once its row has been applied.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LbeTableRecordsTest {
    private val device = FakeDeviceGateways()
    private val permissionManager = PermissionManagerStub(device)
    private val host = FakeProviderHost { _, _ -> permissionManager }
    private val gateway = LbeGrantRecordGateway(device, device, device) { userId ->
        ExternalContentProvider("com.lbe.security.miui.permmgr", userId, host.activityManager)
    }

    @Test
    fun changesARowOnceAndKeepsWhatItSaysAboutEverythingElse() {
        val app = install(app("com.example.chat", CAMERA, CONTACTS), 12, 14, 31, 52, 55, 56)
        hold(app, CAMERA, CONTACTS)
        val row = permissionManager.rows.single()
        row.set("userForeground", 12, 31)
        row.set("userPrompt", 14, 52)
        row.set("userReject", 55, 56)

        // Number 19 is not managed for this app.
        assertEquals(setOf(14, 31, 56), gateway.findMissing(app, setOf(12, 14, 19, 31, 56)))
        gateway.record(app, setOf(12, 14, 19, 31, 56))

        assertEquals(listOf("com.example.chat userId=0"), permissionManager.changes)
        assertEquals(bits(14, 31, 56), row["userAccept"])
        assertEquals(bits(12), row["userForeground"])
        assertEquals(bits(52), row["userPrompt"])
        assertEquals(bits(55), row["userReject"])

        permissionManager.applyRows()
        gateway.refresh(0)
        assertEquals(emptySet<Int>(), gateway.findMissing(app, setOf(12, 14, 19, 31, 56)))
        assertEquals(setOf(CAMERA, CONTACTS), heldBy(app))
    }

    @Test
    fun countsARecordOnlyOnceItsRowOrALaterOneHasBeenApplied() {
        val first = install(app("com.example.first", CAMERA), 12)
        val leftOut = install(app("com.example.left.out", CAMERA), 12)
        val flagless = install(app("com.example.flagless"), 14)
        val last = install(app("com.example.last", CAMERA, CONTACTS), 12, 31)
        val numbers = linkedMapOf(first to setOf(12), leftOut to setOf(12), flagless to setOf(14), last to setOf(12, 31))
        hold(first, CAMERA)
        hold(leftOut, CAMERA)
        hold(last, CAMERA, CONTACTS)
        permissionManager.leavesOut.add(leftOut.packageName)
        numbers.forEach { (app, wanted) -> gateway.record(app, wanted) }
        fun missing() = numbers.also { gateway.refresh(0) }.map { (app, wanted) -> gateway.findMissing(app, wanted) }

        assertEquals(numbers.values.toList(), missing())
        permissionManager.applyRows(count = 1)
        assertEquals(listOf(emptySet<Int>(), setOf(12), setOf(14), setOf(12, 31)), missing())
        // The next one shows no sign of its own, and yet its turn is over once the last one shows its sign.
        permissionManager.applyRows()
        assertEquals(List(numbers.size) { emptySet<Int>() }, missing())
    }

    @Test
    fun doesNotTakeAnEarlierStateOfARowForTheOneItChanged() {
        for (clearsFlags in listOf(false, true)) {
            permissionManager.clearsFlagsOfTheRevoked = clearsFlags
            val app = install(app("com.example.chat.$clearsFlags", CAMERA, CONTACTS), 12, 31, 56)
            hold(app, CAMERA, CONTACTS)
            // The user allowed the contacts long ago. Now the Security app sees a switch being opened and records it.
            permissionManager.rows.last().set("userAccept", 31)
            permissionManager.allowByItself(app, 56)

            gateway.record(app, setOf(12, 31, 56))
            permissionManager.applyRows(count = 1)
            gateway.refresh(0)

            assertEquals("the state without the camera takes it back", setOf(CONTACTS), heldBy(app))
            assertEquals(setOf(12, 31, 56), gateway.findMissing(app, setOf(12, 31, 56)))

            permissionManager.applyRows()
            gateway.refresh(0)
            assertEquals(setOf(CAMERA, CONTACTS), heldBy(app))
            assertEquals(emptySet<Int>(), gateway.findMissing(app, setOf(12, 31, 56)))
        }
    }

    @Test
    fun takesTheTableAtItsWordForAnAppWhoseRowIsNeverApplied() {
        val skipped = install(app("com.example.skipped", CAMERA), 12)
        hold(skipped, CAMERA)
        assertTrue(gateway.record(skipped, setOf(12)))
        gateway.refresh(0)
        assertEquals(setOf(12), gateway.findMissing(skipped, setOf(12)))

        // There will be no other sign this time.
        assertFalse(gateway.record(skipped, setOf(12)))
        gateway.refresh(0)

        assertEquals(emptySet<Int>(), gateway.findMissing(skipped, setOf(12)))
        assertEquals(2, permissionManager.changes.size)
    }

    @Test
    fun readsVersionsWithoutAUserColumnAndWithNumbersThatWereJoined() {
        permissionManager.keepsUsers = false
        val app = install(app("com.example.sms", RECEIVE_SMS, WRITE_CALENDAR), 14, 24, 28)
        hold(app, RECEIVE_SMS, WRITE_CALENDAR)

        assertEquals(setOf(7, 14, 23), gateway.findMissing(app, setOf(7, 14, 23)))
        gateway.record(app, setOf(7, 14, 23))
        permissionManager.applyRows()
        gateway.refresh(0)

        assertEquals(listOf("com.example.sms null"), permissionManager.changes)
        assertEquals(bits(14, 24, 28), permissionManager.rows.single()["userAccept"])
        assertEquals(emptySet<Int>(), gateway.findMissing(app, setOf(7, 14, 23)))
        assertEquals(setOf(RECEIVE_SMS, WRITE_CALENDAR), heldBy(app))
    }

    @Test
    fun settlesForWhileTheAppIsOpenOnlyWhereTheAppHasNoMore() {
        val app = install(app("com.example.maps", FINE_LOCATION, BACKGROUND_LOCATION, CAMERA, CONTACTS), 5, 12, 31)
        hold(app, FINE_LOCATION, CAMERA, CONTACTS)
        permissionManager.rows.single().set("userForeground", 5, 12, 31)

        assertEquals(setOf(31), gateway.findMissing(app, setOf(5, 12, 31)))
        hold(app, BACKGROUND_LOCATION)
        assertEquals(setOf(5, 31), gateway.findMissing(app, setOf(5, 12, 31)))
    }

    @Test
    fun recordsNoMoreThanTheHalfOfAPermissionThatTheAppHolds() {
        val app = install(app("com.example.maps", FINE_LOCATION, BACKGROUND_LOCATION, CAMERA), 5, 12)
        hold(app, FINE_LOCATION, CAMERA)

        gateway.record(app, setOf(5, 12))
        permissionManager.applyRows()
        gateway.refresh(0)

        val row = permissionManager.rows.single()
        assertEquals(bits(12), row["userAccept"])
        assertEquals(bits(5), row["userForeground"])
        assertEquals(emptySet<Int>(), gateway.findMissing(app, setOf(5, 12)))
        assertEquals(setOf(FINE_LOCATION, CAMERA), heldBy(app))

        // With the other half the record has to grow.
        hold(app, BACKGROUND_LOCATION)
        assertEquals(setOf(5), gateway.findMissing(app, setOf(5, 12)))
        gateway.record(app, setOf(5, 12))
        permissionManager.applyRows()

        assertEquals(bits(5, 12), row["userAccept"])
        assertEquals(0L, row["userForeground"])
        assertEquals(setOf(FINE_LOCATION, BACKGROUND_LOCATION, CAMERA), heldBy(app))
    }

    @Test
    fun recordsBothHalvesWhenOnlyTheOtherCopyOfAnAppHoldsThem() {
        val original = install(app("com.example.maps", FINE_LOCATION, BACKGROUND_LOCATION), 5)
        val copy = install(original.copy(userId = 999, uid = 99_910_300), 5)
        hold(original, FINE_LOCATION)
        hold(copy, FINE_LOCATION, BACKGROUND_LOCATION)

        gateway.record(original, setOf(5))
        permissionManager.applyRows()

        assertEquals(listOf(bits(5), bits(5)), permissionManager.rows.map { it["userAccept"] })
        assertTrue(BACKGROUND_LOCATION in heldBy(copy))
    }

    @Test
    fun missesNoRecordOfAWifiSwitchThatIsOpenByDefaultButMissesOneThatIsNot() {
        val app = install(app("com.example.wifi"), 21, 56)
        assertEquals(setOf(21, 56), gateway.findMissing(app, setOf(21, 56)))

        permissionManager.rows.single().set("suggestAccept", 21, 56)
        gateway.refresh(0)
        assertEquals(setOf(56), gateway.findMissing(app, setOf(21, 56)))

        permissionManager.rows.single().set("userReject", 21)
        gateway.refresh(0)
        assertEquals(setOf(21, 56), gateway.findMissing(app, setOf(21, 56)))
    }

    @Test
    fun changesTheRowsOfADualAppAndItsOriginalTogetherWithoutLosingWhatEitherHolds() {
        val original = install(app("com.example.chat", CAMERA, CONTACTS), 12, 14, 31)
        val copy = install(original.copy(userId = 999, uid = 99_910_300), 12, 14, 31)
        hold(original, CAMERA)
        hold(copy, CONTACTS)

        gateway.record(original, setOf(12, 14))
        assertEquals(listOf("com.example.chat userId=0", "com.example.chat userId=999"), permissionManager.changes)
        permissionManager.applyRows()
        gateway.refresh(999)

        assertTrue(CAMERA in heldBy(original))
        assertTrue(CONTACTS in heldBy(copy))
        assertEquals(emptySet<Int>(), gateway.findMissing(original, setOf(12, 14)))
        assertEquals(emptySet<Int>(), gateway.findMissing(copy, setOf(14, 31)))

        // One stale row is enough for both to lose the grant, so it counts as missing for both.
        permissionManager.rows.last()["userAccept"] = 0L
        gateway.refresh(0)
        assertEquals(setOf(12, 14), gateway.findMissing(original, setOf(12, 14)))
        assertEquals(listOf("get com.lbe.security.miui.permmgr 0"), host.calls)
    }

    @Test
    fun leavesTheRowOfTheOtherCopyAloneWhereDualAppsAreKeptApart() {
        device.manifestFlags["com.miui.securitycenter"] = setOf("miui.supportMultiUserPermission")
        val original = install(app("com.example.chat", CAMERA), 12)
        val copy = install(original.copy(userId = 999, uid = 99_910_300), 12)
        hold(original, CAMERA)
        hold(copy, CAMERA)

        gateway.record(original, setOf(12))

        assertEquals(listOf("com.example.chat userId=0"), permissionManager.changes)
        assertEquals(setOf(12), gateway.findMissing(copy, setOf(12)))
    }

    @Test
    fun knowsNothingAboutPackagesWithoutARowOfTheirOwn() {
        val app = install(app("com.example.chat"), 14)
        val removed = install(app("com.example.removed"), 14)
        permissionManager.rows.last().isInstalled = false

        assertNull(gateway.findMissing(app("com.example.unknown"), setOf(14)))
        assertNull(gateway.findMissing(removed, setOf(14)))
        assertNull(gateway.findMissing(app.copy(userId = 999, uid = 99_910_300), setOf(14)))
        assertThrows(IllegalStateException::class.java) { gateway.record(removed, setOf(14)) }
    }

    @Test
    fun touchesNoFlagWhereNothingIsAppliedOrNothingWouldClearIt() {
        device.isInternational = true
        val international = install(app("com.example.global", CAMERA), 12, 14)
        hold(international, CAMERA)
        val showsWhenDone = ArrayList<Boolean>()
        showsWhenDone += gateway.record(international, setOf(14))
        device.isInternational = false

        val system = install(app("com.miui.gallery", CAMERA).copy(isSystemApp = true), 12)
        val old = install(app("com.example.old", CAMERA).copy(targetSdkVersion = 22), 12)
        val shared = install(app("com.example.shared", CAMERA).copy(hasDedicatedUid = false), 12)
        val notifying = install(app("com.example.notes", POST_NOTIFICATIONS), 15)
        for (app in listOf(system, old, shared)) {
            hold(app, CAMERA)
            showsWhenDone += gateway.record(app, setOf(12))
        }
        hold(notifying, POST_NOTIFICATIONS)
        showsWhenDone += gateway.record(notifying, setOf(15))
        device.permissionLayerSuspended = true
        val suspended = install(app("com.example.suspended", CAMERA), 12)
        hold(suspended, CAMERA)
        showsWhenDone += gateway.record(suspended, setOf(12))

        assertEquals(emptyList<String>(), device.mutatingCalls)
        assertEquals(List(6) { false }, showsWhenDone)
        // Without a sign to wait for, the table is all there is.
        gateway.refresh(0)
        assertEquals(emptySet<Int>(), gateway.findMissing(international, setOf(14)))
        assertEquals(emptySet<Int>(), gateway.findMissing(notifying, setOf(15)))
    }

    @Test
    fun givesUpForGoodOnAPermissionManagerThatLeavesTheQuestionOpen() {
        val answerLater = CountDownLatch(1)
        permissionManager.beforeAnswer = { answerLater.await() }
        val app = install(app("com.example.chat"), 14)
        val provider = ExternalContentProvider("com.lbe.security.miui.permmgr", 0, host.activityManager)
        val records = LbeTableRecords(provider, hostUserId = 0, device, device, device, readLimitMs = 50L)

        val first = assertThrows(IllegalStateException::class.java) { records.ensureReadable() }
        val second = assertThrows(IllegalStateException::class.java) { records.findMissing(app, setOf(14)) }

        assertEquals("The permission manager has not answered. It may still be busy with its own start", first.message)
        assertEquals(first.message, second.message)
        assertEquals(1, permissionManager.questions)
        answerLater.countDown()
    }

    /** Installs an app and gives it a row for which the given numbers are managed. */
    private fun install(app: InstalledAppDescriptor, vararg managed: Int): InstalledAppDescriptor {
        device.packagesByUser.getOrPut(app.userId) { ArrayList() }.add(app)
        permissionManager.rows.add(PermissionManagerStub.Row(app).apply { set("permMask", *managed) })
        return app
    }

    private fun hold(app: InstalledAppDescriptor, vararg permissions: String) {
        permissions.mapTo(device.grantedPermissions) { Triple(app.userId, app.packageName, it) }
    }

    private fun heldBy(app: InstalledAppDescriptor): Set<String> =
        app.requestedPermissions.filterTo(HashSet()) { Triple(app.userId, app.packageName, it) in device.grantedPermissions }

    private fun app(packageName: String, vararg permissions: String) = InstalledAppDescriptor(
        packageName = packageName,
        userId = 0,
        uid = 10_300,
        isSystemApp = false,
        targetSdkVersion = 34,
        requestedPermissions = permissions.toList(),
        hasDedicatedUid = true,
    )

    /** A table that is applied row by row, at a time of its own, and revokes every permission a row does not allow. */
    private class PermissionManagerStub(private val device: FakeDeviceGateways) : FakeRemoteProvider() {
        class Row(val app: InstalledAppDescriptor, private val masks: HashMap<String, Long> = HashMap()) {
            var isInstalled = true

            operator fun get(column: String): Long = masks[column] ?: 0L
            operator fun set(column: String, mask: Long) = masks.set(column, mask)
            fun set(column: String, vararg numbers: Int) = masks.set(column, bits(*numbers))
            fun copy() = Row(app, HashMap(masks))
        }

        val rows = ArrayList<Row>()
        val changes = ArrayList<String>()

        /** The rows still to be applied, each as it was when it was changed. */
        private val waiting = ArrayDeque<Row>()

        /** Packages whose rows are passed over when their turn comes. */
        val leavesOut = HashSet<String>()

        /** Whether the flag of a permission is cleared when it is revoked too, which differs between versions. */
        var clearsFlagsOfTheRevoked = false
        var keepsUsers = true
        var beforeAnswer: () -> Unit = {}

        @Volatile
        var questions = 0

        override fun onQuery(uri: Uri, columns: List<String>?, selection: String?): Cursor {
            questions++
            beforeAnswer()
            val userColumn = if (keepsUsers) listOf("userId") else emptyList()
            val cursor = MatrixCursor((listOf("pkgName", "present") + MASKS + userColumn).toTypedArray())
            for (row in matching(uri, selection)) {
                val user: List<Any> = if (keepsUsers) listOf(row.app.userId) else emptyList()
                val installed = if (row.isInstalled) 1 else 0
                cursor.addRow(listOf(row.app.packageName, installed) + MASKS.map(row::get) + user)
            }
            return cursor
        }

        override fun onUpdate(uri: Uri, values: ContentValues, selection: String?): Int {
            changes.add("${uri.lastPathSegment} $selection")
            val changed = matching(uri, selection)
            for (row in changed) {
                values.keySet().forEach { column -> row[column] = values.get(column) as Long }
                waiting.add(row.copy())
            }
            return changed.size
        }

        /** Records a single number, as other apps of the system ask for it. */
        fun allowByItself(app: InstalledAppDescriptor, number: Int) {
            val row = rows.single { it.app == app }
            row["userAccept"] = row["userAccept"] or bits(number)
            waiting.add(row.copy())
        }

        /** Without a word about users in the selection, only the main user's rows are handed out. */
        private fun matching(uri: Uri, selection: String?): List<Row> {
            if (selection != null && !keepsUsers) throw SQLiteException("no such column: userId")
            return rows.filter { row ->
                val isRightPackage = uri.lastPathSegment == "active" || uri.lastPathSegment == row.app.packageName
                isRightPackage && when (selection) {
                    null -> row.app.userId == 0
                    "userId>=0" -> true
                    else -> selection == "userId=${row.app.userId}"
                }
            }
        }

        fun applyRows(count: Int = waiting.size) = repeat(count) {
            val row = waiting.removeFirst()
            if (row.app.packageName in leavesOut) return@repeat
            for (permission in row.app.requestedPermissions) {
                val number = HyperOsRuntimePermissions.RECORD_NUMBERS[permission] ?: continue
                val bit = listOf(bits(number), if (number == 7) bits(28) else 0L, if (number == 23) bits(24) else 0L)
                    .firstOrNull { it and row["permMask"] != 0L } ?: continue
                val key = Triple(row.app.userId, row.app.packageName, permission)
                val isAllowed = bit and (row["userAccept"] or row["userForeground"]) != 0L
                if (isAllowed) device.grantedPermissions.add(key) else device.grantedPermissions.remove(key)
                if (isAllowed || clearsFlagsOfTheRevoked) {
                    val flags = device.permissionFlags[key] ?: 0
                    device.permissionFlags[key] = flags and PermissionFlagConstants.FLAG_PERMISSION_USER_SET.inv()
                }
            }
            if (BACKGROUND_LOCATION in row.app.requestedPermissions) {
                val key = Triple(row.app.userId, row.app.packageName, BACKGROUND_LOCATION)
                val isUnlimited = bits(5) and row["userAccept"] != 0L
                if (isUnlimited) device.grantedPermissions.add(key) else device.grantedPermissions.remove(key)
            }
        }

        private companion object {
            val MASKS =
                listOf("permMask", "suggestAccept", "userAccept", "userForeground", "userPrompt", "userReject")
        }
    }

    private companion object {
        const val CAMERA = "android.permission.CAMERA"
        const val CONTACTS = "android.permission.READ_CONTACTS"
        const val FINE_LOCATION = "android.permission.ACCESS_FINE_LOCATION"
        const val BACKGROUND_LOCATION = "android.permission.ACCESS_BACKGROUND_LOCATION"
        const val RECEIVE_SMS = "android.permission.RECEIVE_SMS"
        const val WRITE_CALENDAR = "android.permission.WRITE_CALENDAR"
        const val POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"

        fun bits(vararg numbers: Int): Long = numbers.fold(0L) { mask, number -> mask or (1L shl number) }
    }
}
