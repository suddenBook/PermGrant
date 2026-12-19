package io.github.suddenbook.permgrant.root.binder.common

/**
 * Absolute locations of the platform tools the root process runs, so that no PATH lookup decides which binary starts.
 */
object SystemToolPaths {
    /** Generic entry point into SystemServer shell commands. */
    const val CMD: String = "/system/bin/cmd"

    /** Package manager shell front end. */
    const val PM: String = "/system/bin/pm"

    /** Service state dumper. */
    const val DUMPSYS: String = "/system/bin/dumpsys"

    /** Where root managers install their su binary, in the order they are probed. */
    val SU_CANDIDATES: List<String> = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/debug_ramdisk/su",
    )
}
