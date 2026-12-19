package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration

/** Holds immutable preloaded device state and shared caches reused across all stages of one run. */
class StageExecutionContext(
    val config: RunConfiguration,
    val userIds: List<Int>,
    val packagesByUser: Map<Int, List<InstalledAppDescriptor>>,
    val appOpsCatalog: List<AppOpDescriptor>,
    val isCancelled: () -> Boolean = { false },
    val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    /** AppOp lookup indexed by numeric opCode. */
    val appOpsByCode: Map<Int, AppOpDescriptor> = appOpsCatalog.associateBy { it.opCode }

    /** AppOp lookup indexed by canonical internal opName. */
    val appOpsByName: Map<String, AppOpDescriptor> =
        appOpsCatalog.filter { it.opName.isNotEmpty() }.associateBy { it.opName }

    /** Resolves an AppOp's numeric opCode by canonical internal name without hardcoding indices. */
    fun findOpCodeByName(opName: String): Int? = appOpsByName[opName]?.opCode
}
