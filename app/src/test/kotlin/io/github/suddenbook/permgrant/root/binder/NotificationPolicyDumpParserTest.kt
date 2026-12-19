package io.github.suddenbook.permgrant.root.binder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Verifies that the Do Not Disturb approval lists are read per user from the notification service dump across
 * the dump formats in the field, and that an unreadable dump is reported as such.
 */
class NotificationPolicyDumpParserTest {
    @Test
    fun readsApprovedPackagesPerUserFromACurrentDump() {
        val dump = """
            |  Zen Log (stuff: before the section)
            |      com.before:com.section (user: 0 isPrimary: true)
            |
            |  Condition providers:
            |    Allowed condition providers:
            |      com.a:com.b:com.c (user: 0 isPrimary: true)
            |      com.d:com.b (user: 0 isPrimary: false)
            |    Approved uids for user 0: [10369, 10374]
            |      com.google.android.ext.services (user: 95 isPrimary: false)
            |    Approved uids for user 95: []
            |      com.google.android.ext.services (user: 150 isPrimary: false)
            |    Approved uids for user 150: [15010342]
            |    Has user set:
            |      userId=0 value={com.after=true}
            |    All condition providers (1) enabled for current profiles:
            |      com.after.section (user: 0 isPrimary: true)
        """.trimMargin()

        assertEquals(
            mapOf(
                0 to setOf("com.a", "com.b", "com.c", "com.d"),
                95 to setOf("com.google.android.ext.services"),
                150 to setOf("com.google.android.ext.services"),
            ),
            parseNotificationPolicyAccessDump(dump),
        )
    }

    @Test
    fun readsTheOlderFormatWithUserSetMarkersAndNoApprovedUidLines() {
        val dump = """
            |    Allowed condition providers:
            |      com.a:com.b (user: 0 isPrimary: true isUserSet: true)
            |      com.c (user: 10 isPrimary: true isUserSet: false)
            |      com.d (user: 10 isPrimary: false)
            |    All condition providers (0) enabled for current profiles:
        """.trimMargin()

        assertEquals(
            mapOf(0 to setOf("com.a", "com.b"), 10 to setOf("com.c", "com.d")),
            parseNotificationPolicyAccessDump(dump),
        )
    }

    @Test
    fun keepsOnlyThePackageOfComponentEntriesAndToleratesEmptyLists() {
        val dump = """
            |    Allowed condition providers:
            |      com.a/com.a.RuleService:com.b/.Provider:com.c (user: 0 isPrimary: true)
            |       (user: 10 isPrimary: true)
            |    Has user set:
        """.trimMargin()

        assertEquals(
            mapOf(0 to setOf("com.a", "com.b", "com.c"), 10 to emptySet()),
            parseNotificationPolicyAccessDump(dump),
        )
    }

    @Test
    fun treatsASectionWithoutEntriesAsNobodyApproved() {
        val dump = """
            |    Allowed condition providers:
            |    Has user set:
        """.trimMargin()

        assertEquals(emptyMap<Int, Set<String>>(), parseNotificationPolicyAccessDump(dump))
    }

    @Test
    fun reportsADumpWithoutTheSectionAsUnusable() {
        assertNull(parseNotificationPolicyAccessDump(""))
        assertNull(parseNotificationPolicyAccessDump("Can't find service: notification"))
        assertNull(
            parseNotificationPolicyAccessDump(
                """
                |    Allowed notification listeners:
                |      com.a/com.a.Listener (user: 0 isPrimary: true)
                |    All notification listeners (1) enabled for current profiles:
                """.trimMargin(),
            ),
        )
    }

    @Test
    fun reportsACutOffSectionAsUnusable() {
        val dump = """
            |    Allowed condition providers:
            |      com.a:com.b (user: 0 isPrimary: true)
            |      com.c (user: 10 isPri
        """.trimMargin()

        assertNull(parseNotificationPolicyAccessDump(dump))
        assertNull(parseNotificationPolicyAccessDump(dump.lineSequence().take(2).joinToString("\n")))
    }

    @Test
    fun reportsALineOfUnknownShapeAsUnusable() {
        val dump = """
            |    Allowed condition providers:
            |      com.a:com.b (user: 0 isPrimary: true)
            |      approved=[com.c] for user 10
            |    Has user set:
        """.trimMargin()

        assertNull(parseNotificationPolicyAccessDump(dump))
    }
}
