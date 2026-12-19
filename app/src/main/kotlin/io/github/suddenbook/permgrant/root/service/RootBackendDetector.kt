package io.github.suddenbook.permgrant.root.service

import android.os.Process
import io.github.suddenbook.permgrant.root.binder.common.ProcessCommandRunner

/**
 * Detects the active root implementation label inside the privileged root process.
 */
object RootBackendDetector {
    /**
     * Queries `su -v` best-effort and formats a concise root backend label for the status header.
     *
     * @return Detected root manager label such as "KernelSU 3.4.2" or "Root (uid 0)" (shape: scalar String, units: display label).
     */
    fun detectRootBackendName(): String {
        val uid = Process.myUid()
        if (uid != 0) return "Unprivileged (uid $uid)"

        val rawVersion = runCatching {
            val result = ProcessCommandRunner.run("su", "-v", timeoutSeconds = 5L)
            if (result.timedOut) "" else result.output.trim()
        }.getOrNull().orEmpty()

        return formatSuVersionOutput(rawVersion)
    }

    /**
     * Normalizes raw `su -v` stdout into a clean human-readable backend string.
     *
     * @param rawOutput Raw stdout returned by `su -v` (shape: scalar String, units: UTF-8 text).
     * @return Clean display label (shape: scalar String, units: display label).
     */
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
}
