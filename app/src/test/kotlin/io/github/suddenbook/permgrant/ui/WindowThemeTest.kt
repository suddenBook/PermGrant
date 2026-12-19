package io.github.suddenbook.permgrant.ui

import android.content.Context
import android.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import io.github.suddenbook.permgrant.R
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies that the window theme follows the system's dark mode. It paints the window before Compose draws its
 * first frame, so a light theme on a dark system shows as a white flash at launch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WindowThemeTest {
    @Test
    fun windowThemeIsLightByDay() {
        assertTrue(isLightTheme())
    }

    @Test
    @Config(qualifiers = "night")
    fun windowThemeIsDarkAtNight() {
        assertFalse(isLightTheme())
    }

    private fun isLightTheme(): Boolean {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Context>(), R.style.Theme_PermGrant)
        val attributes = context.obtainStyledAttributes(intArrayOf(android.R.attr.isLightTheme))
        return try {
            attributes.getBoolean(0, false)
        } finally {
            attributes.recycle()
        }
    }
}
