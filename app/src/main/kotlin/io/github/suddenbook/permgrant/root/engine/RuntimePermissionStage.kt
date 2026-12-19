package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.core.computePermissionGrantOrder
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway

/**
 * Stage 1: Audits or grants all declared dangerous runtime permissions, allowlists restricted
 * permissions when needed, and clears blocking or transient permission flags.
 */
class RuntimePermissionStage(
    private val packageGateway: PackageGateway,
    private val permissionGateway: PermissionGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.RUNTIME_PERMISSIONS

    /**
     * Executes runtime permission auditing or granting across every targeted Android user profile.
     *
     * @param context Shared execution context with scoped packages and dry-run flag (shape: scalar StageExecutionContext, units: execution context).
     * @param onProgress Progress callback invoked per package (shape: function (Int, Int, Int) -> Unit, units: progress event).
     * @return Per-user counters for runtime permissions (shape: scalar StageExecutionResult, units: stage result).
     */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val startMs = context.nowMs()
        val dryRun = context.config.dryRun
        val userResults = ArrayList<StageUserMetrics>(context.userIds.size)

        for (userId in context.userIds) {
            if (context.isCancelled()) break
            val packages = context.packagesByUser[userId].orEmpty()
            var actionable = 0
            var alreadyClean = 0
            var allowlisted = 0
            var flagsCleared = 0
            var failed = 0
            val errors = ArrayList<String>()

            if (packages.isEmpty()) {
                onProgress(userId, 1, 1)
            }

            packages.forEachIndexed { index, app ->
                if (context.isCancelled()) return@forEachIndexed
                val dangerousPerms = app.requestedPermissions
                    .filter { perm -> permissionGateway.isDangerousPermission(perm) }
                    .sortedBy(::computePermissionGrantOrder)

                for (perm in dangerousPerms) {
                    val granted = runCatching {
                        packageGateway.checkPermission(perm, app.packageName, userId) ==
                            PermissionFlagConstants.PERMISSION_GRANTED
                    }.getOrDefault(false)

                    val flags = runCatching {
                        permissionGateway.getPermissionFlags(app.packageName, perm, userId)
                    }.getOrDefault(0)

                    val isFixed = (flags and PermissionFlagConstants.FIXED_PERMISSION_FLAGS) != 0
                    val needsGrant = !granted
                    val hasClearableBlockingFlags =
                        !isFixed && (flags and PermissionFlagConstants.CLEAR_BLOCKING_FLAGS) != 0

                    if (!needsGrant && !hasClearableBlockingFlags) {
                        alreadyClean++
                        continue
                    }

                    if (dryRun) {
                        actionable++
                        if (hasClearableBlockingFlags) flagsCleared++
                        continue
                    }

                    if (needsGrant) {
                        val grantAttempt = attemptGrantWithAllowlistFallback(app.packageName, perm, userId)
                        if (grantAttempt.allowlisted) allowlisted++
                        if (!grantAttempt.succeeded) {
                            failed++
                            if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                                errors.add("${app.packageName} | $perm -> ${grantAttempt.error}")
                            }
                            continue
                        }
                        actionable++
                    }

                    val postFlags = runCatching {
                        permissionGateway.getPermissionFlags(app.packageName, perm, userId)
                    }.getOrDefault(0)
                    val postFixed = (postFlags and PermissionFlagConstants.FIXED_PERMISSION_FLAGS) != 0
                    val flagsToClear = if (postFixed) 0 else (postFlags and PermissionFlagConstants.CLEAR_BLOCKING_FLAGS)
                    if (flagsToClear != 0) {
                        val cleared = runCatching {
                            permissionGateway.updatePermissionFlags(
                                packageName = app.packageName,
                                permissionName = perm,
                                flagMask = flagsToClear,
                                flagValues = 0,
                                userId = userId,
                            )
                        }.isSuccess
                        if (cleared) {
                            flagsCleared++
                            if (!needsGrant) actionable++
                        }
                    }
                }
                onProgress(userId, index + 1, packages.size)
            }

            userResults.add(
                StageUserMetrics(
                    userId = userId,
                    packagesEvaluated = packages.size,
                    actionableCount = actionable,
                    alreadyCleanCount = alreadyClean,
                    allowlistedCount = allowlisted,
                    flagsClearedCount = flagsCleared,
                    failedCount = failed,
                    errorSamples = errors,
                ),
            )
        }

        return StageExecutionResult(
            stageId = stageId,
            dryRun = dryRun,
            elapsedMs = (context.nowMs() - startMs).coerceAtLeast(0L),
            perUserMetrics = userResults,
        )
    }

    private data class GrantAttempt(
        val succeeded: Boolean,
        val allowlisted: Boolean = false,
        val error: String? = null,
    )

    /**
     * Grants a runtime permission and retries after allowlisting restricted permissions when rejected.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param permissionName Dangerous permission name (shape: scalar String, units: permission identifier).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return Outcome recording success, allowlist usage, and any terminal error (shape: scalar GrantAttempt, units: attempt record).
     */
    private fun attemptGrantWithAllowlistFallback(
        packageName: String,
        permissionName: String,
        userId: Int,
    ): GrantAttempt {
        val firstError = runCatching {
            permissionGateway.grantRuntimePermission(packageName, permissionName, userId)
            return GrantAttempt(succeeded = true)
        }.exceptionOrNull()

        return try {
            val addedSystem = runCatching {
                permissionGateway.addAllowlistedRestrictedPermission(
                    packageName = packageName,
                    permissionName = permissionName,
                    whitelistFlags = PermissionFlagConstants.FLAG_PERMISSION_WHITELIST_SYSTEM,
                    userId = userId,
                )
            }.getOrDefault(false)
            val addedInstaller = if (!addedSystem) {
                runCatching {
                    permissionGateway.addAllowlistedRestrictedPermission(
                        packageName = packageName,
                        permissionName = permissionName,
                        whitelistFlags = PermissionFlagConstants.FLAG_PERMISSION_WHITELIST_INSTALLER,
                        userId = userId,
                    )
                }.getOrDefault(false)
            } else {
                false
            }
            if (!addedSystem && !addedInstaller && firstError != null) {
                return GrantAttempt(
                    succeeded = false,
                    error = "${firstError.javaClass.simpleName}: ${firstError.message}",
                )
            }
            permissionGateway.grantRuntimePermission(packageName, permissionName, userId)
            GrantAttempt(succeeded = true, allowlisted = true)
        } catch (retryError: Throwable) {
            val chosen = if (retryError.message.isNullOrBlank() && firstError != null) firstError else retryError
            val detail = "${chosen.javaClass.simpleName}: ${chosen.message}"
            GrantAttempt(succeeded = false, error = detail)
        }
    }
}
