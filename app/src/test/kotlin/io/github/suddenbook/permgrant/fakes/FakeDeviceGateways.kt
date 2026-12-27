package io.github.suddenbook.permgrant.fakes

import io.github.suddenbook.permgrant.core.HyperOsRuntimePermissions
import io.github.suddenbook.permgrant.core.HyperOsSwitches
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.core.resolvePermissionDerivedOps
import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor
import io.github.suddenbook.permgrant.root.engine.RunCancellation
import io.github.suddenbook.permgrant.root.engine.StageExecutionContext
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.AppOpsPersistenceGateway
import io.github.suddenbook.permgrant.root.gateway.BatteryStrategyGateway
import io.github.suddenbook.permgrant.root.gateway.DeviceIdleGateway
import io.github.suddenbook.permgrant.root.gateway.EnhancedConfirmationGateway
import io.github.suddenbook.permgrant.root.gateway.GrantRecordGateway
import io.github.suddenbook.permgrant.root.gateway.HibernationGateway
import io.github.suddenbook.permgrant.root.gateway.HiddenAppsGateway
import io.github.suddenbook.permgrant.root.gateway.HyperOsPlatformGateway
import io.github.suddenbook.permgrant.root.gateway.MediaAccessGateway
import io.github.suddenbook.permgrant.root.gateway.NetworkPolicyGateway
import io.github.suddenbook.permgrant.root.gateway.NotificationGateway
import io.github.suddenbook.permgrant.root.gateway.NotificationPolicyAccess
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway
import io.github.suddenbook.permgrant.root.gateway.UserGateway

/**
 * Deterministic in-memory fake SystemServer gateways shared across all JVM stage and engine tests.
 *
 * It mirrors the platform where the platform is quiet: a grant or a mode write that the real services ignore is
 * ignored here too, without an error. Every call is logged, and the ones that would change the device are logged
 * a second time on their own, so a test can prove that nothing was written.
 */
