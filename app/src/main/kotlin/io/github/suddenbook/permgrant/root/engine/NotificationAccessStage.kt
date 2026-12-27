package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.root.gateway.NotificationGateway
import io.github.suddenbook.permgrant.root.gateway.NotificationPolicyAccess
import io.github.suddenbook.permgrant.root.gateway.PackageGateway

/**
 * Stage 4: Audits or grants NotificationListenerService access for installed listener components,
 * Do Not Disturb (Notification Policy) access for declaring packages, and sensitive-notification access.
 *
 * Grants are counted from what the platform reports afterwards, read once per user, and not from the fact that the
 * call returned.
 *
 * @param reconnectsListeners true where the platform refuses to connect the listener of an app that may not autostart
 * and does not try again once it may. A grant run then has it try again, also for listeners approved long ago.
 */
class NotificationAccessStage(
    private val packageGateway: PackageGateway,
    private val notificationGateway: NotificationGateway,
    private val reconnectsListeners: Boolean = false,
) : PermissionStage {
    override val stageId: StageId = StageId.NOTIFICATION_ACCESS

    /** Audits or grants NotificationListenerService components and DND policy access per user. */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val dryRun = context.config.dryRun
        val receiveSensitiveOp = context.findOpCodeByName(RECEIVE_SENSITIVE_KEY)
        // One read answers for every user, so it is kept across users and replaced only after a change.
        var policyAccess: NotificationPolicyAccess? = null

        return context.runStage(stageId, onProgress) { pass ->
            val metrics = pass.metrics
            val userId = pass.userId
            val listeners = readListeners(pass)
            val enabledOwners = LinkedHashSet<InstalledAppDescriptor>()
            val listenerGrants = ArrayList<Pair<InstalledAppDescriptor, ServiceComponentDescriptor>>()
            val policyGrants = ArrayList<String>()

            if (policyAccess == null && pass.packages.any(::requestsPolicyAccess)) {
                policyAccess = metrics.read("user $userId (DND access)") {
                    notificationGateway.readNotificationPolicyAccess()
                }
            }
            // Null after a failed read: the failure is counted above and DND access is left alone for this user.
            val policyAccessBefore = policyAccess

            pass.forEachPackage { app ->
                for (component in listeners.byPackage[app.packageName].orEmpty()) {
                    when {
                        component in listeners.enabled -> {
                            metrics.clean()
                            enabledOwners.add(app)
                        }
                        dryRun -> {
                            metrics.actionable(LISTENER_KEY)
                            enabledOwners.add(app)
                        }
                        else -> {
                            val written = metrics.write(component.flatten()) {
                                notificationGateway.setNotificationListenerAccessGranted(component, userId, true)
                            }
                            if (written) listenerGrants.add(app to component)
                        }
                    }
                }

                if (policyAccessBefore == null || !requestsPolicyAccess(app)) return@forEachPackage
                val subject = "${app.packageName} (DND)"
                val granted = gatewayCall { policyAccessBefore.isGranted(app.packageName, userId) }
                    .getOrElse { error ->
                        metrics.fail(subject, error)
                        return@forEachPackage
                    }
                when {
                    granted == true -> metrics.clean()
                    dryRun && granted == null -> metrics.skipped(DND_UNVERIFIABLE_KEY)
                    dryRun -> metrics.actionable(DND_KEY)
                    else -> {
                        val written = metrics.write(subject) {
                            notificationGateway.setNotificationPolicyAccessGranted(app.packageName, userId, true)
                        }
                        if (written) policyGrants.add(app.packageName)
                    }
                }
            }

            if (listenerGrants.isNotEmpty()) {
                val reread = gatewayCall { notificationGateway.getEnabledNotificationListeners(userId) }
                val enabledNow = reread.getOrNull()
                val rereadError = reread.exceptionOrNull()
                for ((app, component) in listenerGrants) {
                    when {
                        rereadError != null -> metrics.fail("${component.flatten()} (grant not verified)", rereadError)
                        enabledNow != null && component in enabledNow -> {
                            metrics.actionable(LISTENER_KEY)
                            enabledOwners.add(app)
                        }
                        else -> metrics.fail("${component.flatten()} -> still not enabled after the grant")
                    }
                }
            }
            if (reconnectsListeners && !dryRun && !context.shouldStop()) reconnectListeners(pass, listeners)

            if (receiveSensitiveOp != null) {
                for (owner in enabledOwners) {
                    if (context.shouldStop()) break
                    if (!UidClassifier.isAppUid(owner.uid)) continue
                    metrics.record(
                        outcome = context.appOps.ensureAllowed(receiveSensitiveOp, owner),
                        packageName = owner.packageName,
                        opName = RECEIVE_SENSITIVE_KEY,
                    )
                }
            }

            if (policyGrants.isNotEmpty()) {
                val reread = gatewayCall { notificationGateway.readNotificationPolicyAccess() }
                reread.getOrNull()?.let { policyAccess = it }
                for (packageName in policyGrants) {
                    val subject = "$packageName (DND)"
                    // A read-back that fails leaves the grant unverified, which is a failure of that grant.
                    val granted = gatewayCall { reread.getOrThrow().isGranted(packageName, userId) }
                        .getOrElse { error ->
                            metrics.fail("$subject (grant not verified)", error)
                            continue
                        }
                    when (granted) {
                        true -> metrics.actionable(DND_KEY)
                        false -> metrics.fail("$subject -> access still not granted after the change")
                        null -> metrics.actionable(DND_UNVERIFIED_KEY)
                    }
                }
            }
        }
    }

    private class Listeners(
        val byPackage: Map<String, List<ServiceComponentDescriptor>>,
        val enabled: Set<ServiceComponentDescriptor>,
    )

    /**
     * Reads which listener services the user's scoped packages have and which are enabled. When either query fails,
     * the failure is counted and no listener is audited, because a missing answer says nothing about any of them.
     */
    private fun readListeners(pass: StageUserPass): Listeners {
        val nothing = Listeners(emptyMap(), emptySet())
        val installed = pass.metrics.read("user ${pass.userId} (listener services)") {
            packageGateway.queryNotificationListenerServices(pass.userId)
        } ?: return nothing
        val enabled = pass.metrics.read("user ${pass.userId} (enabled listeners)") {
            notificationGateway.getEnabledNotificationListeners(pass.userId)
        } ?: return nothing
        return Listeners(installed.groupBy { it.packageName }, enabled)
    }

    /**
     * Repeats the grant of one listener that is approved already. After every grant the platform connects all approved
     * listeners of the user that are not connected yet, so one is enough. The app gains nothing it did not have, which
     * is why only a failure is counted.
     */
    private fun reconnectListeners(pass: StageUserPass, listeners: Listeners) {
        val approved = pass.packages.firstNotNullOfOrNull { app ->
            listeners.byPackage[app.packageName]?.firstOrNull { component -> component in listeners.enabled }
        } ?: return
        pass.metrics.write("${approved.flatten()} (reconnect)") {
            notificationGateway.setNotificationListenerAccessGranted(approved, pass.userId, true)
        }
    }

    private fun requestsPolicyAccess(app: InstalledAppDescriptor): Boolean =
        PermissionFlagConstants.PERMISSION_ACCESS_NOTIFICATION_POLICY in app.requestedPermissions

    companion object {
        /** Breakdown key for listener components that were or would be enabled. */
        const val LISTENER_KEY: String = "NOTIFICATION_LISTENER"

        /** Breakdown key and op name for sensitive-notification access of listener owners. */
        const val RECEIVE_SENSITIVE_KEY: String = "RECEIVE_SENSITIVE_NOTIFICATIONS"

        /** Breakdown key for DND access that was or would be granted. */
        const val DND_KEY: String = "DND_POLICY_ACCESS"

        /** Breakdown key for DND access an audit cannot judge, because the platform hides that user's state. */
        const val DND_UNVERIFIABLE_KEY: String = "DND_UNVERIFIABLE"

        /** Breakdown key for DND access that was granted without a way to read the result back. */
        const val DND_UNVERIFIED_KEY: String = "DND_POLICY_ACCESS_UNVERIFIED"
    }
}
