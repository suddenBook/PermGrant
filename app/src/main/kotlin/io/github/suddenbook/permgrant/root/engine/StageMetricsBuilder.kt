package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.model.StageUserMetrics
import java.util.TreeMap

/**
 * Collects one user's counters for one stage. Every failure is counted, but only a bounded sample of their
 * descriptions is kept, so a systematic failure cannot grow the report without limit.
 */
class StageMetricsBuilder(private val userId: Int) {
    private var packagesEvaluated = 0
    private var actionable = 0
    private var alreadyClean = 0
    private var allowlisted = 0
    private var flagsCleared = 0
    private var uidConflictsFixed = 0
    private var expectedSkipped = 0
    private var failed = 0
    private val breakdown = TreeMap<String, Int>()
    private val errorSamples = ArrayList<String>()

    /** Counts a package the stage actually looked at. */
    fun packageEvaluated() {
        packagesEvaluated++
    }

    /** Counts an item that already is in the wanted state. */
    fun clean() {
        alreadyClean++
    }

    /** Counts an item that was changed, or would be changed in an audit, optionally under a breakdown key. */
    fun actionable(key: String? = null, uidConflictFixed: Boolean = false) {
        actionable++
        if (uidConflictFixed) uidConflictsFixed++
        if (key != null) tally(key)
    }

    /** Counts an item that is left alone on purpose, optionally under a breakdown key that says why. */
    fun skipped(key: String? = null) {
        expectedSkipped++
        if (key != null) tally(key)
    }

    /** Counts a failure and keeps its description while there is room for another sample. */
    fun fail(sample: String) {
        failed++
        if (errorSamples.size < MAX_ERROR_SAMPLES) {
            val fits = sample.length <= MAX_SAMPLE_LENGTH
            errorSamples.add(if (fits) sample else sample.take(MAX_SAMPLE_LENGTH - 1) + "…")
        }
    }

    /** Counts a failed call on [subject]. */
    fun fail(subject: String, error: Throwable) {
        fail("$subject -> ${describeError(error)}")
    }

    /** Counts a restricted permission that had to be allowlisted before its grant. */
    fun allowlisted() {
        allowlisted++
    }

    /** Counts a permission whose blocking flags were cleared, or would be in an audit. */
    fun flagsCleared() {
        flagsCleared++
    }

    /** Books the outcome of one AppOps enforcement under the op's name. */
    fun record(outcome: AppOpModeEnforcer.Outcome, packageName: String, opName: String) {
        when (outcome.status) {
            AppOpModeEnforcer.Status.ALREADY_ALLOWED -> clean()
            AppOpModeEnforcer.Status.WOULD_GRANT -> actionable(opName)
            AppOpModeEnforcer.Status.GRANTED -> actionable(opName, outcome.uidConflictFixed)
            AppOpModeEnforcer.Status.FOLLOWS_PERMISSION -> skipped(FOLLOWS_PERMISSION_KEY)
            AppOpModeEnforcer.Status.FAILED -> fail("$packageName | $opName -> ${outcome.errorMessage}")
        }
    }

    /** Freezes the counters into the metrics the report carries. */
    fun build(): StageUserMetrics = StageUserMetrics(
        userId = userId,
        packagesEvaluated = packagesEvaluated,
        actionableCount = actionable,
        alreadyCleanCount = alreadyClean,
        allowlistedCount = allowlisted,
        flagsClearedCount = flagsCleared,
        uidConflictsFixedCount = uidConflictsFixed,
        expectedSkippedCount = expectedSkipped,
        failedCount = failed,
        breakdownByKey = TreeMap(breakdown),
        errorSamples = errorSamples.toList(),
    )

    private fun tally(key: String) {
        breakdown[key] = (breakdown[key] ?: 0) + 1
    }

    companion object {
        /** Error descriptions kept per user per stage. */
        const val MAX_ERROR_SAMPLES: Int = 10

        /** Longest error description kept; longer ones are cut. */
        const val MAX_SAMPLE_LENGTH: Int = 240

        /** Breakdown key for ops that are left to the runtime permission their mode follows. */
        const val FOLLOWS_PERMISSION_KEY: String = "FOLLOWS_PERMISSION"
    }
}
