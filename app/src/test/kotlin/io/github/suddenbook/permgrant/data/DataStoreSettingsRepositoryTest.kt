package io.github.suddenbook.permgrant.data

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import io.github.suddenbook.permgrant.model.StageId
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Runs the repository against a real DataStore file to pin down atomic updates and the fallbacks to defaults. */
@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreSettingsRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun missingFileReadsAsDefaults() = runTest {
        val repository = repositoryOn(File(folder.root, "settings.json"))

        assertEquals(PersistedAppSettings(), repository.settings.first())
    }

    @Test
    fun updatesIssuedTogetherAllSurviveAndReachTheFile() = runTest {
        val file = File(folder.root, "settings.json")
        val repository = repositoryOn(file)

        listOf(
            launch { repository.update { it.copy(stages = it.stages.withStage(StageId.BATTERY_WHITELIST, true)) } },
            launch { repository.update { it.copy(scope = it.scope.withExclusionToggled("com.example.kept")) } },
            launch { repository.update { it.copy(scope = it.scope.copy(includeSystem = false)) } },
        ).joinAll()

        val stored = repository.settings.first()
        assertTrue(stored.stages.batteryWhitelist)
        assertEquals(setOf("com.example.kept"), stored.scope.excludedPackages)
        assertFalse(stored.scope.includeSystem)
        assertEquals(stored, PersistedAppSettingsSerializer.readFrom(file.inputStream()))
    }

    @Test
    fun updateReturnsWhatIsStoredAfterEarlierUpdates() = runTest {
        val repository = repositoryOn(File(folder.root, "settings.json"))
        // Started in place, so this change is already queued in the store when the second update is issued.
        launch(start = CoroutineStart.UNDISPATCHED) {
            repository.update { it.copy(scope = it.scope.withExclusionToggled("com.example.first")) }
        }

        val stored = repository.update { it }

        assertEquals(setOf("com.example.first"), stored.scope.excludedPackages)
    }

    @Test
    fun corruptFileIsReplacedByDefaults() = runTest {
        val file = File(folder.root, "settings.json").apply { writeText("{\"scope\": 7") }
        val repository = repositoryOn(file)

        assertEquals(PersistedAppSettings(), repository.settings.first())

        val stored = repository.update { it.copy(scope = it.scope.copy(includeThirdParty = false)) }
        assertEquals(stored, PersistedAppSettingsSerializer.readFrom(file.inputStream()))
    }

    @Test
    fun unreadableFileReadsAsDefaults() = runTest {
        val repository = repositoryOn(folder.newFolder("not-a-file"))

        assertEquals(PersistedAppSettings(), repository.settings.first())
    }

    @Test
    fun streamCatchesUpOnceAnUnreadableFileCanBeReadAgain() = runTest {
        val stored = PersistedAppSettings(scope = GrantScopeConfig(excludedPackages = setOf("com.example.bank")))
        val file = folder.newFolder("settings.json")
        val repository = repositoryOn(file)
        val seen = mutableListOf<PersistedAppSettings>()
        backgroundScope.launch { repository.settings.collect { seen += it } }
        runCurrent()
        assertEquals(listOf(PersistedAppSettings()), seen)

        // The directory that stood in the way goes, and a readable file takes its place.
        assertTrue(file.delete())
        file.outputStream().use { PersistedAppSettingsSerializer.writeTo(stored, it) }
        advanceTimeBy(READ_RETRY_WINDOW_MS)
        runCurrent()

        assertEquals(stored, seen.last())
    }

    private fun TestScope.repositoryOn(file: File) = DataStoreSettingsRepository(
        DataStoreFactory.create(
            serializer = PersistedAppSettingsSerializer,
            corruptionHandler = ReplaceFileCorruptionHandler { PersistedAppSettingsSerializer.defaultValue },
            scope = backgroundScope,
            produceFile = { file },
        ),
    )

    private companion object {
        /** Comfortably longer than the pause the repository takes before it reads again. */
        const val READ_RETRY_WINDOW_MS = 10_000L
    }
}
