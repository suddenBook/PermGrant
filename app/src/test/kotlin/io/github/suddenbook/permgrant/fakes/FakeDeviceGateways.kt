package io.github.suddenbook.permgrant.fakes

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.AppOpsPersistenceGateway
import io.github.suddenbook.permgrant.root.gateway.DeviceIdleGateway
import io.github.suddenbook.permgrant.root.gateway.EnhancedConfirmationGateway
import io.github.suddenbook.permgrant.root.gateway.HibernationGateway
import io.github.suddenbook.permgrant.root.gateway.NetworkPolicyGateway
import io.github.suddenbook.permgrant.root.gateway.NotificationGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway
import io.github.suddenbook.permgrant.root.gateway.UserGateway

/**
 * Deterministic in-memory fake SystemServer gateways shared across all JVM stage and engine tests.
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
    AppOpsPersistenceGateway {

    var activeUsers: List<Int> = listOf(0)
    val packagesByUser: MutableMap<Int, MutableList<InstalledAppDescriptor>> = LinkedHashMap()
    val packagesByUid: MutableMap<Int, List<String>> = HashMap()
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
    val restrictedPermissionsNeedingAllowlist: MutableSet<String> = mutableSetOf(
        "android.permission.READ_SMS",
    )
    val allowlistedPermissions: MutableSet<Triple<Int, String, String>> = HashSet()
    val grantCallOrder: MutableList<String> = ArrayList()

    var appOpsCatalog: List<AppOpDescriptor> = defaultRealisticAppOpsCatalog()
    val pkgOpModes: MutableMap<Triple<Int, Int, String>, Int> = HashMap()
    val uidOpModes: MutableMap<Pair<Int, Int>, Int> = HashMap()
    val setModeCalls: MutableList<Triple<Int, String, Int>> = ArrayList()
    val setUidModeCalls: MutableList<Triple<Int, Int, Int>> = ArrayList()

    val notificationsEnabled: MutableMap<Pair<Int, String>, Boolean> = HashMap()
    val listenerServicesByUser: MutableMap<Int, List<ServiceComponentDescriptor>> = HashMap()
    val enabledListenersByUser: MutableMap<Int, MutableSet<ServiceComponentDescriptor>> = HashMap()
    val dndGrantedByUser: MutableMap<Pair<Int, String>, Boolean> = HashMap()

    val autoRevokeExempted: MutableSet<Pair<Int, String>> = HashSet()
    val autoRevokePermMgrRejects: MutableSet<String> = HashSet()
    val hibernatingByUser: MutableSet<Pair<Int, String>> = HashSet()
    val hibernatingGlobally: MutableSet<String> = HashSet()

    var ecmSupportedFlag: Boolean = true
    val ecmRestricted: MutableSet<Pair<Int, String>> = HashSet()

    val uidNetPolicies: MutableMap<Int, Int> = HashMap()
    val powerWhitelist: MutableSet<String> = HashSet()
    var failBatchPowerWhitelist: Boolean = false
    var flushCallCount: Int = 0
    var flushReturnsSuccess: Boolean = true

    override fun getActiveUserIds(): List<Int> = activeUsers

    override fun getInstalledPackages(userId: Int): List<InstalledAppDescriptor> =
        packagesByUser[userId].orEmpty()

    override fun checkPermission(permissionName: String, packageName: String, userId: Int): Int =
        if (Triple(userId, packageName, permissionName) in grantedPermissions) {
            PermissionFlagConstants.PERMISSION_GRANTED
        } else {
            -1
        }

    override fun getPackagesForUid(uid: Int): List<String> =
        packagesByUid[uid] ?: packagesByUser.values
            .flatten()
            .filter { it.uid == uid }
            .map { it.packageName }
            .distinct()

    override fun queryNotificationListenerServices(userId: Int): List<ServiceComponentDescriptor> =
        listenerServicesByUser[userId].orEmpty()

    override fun isDangerousPermission(permissionName: String): Boolean =
        permissionName in dangerousPermissions

    override fun grantRuntimePermission(packageName: String, permissionName: String, userId: Int) {
        val key = Triple(userId, packageName, permissionName)
        if (permissionName in restrictedPermissionsNeedingAllowlist && key !in allowlistedPermissions) {
            throw SecurityException("Permission $permissionName is restricted and not allowlisted")
        }
        grantCallOrder.add("$packageName:$permissionName")
        grantedPermissions.add(key)
    }

    override fun getPermissionFlags(packageName: String, permissionName: String, userId: Int): Int =
        permissionFlags[Triple(userId, packageName, permissionName)] ?: 0

    override fun updatePermissionFlags(
        packageName: String,
        permissionName: String,
        flagMask: Int,
        flagValues: Int,
        userId: Int,
    ) {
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
        allowlistedPermissions.add(Triple(userId, packageName, permissionName))
        return true
    }

    override fun isAutoRevokeExempted(packageName: String, userId: Int): Boolean =
        Pair(userId, packageName) in autoRevokeExempted

    override fun setAutoRevokeExempted(packageName: String, exempted: Boolean, userId: Int): Boolean {
        if (packageName in autoRevokePermMgrRejects) return false
        if (exempted) autoRevokeExempted.add(Pair(userId, packageName))
        else autoRevokeExempted.remove(Pair(userId, packageName))
        return true
    }

    override fun discoverAppOps(): List<AppOpDescriptor> = appOpsCatalog

    override fun checkOperation(opCode: Int, uid: Int, packageName: String): Int {
        val raw = checkOperationRaw(opCode, uid, packageName)
        // Simulate AOSP checkOperation collapsing MODE_FOREGROUND to MODE_IGNORED for backgrounded UIDs.
        return if (raw == PermissionFlagConstants.MODE_FOREGROUND) {
            PermissionFlagConstants.MODE_IGNORED
        } else {
            raw
        }
    }

    override fun checkOperationRaw(opCode: Int, uid: Int, packageName: String): Int {
        val descriptor = appOpsCatalog.firstOrNull { it.opCode == opCode }
        val canonicalOp = descriptor?.switchOp ?: opCode
        val uidMode = uidOpModes[Pair(canonicalOp, uid)]
        if (uidMode != null && uidMode != PermissionFlagConstants.MODE_DEFAULT) {
            return uidMode
        }
        val pkgMode = pkgOpModes[Triple(canonicalOp, uid, packageName)]
        if (pkgMode != null && pkgMode != PermissionFlagConstants.MODE_DEFAULT) {
            return pkgMode
        }
        return descriptor?.defaultMode ?: PermissionFlagConstants.MODE_DEFAULT
    }

    override fun setMode(opCode: Int, uid: Int, packageName: String, mode: Int) {
        val canonicalOp = appOpsCatalog.firstOrNull { it.opCode == opCode }?.switchOp ?: opCode
        setModeCalls.add(Triple(canonicalOp, packageName, mode))
        pkgOpModes[Triple(canonicalOp, uid, packageName)] = mode
        if (canonicalOp == 97 && mode == PermissionFlagConstants.MODE_IGNORED) {
            // Simulate AOSP behavior: app UIDs become auto-revoke exempted when op 97 is MODE_IGNORED.
            val appId = uid % 100_000
            if (appId >= 10_000) {
                autoRevokeExempted.add(Pair(uid / 100_000, packageName))
            }
        }
    }

    override fun setUidMode(opCode: Int, uid: Int, mode: Int) {
        val canonicalOp = appOpsCatalog.firstOrNull { it.opCode == opCode }?.switchOp ?: opCode
        setUidModeCalls.add(Triple(canonicalOp, uid, mode))
        uidOpModes[Pair(canonicalOp, uid)] = mode
    }

    override fun areNotificationsEnabledForPackage(packageName: String, uid: Int): Boolean =
        notificationsEnabled[Pair(uid, packageName)] ?: false

    override fun setNotificationsEnabledForPackage(packageName: String, uid: Int, enabled: Boolean) {
        notificationsEnabled[Pair(uid, packageName)] = enabled
    }

    override fun getEnabledNotificationListeners(userId: Int): Set<ServiceComponentDescriptor> =
        enabledListenersByUser[userId]?.toSet().orEmpty()

    override fun setNotificationListenerAccessGranted(
        component: ServiceComponentDescriptor,
        userId: Int,
        granted: Boolean,
    ) {
        val set = enabledListenersByUser.getOrPut(userId) { HashSet() }
        if (granted) set.add(component) else set.remove(component)
    }

    override fun isNotificationPolicyAccessGranted(packageName: String, userId: Int): Boolean =
        dndGrantedByUser[Pair(userId, packageName)] ?: false

    override fun setNotificationPolicyAccessGranted(packageName: String, userId: Int, granted: Boolean) {
        dndGrantedByUser[Pair(userId, packageName)] = granted
    }

    override fun isHibernatingForUser(packageName: String, userId: Int): Boolean =
        Pair(userId, packageName) in hibernatingByUser

    override fun setHibernatingForUser(packageName: String, userId: Int, hibernating: Boolean) {
        if (hibernating) hibernatingByUser.add(Pair(userId, packageName))
        else hibernatingByUser.remove(Pair(userId, packageName))
    }

    override fun isHibernatingGlobally(packageName: String): Boolean =
        packageName in hibernatingGlobally

    override fun setHibernatingGlobally(packageName: String, hibernating: Boolean) {
        if (hibernating) hibernatingGlobally.add(packageName)
        else hibernatingGlobally.remove(packageName)
    }

    override fun isSupported(): Boolean = ecmSupportedFlag

    override fun isRestricted(packageName: String, settingIdentifier: String, userId: Int): Boolean =
        Pair(userId, packageName) in ecmRestricted

    override fun clearRestriction(packageName: String, userId: Int) {
        ecmRestricted.remove(Pair(userId, packageName))
    }

    override fun getUidPolicy(uid: Int): Int {
        require(uid % 100_000 in 10_000..19_999) { "cannot apply policy to UID $uid" }
        return uidNetPolicies[uid] ?: 0
    }

    override fun setUidPolicy(uid: Int, policy: Int) {
        require(uid % 100_000 in 10_000..19_999) { "cannot apply policy to UID $uid" }
        uidNetPolicies[uid] = policy
    }

    override fun getFullPowerWhitelist(): Set<String> = powerWhitelist.toSet()

    override fun addPowerSaveWhitelistApp(packageName: String) {
        powerWhitelist.add(packageName)
    }

    override fun addPowerSaveWhitelistApps(packageNames: List<String>) {
        if (failBatchPowerWhitelist) {
            throw IllegalStateException("Simulated batch deviceidle failure")
        }
        powerWhitelist.addAll(packageNames)
    }

    override fun flushAppOpsSettings(): Boolean {
        flushCallCount++
        return flushReturnsSuccess
    }

    companion object {
        /**
         * Builds a representative subset of Android 17 AppOps covering every safety tier and trap.
         *
         * @return Realistic AppOps catalog including inverted, deprecated, switch-aliased, safe, and hazardous ops (shape: [K] AppOpDescriptor, units: op catalog).
         */
        fun defaultRealisticAppOpsCatalog(): List<AppOpDescriptor> = listOf(
            AppOpDescriptor(0, "COARSE_LOCATION", "android:coarse_location", "android.permission.ACCESS_COARSE_LOCATION", 0, 0),
            AppOpDescriptor(10, "WIFI_SCAN", "android:wifi_scan", "android.permission.ACCESS_WIFI_STATE", 0, 0),
            AppOpDescriptor(11, "POST_NOTIFICATION", "android:post_notification", "android.permission.POST_NOTIFICATIONS", 0, 11),
            AppOpDescriptor(15, "WRITE_SMS", "android:write_sms", null, 1, 15),
            AppOpDescriptor(22, "WRITE_ICC_SMS", "android:write_icc_sms", null, 0, 15),
            AppOpDescriptor(23, "WRITE_SETTINGS", "android:write_settings", "android.permission.WRITE_SETTINGS", 3, 23),
            AppOpDescriptor(24, "SYSTEM_ALERT_WINDOW", "android:system_alert_window", "android.permission.SYSTEM_ALERT_WINDOW", 3, 24),
            AppOpDescriptor(26, "CAMERA", "android:camera", "android.permission.CAMERA", 0, 26),
            AppOpDescriptor(43, "GET_USAGE_STATS", "android:get_usage_stats", "android.permission.PACKAGE_USAGE_STATS", 3, 43),
            AppOpDescriptor(58, "MOCK_LOCATION", "android:mock_location", null, 2, 58),
            AppOpDescriptor(63, "RUN_IN_BACKGROUND", "android:run_in_background", null, 0, 63),
            AppOpDescriptor(70, "RUN_ANY_IN_BACKGROUND", "android:run_any_in_background", null, 0, 70),
            AppOpDescriptor(87, "LEGACY_STORAGE", "android:legacy_storage", null, 3, 87),
            AppOpDescriptor(89, "READ_DEVICE_IDENTIFIERS", "android:read_device_identifiers", null, 2, 89),
            AppOpDescriptor(91, "QUERY_ALL_PACKAGES", "android:query_all_packages", null, 3, 91),
            AppOpDescriptor(92, "MANAGE_EXTERNAL_STORAGE", "android:manage_external_storage", "android.permission.MANAGE_EXTERNAL_STORAGE", 3, 92),
            AppOpDescriptor(96, "", "", null, 1, -1),
            AppOpDescriptor(97, "AUTO_REVOKE_PERMISSIONS_IF_UNUSED", "android:auto_revoke_permissions_if_unused", null, 3, 97),
            AppOpDescriptor(99, "NO_ISOLATED_STORAGE", "android:no_isolated_storage", null, 2, 99),
            AppOpDescriptor(119, "ACCESS_RESTRICTED_SETTINGS", "android:access_restricted_settings", null, 3, 119),
            AppOpDescriptor(128, "SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS", "android:system_exempt_from_power_restrictions", null, 3, 128),
            AppOpDescriptor(129, "SYSTEM_EXEMPT_FROM_HIBERNATION", "android:system_exempt_from_hibernation", null, 3, 129),
            AppOpDescriptor(132, "DEPRECATED_2", "android:deprecated_2", null, 1, 132),
            AppOpDescriptor(141, "OP_RESERVED_FOR_TESTING", "android:reserved_for_testing", null, 0, 141),
            AppOpDescriptor(148, "RECEIVE_SENSITIVE_NOTIFICATIONS", "android:receive_sensitive_notifications", null, 1, 148),
            AppOpDescriptor(167, "COMPUTER_CONTROL", "android:computer_control", null, 3, 167),
            AppOpDescriptor(178, "ACCESS_HID", "android:access_hid", "android.permission.ACCESS_HID", 3, 178),
            AppOpDescriptor(182, "START_ACTIVITIES_ON_LOGIN_SCREEN", "android:start_activities_on_login_screen", null, 3, 182),
        )
    }
}
