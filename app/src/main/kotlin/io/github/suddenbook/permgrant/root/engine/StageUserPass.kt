package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.model.InstalledAppDescriptor

/**
 * One user's pass of a stage: the packages in scope, the counters they feed, and the loop that visits them until
 * the run is cancelled.
 */
class StageUserPass internal constructor(
    val userId: Int,
    val packages: List<InstalledAppDescriptor>,
    private val context: StageExecutionContext,
    private val onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
) {
    /** The counters of this user for the running stage. */
    val metrics = StageMetricsBuilder(userId)

    /** Visits the packages in order, counting each one it visited, and stops before the next once cancelled. */
    fun forEachPackage(visit: (InstalledAppDescriptor) -> Unit) {
        if (packages.isEmpty()) {
            onProgress(userId, 1, 1)
            return
        }
        for ((index, app) in packages.withIndex()) {
            if (context.shouldStop()) return
            visit(app)
            metrics.packageEvaluated()
            onProgress(userId, index + 1, packages.size)
        }
    }
}
