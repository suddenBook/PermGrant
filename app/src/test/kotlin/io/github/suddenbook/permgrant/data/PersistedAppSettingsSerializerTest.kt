package io.github.suddenbook.permgrant.data

import androidx.datastore.core.CorruptionException
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import io.github.suddenbook.permgrant.model.StageToggleConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Verifies the on-disk settings format: lossless, tolerant of unknown keys, and loud about undecodable bytes. */
class PersistedAppSettingsSerializerTest {
    @Test
    fun writtenSettingsReadBackUnchanged() = runTest {
        val settings = PersistedAppSettings(
            scope = GrantScopeConfig(
                includeThirdParty = true,
                includeSystem = false,
                allRunningUsers = false,
                excludedPackages = setOf("com.example.bank", "com.example.wallet"),
            ),
            stages = StageToggleConfig(
                notifications = false,
                includeHazardousAppOps = true,
                batteryWhitelist = true,
            ),
        )

        val written = ByteArrayOutputStream().also { PersistedAppSettingsSerializer.writeTo(settings, it) }

        assertEquals(settings, PersistedAppSettingsSerializer.readFrom(written.toByteArray().inputStream()))
    }

    @Test
    fun unknownKeysAreIgnored() = runTest {
        val json = """
            {"scope":{"includeSystem":false,"futureScopeFlag":3},"useDynamicColor":true,"futureSection":{"a":[1,2]}}
        """.trimIndent()

        val decoded = PersistedAppSettingsSerializer.readFrom(json.byteInputStream())

        assertEquals(PersistedAppSettings(scope = GrantScopeConfig(includeSystem = false)), decoded)
    }

    @Test
    fun settingsStoredBeforeTheHyperOsStagesExistedKeepTheirValuesAndGetTheDefaultsOfTheRest() = runTest {
        val json = """
            {"scope":{"includeThirdParty":true,"includeSystem":false,"allRunningUsers":true,
            "excludedPackages":["com.example.bank"]},"stages":{"runtimePermissions":true,"appOps":true,
            "includeUndeclaredAppOps":false,"includeHazardousAppOps":true,"notifications":false,
            "notificationAccess":true,"backgroundData":true,"autoRevokeHibernation":true,
            "restrictedSettings":true,"batteryWhitelist":true}}
        """.trimIndent()

        val decoded = PersistedAppSettingsSerializer.readFrom(json.byteInputStream())

        assertEquals(
            GrantScopeConfig(includeSystem = false, excludedPackages = setOf("com.example.bank")),
            decoded.scope,
        )
        assertEquals(
            StageToggleConfig(
                includeUndeclaredAppOps = false,
                includeHazardousAppOps = true,
                notifications = false,
                batteryWhitelist = true,
                hyperOsPermissions = true,
                includeSensitiveHyperOsSwitches = true,
                hyperOsAutostart = true,
                hyperOsGrantRecord = true,
                hyperOsNotificationDisplay = true,
                includeNotificationSounds = true,
                hyperOsNetwork = true,
                hyperOsBattery = false,
            ),
            decoded.stages,
        )
    }

    @Test
    fun undecodableInputIsReportedAsCorruption() = runTest {
        val corruptInputs = listOf("", "{", "not json at all", """{"scope":7}""", """{"stages":{"appOps":"maybe"}}""")

        for (input in corruptInputs) {
            assertTrue("Expected corruption for <$input>", readIsReportedAsCorruption(input))
        }
    }

    private suspend fun readIsReportedAsCorruption(input: String): Boolean =
        try {
            PersistedAppSettingsSerializer.readFrom(input.byteInputStream())
            false
        } catch (_: CorruptionException) {
            true
        }
}
