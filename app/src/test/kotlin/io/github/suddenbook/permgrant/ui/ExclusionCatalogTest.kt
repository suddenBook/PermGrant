package io.github.suddenbook.permgrant.ui

import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.ui.state.ExclusionCatalog
import io.github.suddenbook.permgrant.ui.state.ExclusionsFilterMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies what the Exclusions screen lists for a filter chip and a search text, and in which order. */
class ExclusionCatalogTest {
    private val catalog = ExclusionCatalog.of(
        candidates = listOf(
            ExclusionAppCandidate("org.zebra.app", isSystemApp = false, userIds = listOf(0)),
            ExclusionAppCandidate("com.example.beta", isSystemApp = false, userIds = listOf(0, 10)),
            ExclusionAppCandidate("com.example.alpha", isSystemApp = false, userIds = listOf(0)),
            ExclusionAppCandidate("com.android.settings", isSystemApp = true, userIds = listOf(0)),
            ExclusionAppCandidate("com.unlabelled.tool", isSystemApp = true, userIds = listOf(0)),
        ),
        labels = mapOf(
            "org.zebra.app" to "apple",
            "com.example.beta" to "Banana",
            "com.example.alpha" to "banana",
            "com.android.settings" to "Settings",
        ),
    )

    @Test
    fun appsAreOrderedByLabelIgnoringCaseThenByPackage() {
        assertEquals(
            listOf(
                "org.zebra.app",
                "com.example.alpha",
                "com.example.beta",
                "com.unlabelled.tool",
                "com.android.settings",
            ),
            packagesFor(),
        )
    }

    @Test
    fun excludedAppsComeFirstAndKeepTheSameOrderAmongThemselves() {
        val excluded = setOf("com.android.settings", "com.example.beta")

        val items = catalog.filter(query = "", mode = ExclusionsFilterMode.ALL, excludedPackages = excluded)

        assertEquals(
            listOf(
                "com.example.beta",
                "com.android.settings",
                "org.zebra.app",
                "com.example.alpha",
                "com.unlabelled.tool",
            ),
            items.map { it.packageName },
        )
        assertEquals(listOf(true, true, false, false, false), items.map { it.isExcluded })
    }

    @Test
    fun chipsNarrowTheListToOneCategory() {
        val excluded = setOf("com.example.alpha")

        assertEquals(
            listOf("org.zebra.app", "com.example.alpha", "com.example.beta"),
            packagesFor(mode = ExclusionsFilterMode.THIRD_PARTY),
        )
        assertEquals(
            listOf("com.unlabelled.tool", "com.android.settings"),
            packagesFor(mode = ExclusionsFilterMode.SYSTEM),
        )
        assertEquals(
            listOf("com.example.alpha"),
            packagesFor(mode = ExclusionsFilterMode.EXCLUDED, excluded = excluded),
        )
    }

    @Test
    fun searchMatchesLabelOrPackageIgnoringCaseAndSurroundingBlanks() {
        assertEquals(listOf("com.example.alpha", "com.example.beta"), packagesFor(query = "  BANANA "))
        assertEquals(listOf("org.zebra.app"), packagesFor(query = "Zebra"))
        assertEquals(listOf("com.android.settings"), packagesFor(query = "settings"))
        assertTrue(packagesFor(query = "no such app").isEmpty())
    }

    @Test
    fun appWithoutAResolvedLabelIsShownUnderItsPackageName() {
        val item = catalog.filter(query = "unlabelled", mode = ExclusionsFilterMode.ALL, excludedPackages = emptySet())
            .single()

        assertEquals("com.unlabelled.tool", item.displayLabel)
        assertTrue(item.isSystemApp)
    }

    @Test
    fun catalogKnowsItsSize() {
        assertEquals(5, catalog.size)
        assertTrue(ExclusionCatalog.Empty.isEmpty)
    }

    private fun packagesFor(
        query: String = "",
        mode: ExclusionsFilterMode = ExclusionsFilterMode.ALL,
        excluded: Set<String> = emptySet(),
    ): List<String> = catalog.filter(query, mode, excluded).map { it.packageName }
}
