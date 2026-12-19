package io.github.suddenbook.permgrant.root.engine

import android.os.Process
import io.github.suddenbook.permgrant.root.binder.common.ProcessCommandRunner
import io.github.suddenbook.permgrant.root.binder.common.SystemToolPaths
import java.io.File

/**
 * Detects the active root implementation label inside the privileged root process.
 */
object RootBackendDetector {
    /** Queries `su -v` best-effort and formats a concise root backend label for the status header. */
    fun detectRootBackendName(): String {
        val uid = Process.myUid()
        if (uid != 0) return "Unprivileged (uid $uid)"
        return formatSuVersionOutput(readSuVersion())
    }

    /** Picks the first su binary that exists among the known install locations, so no PATH lookup is involved. */
    internal fun findSuBinary(exists: (String) -> Boolean = { path -> File(path).exists() }): String? =
        SystemToolPaths.SU_CANDIDATES.firstOrNull(exists)

    /** Normalizes raw `su -v` stdout into a clean human-readable backend string. */
    internal fun formatSuVersionOutput(rawOutput: String): String {
        val line = rawOutput.lineSequence().firstOrNull()?.trim().orEmpty()
        if (line.isEmpty()) return "Root (uid 0)"
        val colonParts = line.split(":", limit = 2)
        if (colonParts.size == 2) {
            val version = colonParts[0].trim()
            val backend = colonParts[1].trim()
            if (backend.isNotEmpty() && version.isNotEmpty()) {
                return "$backend $version"
            }
        }
        return line
    }

    private fun readSuVersion(): String {
        val suBinary = findSuBinary() ?: return ""
        return try {
            val result = ProcessCommandRunner.run(suBinary, "-v", timeoutSeconds = SU_TIMEOUT_SECONDS)
            // A su without a version option answers with an error text, which is no version.
            if (result.timedOut || result.exitCode != 0) "" else result.output.trim()
        } catch (_: Exception) {
            ""
        }
    }

    private const val SU_TIMEOUT_SECONDS: Long = 5L
}