class FakeDeviceGateways :
    UserGateway,
    PackageGateway,
    PermissionGateway,
    AppOpsGateway,
    NotificationGateway,
    HibernationGateway,
    EnhancedConfirmationGateway,
    NetworkPolicyGateway,
    DeviceIdleGateway,
    AppOpsPersistenceGateway,
    HyperOsPlatformGateway,
    MediaAccessGateway,
    HiddenAppsGateway,
    GrantRecordGateway,
    BatteryStrategyGateway {

    /** Every gateway call in order, rendered as "name(arguments)". */
    val calls: MutableList<String> = ArrayList()

    /** The calls that ask the device to change something, whether or not it then did. */
    val mutatingCalls: MutableList<String> = ArrayList()

    private val faults = ArrayList<Pair<String, () -> Exception?>>()

    var activeUsers: List<Int> = listOf(0)
    val packagesByUser: MutableMap<Int, MutableList<InstalledAppDescriptor>> = LinkedHashMap()
    val dangerousPermissions: MutableSet<String> = mutableSetOf(
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_BACKGROUND_LOCATION",
        "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
        "android.permission.READ_MEDIA_IMAGES",
        "android.permission.READ_SMS",
        "android.permission.POST_NOTIFICATIONS",
        "android.permission.CAMERA",
    )

    val grantedPermissions: MutableSet<Triple<Int, String, String>> = HashSet()
    val permissionFlags: MutableMap<Triple<Int, String, String>, Int> = HashMap()

    /** Restricted permissions: a grant has no effect until the permission is allowlisted for the package. */
    val restrictedPermissionsNeedingAllowlist: MutableSet<String> = mutableSetOf(
        "android.permission.READ_SMS",
    )

    /** Whether a restriction that applies shows up in the permission flags, as it does on a real device. */
    var reportsAppliedRestrictions: Boolean = true

    /** Permissions whose grant never has an effect, as for one the package may not hold. */
    val ungrantablePermissions: MutableSet<String> = HashSet()

    /** True models a platform that accepts a flag update and then leaves the flags as they were. */
    var ignoresPermissionFlagUpdates: Boolean = false
    val allowlistedPermissions: MutableSet<Triple<Int, String, String>> = HashSet()
    val grantCallOrder: MutableList<String> = ArrayList()

    var appOpsCatalog: List<AppOpDescriptor> = defaultRealisticAppOpsCatalog()
    val pkgOpModes: MutableMap<Triple<Int, Int, String>, Int> = HashMap()
    val uidOpModes: MutableMap<Pair<Int, Int>, Int> = HashMap()
    val setModeCalls: MutableList<Triple<Int, String, Int>> = ArrayList()
    val setUidModeCalls: MutableList<Triple<Int, Int, Int>> = ArrayList()

    /** Uids for which a user restriction or a suspension forces every op to MODE_IGNORED. */
    val restrictedUids: MutableSet<Int> = HashSet()

    /** The op and uid of every op that a restriction of the whole user closes, whatever mode is stored for it. */
    val restrictedOps: MutableSet<Pair<Int, Int>> = HashSet()

    /** False models a platform whose batch reads of modes are unavailable. */
    var batchModeReadsSupported: Boolean = true

    val notificationsEnabled: MutableMap<Pair<Int, String>, Boolean> = HashMap()

    /** Packages for which enabling notifications has no effect. */
    val notificationToggleIgnored: MutableSet<String> = HashSet()
    val listenerServicesByUser: MutableMap<Int, List<ServiceComponentDescriptor>> = HashMap()
    val enabledListenersByUser: MutableMap<Int, MutableSet<ServiceComponentDescriptor>> = HashMap()

    /** Listener components for which a grant has no effect. */
    val listenerGrantIgnored: MutableSet<ServiceComponentDescriptor> = HashSet()
    val dndGrantedByUser: MutableMap<Pair<Int, String>, Boolean> = HashMap()

    /** Users whose Do Not Disturb access the platform does not reveal. */
    val dndUnverifiableUsers: MutableSet<Int> = HashSet()

    /** Packages about whose Do Not Disturb access the platform fails to answer although it should be able to. */
    val dndQueryFailing: MutableSet<String> = HashSet()

    /** Packages for which a Do Not Disturb grant has no effect. */
    val dndGrantIgnored: MutableSet<String> = HashSet()

    val autoRevokeExempted: MutableSet<Pair<Int, String>> = HashSet()
    val autoRevokePermMgrRejects: MutableSet<String> = HashSet()
    val hibernatingByUser: MutableSet<Pair<Int, String>> = HashSet()
    val hibernatingGlobally: MutableSet<String> = HashSet()

    /** False models a platform without hibernation setters. */
    var hibernationSettersSupported: Boolean = true

    var ecmSupportedFlag: Boolean = true
    val ecmRestricted: MutableSet<Pair<Int, String>> = HashSet()

    /** Settings the platform locks for every app, as it does with a few while an unknown number is calling. */
    val ecmSettingsLockedForEveryone: MutableSet<String> = HashSet()

    val uidNetPolicies: MutableMap<Int, Int> = HashMap()

    /** Uids whose network policy the platform leaves unchanged. */
    val netPolicyChangeIgnored: MutableSet<Int> = HashSet()
    val powerWhitelist: MutableSet<String> = HashSet()

    /** Package names the device-idle controller does not know and therefore skips without an error. */
    val unknownToDeviceIdle: MutableSet<String> = HashSet()
    var flushCallCount: Int = 0
    var flushReturnsSuccess: Boolean = true

    /** Ops a vendor build adds outside the enumerated range, each with its default mode. */
    val vendorOps: MutableMap<Int, Int> = HashMap()

    /** Ops that keep a limit of their own while the permission they follow is granted. */
    val separatelyLimitedOps: MutableSet<Int> = HashSet()

    /** Meta-data flags the manifest of a package declares as true. */
    val manifestFlags: MutableMap<String, Set<String>> = HashMap()

    /** Packages with a launcher entry. */
    val launchablePackages: MutableSet<String> = HashSet()

    /** Names of the meta-data the manifest of a package declares, whatever its value. */
    val declaredMetaData: MutableMap<String, Set<String>> = HashMap()

    /** The user and package of every app that is hidden together with its notifications. */
    val hiddenApps: MutableSet<Pair<Int, String>> = HashSet()

    override var isInternational: Boolean = false
    var permissionLayerSuspended: Boolean = false

    /** Preinstalled apps HyperOS holds back like any other. */
    val restrictedSystemApps: MutableSet<String> = HashSet()

    /** The user, package and number of everything the permission manager has on record as the user's decision. */
    val records: MutableSet<Triple<Int, String, Int>> = HashSet()

    /** Users whose permission manager cannot be asked, with the reason; it answers for every other user. */
    val permissionManagerObstacles: MutableMap<Int, GrantRecordGateway.Availability> = HashMap()

    /** Packages the permission manager does not look after. */
    val unknownToPermissionManager: MutableSet<String> = HashSet()

    /** Packages whose records the permission manager drops without an error. */
    val recordsRefusedFor: MutableSet<String> = HashSet()

    /** Packages whose records show before the permission manager has carried them out. */
    val recordsWithoutSign: MutableSet<String> = HashSet()

    /** How often the records have to be read again before a request shows, because the permission manager works later. */
    var refreshesUntilRecordsShow: Int = 0

    /** True models the permission manager up to Android 15, which takes back every grant a record leaves out. */
    var recordingAppliesEverything: Boolean = false
    private val recordsInProgress: MutableSet<Triple<Int, String, Int>> = HashSet()

    /** Battery strategy per package; null models a device without that battery saver. */
    var batteryStrategies: MutableMap<String, String>? = null

    /** Packages whose battery strategy stays as it is. */
    val batteryStrategyChangeIgnored: MutableSet<String> = HashSet()

    /**
     * Makes every later call whose rendering starts with [callPrefix] throw what [error] builds; a null lets that
     * one call through, which is how a test fails only some of the matching calls.
     */
    fun failCalls(callPrefix: String, error: () -> Exception? = { IllegalStateException("simulated failure") }) {
        faults.add(callPrefix to error)
    }

    /** Builds the context the engine would hand to the stages for this device, derived ops included. */
    fun stageContext(
        config: RunConfiguration,
        packagesByUser: Map<Int, List<InstalledAppDescriptor>> = this.packagesByUser,
        partlyScopedUids: Set<Int> = emptySet(),
        cancellation: RunCancellation = RunCancellation(),
        nowMs: () -> Long = { System.currentTimeMillis() },
    ): StageExecutionContext = StageExecutionContext(
        config = config,
        userIds = packagesByUser.keys.toList(),
        packagesByUser = packagesByUser,
        appOpsCatalog = appOpsCatalog,
        appOpsGateway = this,
        permissionDerivedOpCodes = resolvePermissionDerivedOps(appOpsCatalog) { it in dangerousPermissions },
        partlyScopedUids = partlyScopedUids,
        cancellation = cancellation,
        nowMs = nowMs,
    )

    override fun getActiveUserIds(): List<Int> {
        observe("getActiveUserIds()")
        return activeUsers
    }

    override fun getInstalledPackages(userId: Int): List<InstalledAppDescriptor> {
        observe("getInstalledPackages($userId)")
        return packagesByUser[userId].orEmpty()
    }

    override fun checkPermission(permissionName: String, packageName: String, userId: Int): Int {
        observe("checkPermission($permissionName, $packageName, $userId)")
        return if (Triple(userId, packageName, permissionName) in grantedPermissions) {
            PermissionFlagConstants.PERMISSION_GRANTED
        } else {
            -1
        }
    }

    override fun queryNotificationListenerServices(userId: Int): List<ServiceComponentDescriptor> {
        observe("queryNotificationListenerServices($userId)")
        return listenerServicesByUser[userId].orEmpty()
    }

    override fun queryLaunchablePackages(userId: Int): Set<String> {
        observe("queryLaunchablePackages($userId)")
        return launchablePackages.toSet()
    }

    override fun readManifestFlags(packageName: String, flagNames: Set<String>, userId: Int): Set<String> {
        observe("readManifestFlags($packageName, $userId)")
        return manifestFlags[packageName].orEmpty() intersect flagNames
    }

    override fun declaresMetaData(packageName: String, name: String, userId: Int): Boolean {
        observe("declaresMetaData($packageName, $name, $userId)")
        return name in declaredMetaData[packageName].orEmpty()
    }

    override fun isDangerousPermission(permissionName: String): Boolean {
        observe("isDangerousPermission($permissionName)")
        return permissionName in dangerousPermissions
    }

    override fun grantRuntimePermission(packageName: String, permissionName: String, userId: Int) {
        mutate("grantRuntimePermission($packageName, $permissionName, $userId)")
        val key = Triple(userId, packageName, permissionName)
        val fixed = ((permissionFlags[key] ?: 0) and PermissionFlagConstants.FIXED_PERMISSION_FLAGS) != 0
        if (fixed || isRestrictionApplied(key) || permissionName in ungrantablePermissions) return
        grantCallOrder.add("$packageName:$permissionName")
        grantedPermissions.add(key)
    }

    override fun getPermissionFlags(packageName: String, permissionName: String, userId: Int): Int {
        observe("getPermissionFlags($packageName, $permissionName, $userId)")
        val key = Triple(userId, packageName, permissionName)
        val stored = permissionFlags[key] ?: 0
        return if (reportsAppliedRestrictions && isRestrictionApplied(key)) {
            stored or PermissionFlagConstants.FLAG_PERMISSION_APPLY_RESTRICTION
        } else {
            stored
        }
    }

    override fun updatePermissionFlags(
        packageName: String,
        permissionName: String,
        flagMask: Int,
        flagValues: Int,
        userId: Int,
    ) {
        mutate("updatePermissionFlags($packageName, $permissionName, $flagMask, $flagValues, $userId)")
        if (ignoresPermissionFlagUpdates) return
        val key = Triple(userId, packageName, permissionName)
        val current = permissionFlags[key] ?: 0
        permissionFlags[key] = (current and flagMask.inv()) or (flagValues and flagMask)
    }

    override fun addAllowlistedRestrictedPermission(
        packageName: String,
        permissionName: String,
        whitelistFlags: Int,
        userId: Int,
    ): Boolean {
        mutate("addAllowlistedRestrictedPermission($packageName, $permissionName, $whitelistFlags, $userId)")
        allowlistedPermissions.add(Triple(userId, packageName, permissionName))
        return true
    }

    override fun isAutoRevokeExempted(packageName: String, userId: Int): Boolean {
        observe("isAutoRevokeExempted($packageName, $userId)")
        return Pair(userId, packageName) in autoRevokeExempted
    }

    override fun setAutoRevokeExempted(packageName: String, exempted: Boolean, userId: Int): Boolean {
        mutate("setAutoRevokeExempted($packageName, $exempted, $userId)")
        if (packageName in autoRevokePermMgrRejects) return false
        if (exempted) {
            autoRevokeExempted.add(Pair(userId, packageName))
        } else {
            autoRevokeExempted.remove(Pair(userId, packageName))
        }
        return true
    }

    override fun discoverAppOps(): List<AppOpDescriptor> {
        observe("discoverAppOps()")
        return appOpsCatalog
    }

    override fun isVendorOp(opCode: Int): Boolean = opCode in vendorOps

    override fun checkOperation(opCode: Int, uid: Int, packageName: String): Int {
        observe("checkOperation($opCode, $uid, $packageName)")
        val raw = evaluateRawMode(opCode, uid, packageName)
        // AOSP checkOperation collapses MODE_FOREGROUND to MODE_IGNORED for backgrounded UIDs.
        return if (raw == PermissionFlagConstants.MODE_FOREGROUND) PermissionFlagConstants.MODE_IGNORED else raw
    }

    override fun checkOperationRaw(opCode: Int, uid: Int, packageName: String): Int {
        observe("checkOperationRaw($opCode, $uid, $packageName)")
        return evaluateRawMode(opCode, uid, packageName)
    }

    override fun setMode(opCode: Int, uid: Int, packageName: String, mode: Int) {
        mutate("setMode($opCode, $uid, $packageName, $mode)")
        val switchOp = switchOpOf(opCode)
        setModeCalls.add(Triple(switchOp, packageName, mode))
        if (permissionFollowedBy(switchOp) != null && switchOp !in separatelyLimitedOps) return
        pkgOpModes[Triple(switchOp, uid, packageName)] = mode
        if (switchOp == AUTO_REVOKE_OP && mode == PermissionFlagConstants.MODE_IGNORED && isAppUid(uid)) {
            // The platform treats this op as inverted: MODE_IGNORED is what exempts an app from auto-revoke.
            autoRevokeExempted.add(Pair(uid / PER_USER_RANGE, packageName))
        }
    }

    override fun setUidMode(opCode: Int, uid: Int, mode: Int) {
        mutate("setUidMode($opCode, $uid, $mode)")
        val switchOp = switchOpOf(opCode)
        setUidModeCalls.add(Triple(switchOp, uid, mode))
        if (permissionFollowedBy(switchOp) != null) return
        if (mode == defaultModeOf(switchOp)) {
            uidOpModes.remove(Pair(switchOp, uid))
        } else {
            uidOpModes[Pair(switchOp, uid)] = mode
        }
    }

    override fun getUidOpModes(uid: Int, opCodes: IntArray): Map<Int, Int>? {
        observe("getUidOpModes($uid, [${opCodes.joinToString(",")}])")
        if (!batchModeReadsSupported) return null
        // The platform reports a uid-level mode only where it differs from the op default.
        val modes = HashMap<Int, Int>()
        for (opCode in opCodes) {
            val mode = uidLevelMode(opCode, uid) ?: continue
            if (mode != defaultModeOf(opCode)) modes[opCode] = mode
        }
        return modes
    }

    override fun getPackageOpModes(uid: Int, packageName: String, opCodes: IntArray): Map<Int, Int>? {
        observe("getPackageOpModes($uid, $packageName, [${opCodes.joinToString(",")}])")
        if (!batchModeReadsSupported) return null
        val modes = HashMap<Int, Int>()
        for (opCode in opCodes) {
            pkgOpModes[Triple(opCode, uid, packageName)]?.let { modes[opCode] = it }
        }
        return modes
    }

    override fun areNotificationsEnabledForPackage(packageName: String, uid: Int): Boolean {
        observe("areNotificationsEnabledForPackage($packageName, $uid)")
        return notificationsEnabled[Pair(uid, packageName)] ?: false
    }

    override fun setNotificationsEnabledForPackage(packageName: String, uid: Int, enabled: Boolean) {
        mutate("setNotificationsEnabledForPackage($packageName, $uid, $enabled)")
        if (packageName in notificationToggleIgnored) return
        notificationsEnabled[Pair(uid, packageName)] = enabled
    }

    override fun getEnabledNotificationListeners(userId: Int): Set<ServiceComponentDescriptor> {
        observe("getEnabledNotificationListeners($userId)")
        return enabledListenersByUser[userId]?.toSet().orEmpty()
    }

    override fun setNotificationListenerAccessGranted(
        component: ServiceComponentDescriptor,
        userId: Int,
        granted: Boolean,
    ) {
        mutate("setNotificationListenerAccessGranted(${component.flatten()}, $userId, $granted)")
        if (component in listenerGrantIgnored) return
        val enabled = enabledListenersByUser.getOrPut(userId) { HashSet() }
        if (granted) enabled.add(component) else enabled.remove(component)
    }

    override fun readNotificationPolicyAccess(): NotificationPolicyAccess {
        observe("readNotificationPolicyAccess()")
        val granted = HashMap(dndGrantedByUser)
        val unverifiableUsers = HashSet(dndUnverifiableUsers)
        return NotificationPolicyAccess { packageName, userId ->
            if (packageName in dndQueryFailing) throw IllegalStateException("no backend answers for $packageName")
            if (userId in unverifiableUsers) null else granted[Pair(userId, packageName)] ?: false
        }
    }

    override fun setNotificationPolicyAccessGranted(packageName: String, userId: Int, granted: Boolean) {
        mutate("setNotificationPolicyAccessGranted($packageName, $userId, $granted)")
        if (packageName in dndGrantIgnored) return
        dndGrantedByUser[Pair(userId, packageName)] = granted
    }

    override fun isHibernatingForUser(packageName: String, userId: Int): Boolean {
        observe("isHibernatingForUser($packageName, $userId)")
        return Pair(userId, packageName) in hibernatingByUser
    }

    override fun setHibernatingForUser(packageName: String, userId: Int, hibernating: Boolean) {
        mutate("setHibernatingForUser($packageName, $userId, $hibernating)")
        if (!hibernationSettersSupported) throw UnsupportedOperationException("setHibernatingForUser is unavailable")
        if (hibernating) {
            hibernatingByUser.add(Pair(userId, packageName))
        } else {
            hibernatingByUser.remove(Pair(userId, packageName))
        }
    }

    override fun isHibernatingGlobally(packageName: String): Boolean {
        observe("isHibernatingGlobally($packageName)")
        return packageName in hibernatingGlobally
    }

    override fun setHibernatingGlobally(packageName: String, hibernating: Boolean) {
        mutate("setHibernatingGlobally($packageName, $hibernating)")
        if (!hibernationSettersSupported) throw UnsupportedOperationException("setHibernatingGlobally is unavailable")
        if (hibernating) hibernatingGlobally.add(packageName) else hibernatingGlobally.remove(packageName)
    }

    override fun isSupported(): Boolean = ecmSupportedFlag

    override fun isRestricted(packageName: String, settingIdentifier: String, userId: Int): Boolean {
        observe("isRestricted($packageName, $settingIdentifier, $userId)")
        return settingIdentifier in ecmSettingsLockedForEveryone || Pair(userId, packageName) in ecmRestricted
    }

    override fun clearRestriction(packageName: String, userId: Int) {
        mutate("clearRestriction($packageName, $userId)")
        ecmRestricted.remove(Pair(userId, packageName))
    }

    override fun getUidPolicy(uid: Int): Int {
        observe("getUidPolicy($uid)")
        require(isAppUid(uid)) { "cannot apply policy to UID $uid" }
        return uidNetPolicies[uid] ?: 0
    }

    override fun setUidPolicy(uid: Int, policy: Int) {
        mutate("setUidPolicy($uid, $policy)")
        require(isAppUid(uid)) { "cannot apply policy to UID $uid" }
        if (uid in netPolicyChangeIgnored) return
        uidNetPolicies[uid] = policy
    }

    override fun getFullPowerWhitelist(): Set<String> {
        observe("getFullPowerWhitelist()")
        return powerWhitelist.toSet()
    }

    override fun addPowerSaveWhitelistApps(packageNames: List<String>): Int {
        mutate("addPowerSaveWhitelistApps(${packageNames.joinToString(",")})")
        val accepted = packageNames.filter { it !in unknownToDeviceIdle }
        powerWhitelist.addAll(accepted)
        return accepted.size
    }

    override fun flushAppOpsSettings(): Boolean {
        mutate("flushAppOpsSettings()")
        flushCallCount++
        return flushReturnsSuccess
    }

    override fun isPermissionLayerSuspended(): Boolean = permissionLayerSuspended

    override fun restrictsAutostart(packageName: String): Boolean = packageName in restrictedSystemApps

    override fun refreshHiddenFolders(packageName: String, userId: Int) {
        mutate("refreshHiddenFolders($packageName, $userId)")
    }

    override fun listPackagesWithHiddenNotifications(userId: Int): Set<String> {
        observe("listPackagesWithHiddenNotifications($userId)")
        return hiddenApps.filter { it.first == userId }.mapTo(HashSet()) { it.second }
    }

    override fun availability(userId: Int): GrantRecordGateway.Availability {
        observe("availability($userId)")
        return permissionManagerObstacles[userId] ?: GrantRecordGateway.Availability.READY
    }

    override fun findMissing(app: InstalledAppDescriptor, numbers: Set<Int>): Set<Int>? {
        observe("findMissing(${app.packageName}, ${app.userId}, ${numbers.sorted().joinToString("+")})")
        if (app.packageName in unknownToPermissionManager) return null
        return numbers.filterNotTo(HashSet()) { number -> Triple(app.userId, app.packageName, number) in records }
    }

    override fun record(app: InstalledAppDescriptor, numbers: Set<Int>): Boolean {
        mutate("record(${app.packageName}, ${app.userId}, ${numbers.sorted().joinToString("+")})")
        if (recordingAppliesEverything) {
            revokeRuntimeGrants(app) { permission -> HyperOsRuntimePermissions.RECORD_NUMBERS[permission] !in numbers }
        }
        val showsWhenDone = app.packageName !in recordsWithoutSign
        if (app.packageName in recordsRefusedFor) return showsWhenDone
        val requested = numbers.map { number -> Triple(app.userId, app.packageName, number) }
        if (refreshesUntilRecordsShow > 0) recordsInProgress.addAll(requested) else records.addAll(requested)
        return showsWhenDone
    }

    override fun refresh(userId: Int) {
        observe("refresh($userId)")
        if (recordsInProgress.isNotEmpty() && --refreshesUntilRecordsShow <= 0) {
            records.addAll(recordsInProgress)
            recordsInProgress.clear()
        }
    }

    override fun readStrategies(): Map<String, String>? {
        observe("readStrategies()")
        return batteryStrategies?.toMap()
    }

    override fun setUnrestricted(packageName: String) {
        mutate("setUnrestricted($packageName)")
        if (packageName in batteryStrategyChangeIgnored) return
        batteryStrategies?.replace(packageName, BatteryStrategyGateway.UNRESTRICTED)
    }

    /** Turns this device into one with HyperOS, whose permission manager has denied [apps] what it denies by default. */
    fun becomeHyperOs(vararg apps: InstalledAppDescriptor) {
        val switches = HyperOsSwitches.PERMISSIONS +
            listOf(HyperOsSwitches.AUTO_START, HyperOsSwitches.AUTO_START_DISPLAY, HyperOsSwitches.BOOT_COMPLETED)
        switches.associateTo(vendorOps) { it.opCode to PermissionFlagConstants.MODE_ALLOWED }
        batteryStrategies = LinkedHashMap()
        for (app in apps) {
            restoreHyperOsDefaults(app)
            batteryStrategies?.put(app.packageName, "miuiAuto")
            launchablePackages.add(app.packageName)
        }
    }

    /**
     * Does to an app what HyperOS does when the app is updated: switches go back to off and, on builds for China,
     * runtime permissions are revoked, unless they are on record as the user's decision.
     */
    fun restoreHyperOsDefaults(app: InstalledAppDescriptor) {
        fun isOnRecord(number: Int?) = Triple(app.userId, app.packageName, number) in records
        for (switch in SWITCHES_OFF_BY_DEFAULT) {
            if (isOnRecord(switch.recordNumber)) continue
            if (isInternational && switch.recordNumber !in HyperOsSwitches.INTERNATIONAL_RECORDS) continue
            pkgOpModes[Triple(switch.opCode, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED
            if (switch == HyperOsSwitches.AUTO_START) {
                pkgOpModes[Triple(HyperOsSwitches.AUTO_START_DISPLAY.opCode, app.uid, app.packageName)] =
                    PermissionFlagConstants.MODE_IGNORED
            }
        }
        if (isInternational) return
        revokeRuntimeGrants(app) { permission -> !isOnRecord(HyperOsRuntimePermissions.RECORD_NUMBERS[permission]) }
    }

    /** Revokes what an app holds among the runtime permissions HyperOS manages, as far as [isAffected] says so. */
    private fun revokeRuntimeGrants(app: InstalledAppDescriptor, isAffected: (permission: String) -> Boolean) {
        grantedPermissions.removeAll { (userId, packageName, permission) ->
            userId == app.userId && packageName == app.packageName &&
                permission in HyperOsRuntimePermissions.RECORD_NUMBERS && isAffected(permission)
        }
    }

    private fun observe(call: String) {
        calls.add(call)
        for ((prefix, error) in faults) {
            if (call.startsWith(prefix)) error()?.let { throw it }
        }
    }

    private fun mutate(call: String) {
        mutatingCalls.add(call)
        observe(call)
    }

    private fun isRestrictionApplied(key: Triple<Int, String, String>): Boolean =
        key.third in restrictedPermissionsNeedingAllowlist && key !in allowlistedPermissions

    private fun switchOpOf(opCode: Int): Int =
        appOpsCatalog.firstOrNull { it.opCode == opCode }?.switchOp?.takeIf { it >= 0 } ?: opCode

    private fun defaultModeOf(switchOp: Int): Int = vendorOps[switchOp]
        ?: appOpsCatalog.firstOrNull { it.opCode == switchOp }?.defaultMode
        ?: PermissionFlagConstants.MODE_DEFAULT

    /** Names the runtime permission a switch op mirrors, when the platform derives its mode from one. */
    private fun permissionFollowedBy(switchOp: Int): String? =
        appOpsCatalog.firstOrNull { it.opCode == switchOp }
            ?.takeIf { it.isCanonicalForPermission }
            ?.permission
            ?.takeIf { it in dangerousPermissions }

    /**
     * The uid-level mode the platform holds for an op: one a test arranged, or the one derived from the state of
     * the runtime permission the op mirrors.
     */
    private fun uidLevelMode(switchOp: Int, uid: Int): Int? {
        uidOpModes[Pair(switchOp, uid)]?.let { return it }
        val permission = permissionFollowedBy(switchOp) ?: return null
        val userId = uid / PER_USER_RANGE
        val granted = packagesByUser[userId].orEmpty().any { app ->
            app.uid == uid && Triple(userId, app.packageName, permission) in grantedPermissions
        }
        return if (granted) PermissionFlagConstants.MODE_ALLOWED else PermissionFlagConstants.MODE_IGNORED
    }

    /**
     * Evaluates a mode the way the platform does: restrictions first, then the uid-level mode when it differs from
     * the op default, then the package-level mode, then the default.
     */
    private fun evaluateRawMode(opCode: Int, uid: Int, packageName: String): Int {
        if (uid in restrictedUids) return PermissionFlagConstants.MODE_IGNORED
        val switchOp = switchOpOf(opCode)
        if (Pair(switchOp, uid) in restrictedOps) return PermissionFlagConstants.MODE_IGNORED
        val defaultMode = defaultModeOf(switchOp)
        val uidMode = uidLevelMode(switchOp, uid)
        if (uidMode != null && uidMode != defaultMode) return uidMode
        return pkgOpModes[Triple(switchOp, uid, packageName)] ?: defaultMode
    }

    private fun isAppUid(uid: Int): Boolean = uid % PER_USER_RANGE in FIRST_APP_ID..LAST_APP_ID

    companion object {
        private const val PER_USER_RANGE = 100_000
        private const val FIRST_APP_ID = 10_000
        private const val LAST_APP_ID = 19_999
        private const val AUTO_REVOKE_OP = 97

        /** What HyperOS denies every new app on builds for China. */
        private val SWITCHES_OFF_BY_DEFAULT = (HyperOsSwitches.PERMISSIONS + HyperOsSwitches.AUTO_START)
            .filter { it.recordNumber != null && !it.name.endsWith("_REAL") && !it.hidesFolders }

        /** Builds a representative subset of Android 17 AppOps covering every safety tier and trap. */
        fun defaultRealisticAppOpsCatalog(): List<AppOpDescriptor> = listOf(
            op(0, "COARSE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION", 0, canonical = true),
            op(10, "WIFI_SCAN", "android.permission.ACCESS_WIFI_STATE", 0, switchOp = 0),
            op(11, "POST_NOTIFICATION", "android.permission.POST_NOTIFICATIONS", 0, canonical = true),
            op(15, "WRITE_SMS", null, 1),
            op(22, "WRITE_ICC_SMS", null, 0, switchOp = 15),
            op(23, "WRITE_SETTINGS", "android.permission.WRITE_SETTINGS", 3, canonical = true),
            op(24, "SYSTEM_ALERT_WINDOW", "android.permission.SYSTEM_ALERT_WINDOW", 3, canonical = true),
            op(26, "CAMERA", "android.permission.CAMERA", 0, canonical = true),
            op(40, "WAKE_LOCK", "android.permission.WAKE_LOCK", 0),
            op(43, "GET_USAGE_STATS", "android.permission.PACKAGE_USAGE_STATS", 3, canonical = true),
            op(58, "MOCK_LOCATION", null, 2),
            op(63, "RUN_IN_BACKGROUND", null, 0),
            op(70, "RUN_ANY_IN_BACKGROUND", null, 0),
            op(87, "LEGACY_STORAGE", null, 3),
            op(89, "READ_DEVICE_IDENTIFIERS", null, 2),
            op(91, "QUERY_ALL_PACKAGES", null, 3),
            op(92, "MANAGE_EXTERNAL_STORAGE", "android.permission.MANAGE_EXTERNAL_STORAGE", 3, canonical = true),
            AppOpDescriptor(96, "", "", null, 1, -1),
            op(97, "AUTO_REVOKE_PERMISSIONS_IF_UNUSED", null, 3),
            op(99, "NO_ISOLATED_STORAGE", null, 2),
            op(119, "ACCESS_RESTRICTED_SETTINGS", null, 3),
            op(128, "SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS", null, 3),
            op(129, "SYSTEM_EXEMPT_FROM_HIBERNATION", null, 3),
            op(132, "DEPRECATED_2", null, 1),
            AppOpDescriptor(141, "OP_RESERVED_FOR_TESTING", "android:reserved_for_testing", null, 0, 141),
            op(148, "RECEIVE_SENSITIVE_NOTIFICATIONS", null, 1),
            op(167, "COMPUTER_CONTROL", null, 3),
            op(178, "ACCESS_HID", "android.permission.ACCESS_HID", 3, canonical = true),
            op(182, "START_ACTIVITIES_ON_LOGIN_SCREEN", null, 3),
        )

        private fun op(
            opCode: Int,
            opName: String,
            permission: String?,
            defaultMode: Int,
            switchOp: Int = opCode,
            canonical: Boolean = false,
        ): AppOpDescriptor = AppOpDescriptor(
            opCode = opCode,
            opName = opName,
            publicName = "android:${opName.lowercase()}",
            permission = permission,
            defaultMode = defaultMode,
            switchOp = switchOp,
            isCanonicalForPermission = canonical,
        )
    }
}
