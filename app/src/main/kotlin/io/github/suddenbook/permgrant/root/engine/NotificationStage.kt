package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.root.gateway.NotificationGateway

/**
 * Stage 3: Enables package notifications for apps declaring POST_NOTIFICATIONS or targeting SDK < 33,
 * reporting SDK 33+ non-declaring apps and those whose notifications the user hides as expected skips.
 *
 * Every package ends in exactly one status. The POST_NOTIFICATION op is not written: its mode follows the
 * permission that enabling notifications grants.
 */
class NotificationStage(
    private val notificationGateway: NotificationGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.NOTIFICATIONS

    /** Audits or enables app notification posting across every targeted user profile. */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult = context.runStage(stageId, onProgress) { pass ->
        val metrics = pass.metrics
        pass.forEachPackage { app ->
            if (app.hasHiddenNotifications) {
                metrics.skipped(HIDDEN_KEY)
                return@forEachPackage
            }
            val subject = app.packageName
            val enabled = metrics.read(subject) {
                notificationGateway.areNotificationsEnabledForPackage(app.packageName, app.uid)
            } ?: return@forEachPackage

            when {
                enabled -> metrics.clean()
                !mayPost(app) -> metrics.skipped()
                context.config.dryRun -> metrics.actionable()
                else -> {
                    val written = metrics.write(subject) {
                        notificationGateway.setNotificationsEnabledForPackage(app.packageName, app.uid, true)
                    }
                    if (!written) return@forEachPackage
                    val enabledNow = metrics.read(subject) {
                        notificationGateway.areNotificationsEnabledForPackage(app.packageName, app.uid)
                    } ?: return@forEachPackage
                    if (enabledNow) {
                        metrics.actionable()
                    } else {
                        metrics.fail("$subject -> still disabled after enabling (targetSdk=${app.targetSdkVersion})")
                    }
                }
            }
        }
    }

    companion object {
        /** Breakdown key for apps whose notifications stay off, because the user hides them in the Security app. */
        const val HIDDEN_KEY: String = "NOTIFICATIONS_HIDDEN"

        /** Apps targeting an older SDK post without declaring the notification permission. */
        private const val FIRST_SDK_WITH_NOTIFICATION_PERMISSION: Int = 33

        /** Tells whether an app can post notifications once nothing holds them back. */
        fun mayPost(app: InstalledAppDescriptor): Boolean =
            app.targetSdkVersion < FIRST_SDK_WITH_NOTIFICATION_PERMISSION ||
                PermissionFlagConstants.PERMISSION_POST_NOTIFICATIONS in app.requestedPermissions
    }
}
