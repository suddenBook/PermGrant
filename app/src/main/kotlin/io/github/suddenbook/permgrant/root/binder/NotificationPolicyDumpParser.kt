package io.github.suddenbook.permgrant.root.binder

private const val SECTION_START = "Allowed condition providers:"
private val SECTION_END_PREFIXES = listOf("All condition providers", "Has user set:")
private val APPROVED_LINE =
    Regex("""^(.*)\(user: (-?\d+) isPrimary: (?:true|false)(?: isUserSet: (?:true|false))?\)$""")
private val APPROVED_UIDS_LINE = Regex("""^Approved uids for user -?\d+: \[.*]$""")

/**
 * Extracts, per user, the packages approved for Do Not Disturb access from the text of `dumpsys notification`.
 *
 * Returns null when the section is missing, cut off, or holds a line of an unknown shape, so that an unreadable
 * dump is never mistaken for "nobody is approved".
 */
internal fun parseNotificationPolicyAccessDump(dump: String): Map<Int, Set<String>>? {
    val approvedByUser = HashMap<Int, MutableSet<String>>()
    var inSection = false
    for (rawLine in dump.lineSequence()) {
        val line = rawLine.trim()
        if (!inSection) {
            inSection = line == SECTION_START
            continue
        }
        if (SECTION_END_PREFIXES.any { prefix -> line.startsWith(prefix) }) return approvedByUser
        if (line.isEmpty() || APPROVED_UIDS_LINE.matches(line)) continue

        val match = APPROVED_LINE.matchEntire(line) ?: return null
        val userId = match.groupValues[2].toIntOrNull() ?: return null
        val approved = approvedByUser.getOrPut(userId) { LinkedHashSet() }
        for (entry in match.groupValues[1].split(':')) {
            val packageName = entry.substringBefore('/').trim()
            if (packageName.isNotEmpty()) approved.add(packageName)
        }
    }
    return null
}
