package io.github.suddenbook.permgrant.root.binder

import io.github.suddenbook.permgrant.model.HyperOsInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Verifies how a HyperOS or MIUI build is told from any other, and what it is called. */
class HyperOsDetectorTest {
    @Suppress("unused")
    private class ChinaBuild {
        companion object {
            @JvmField
            val IS_INTERNATIONAL_BUILD: Boolean = false
        }
    }

    @Suppress("unused")
    private class InternationalBuild {
        companion object {
            @JvmField
            val IS_INTERNATIONAL_BUILD: Boolean = true
        }
    }

    private class BuildWithoutTheField

    @Test
    fun takesTheVendorClassAndNotThePropertiesAsProofOfHyperOs() {
        val properties = mapOf("ro.mi.os.version.name" to "OS3.0", "ro.miui.ui.version.name" to "V816")

        assertNull(HyperOsDetector.describe(vendorBuildClass = null) { properties[it].orEmpty() })
        assertEquals(
            HyperOsInfo(versionName = "HyperOS 3.0", isInternational = false),
            HyperOsDetector.describe(ChinaBuild::class.java) { properties[it].orEmpty() },
        )
        assertEquals(
            HyperOsInfo(versionName = "HyperOS 3.0", isInternational = true),
            HyperOsDetector.describe(InternationalBuild::class.java) { properties[it].orEmpty() },
        )
    }

    @Test
    fun fallsBackToTheDeviceVariantWhenTheClassDoesNotSayWhereItIsSold() {
        fun variant(name: String) = HyperOsDetector.describe(BuildWithoutTheField::class.java) { property ->
            if (property == "ro.product.mod_device") name else ""
        }

        assertEquals(true, variant("breeze_global")?.isInternational)
        assertEquals(true, variant("uke_eea_global")?.isInternational)
        assertEquals(false, variant("breeze")?.isInternational)
    }

    @Test
    fun namesTheVersionTheWayPeopleKnowIt() {
        assertEquals("HyperOS 3.0", HyperOsDetector.formatVersionName("OS3.0", "V816"))
        assertEquals("HyperOS", HyperOsDetector.formatVersionName("", "V816"))
        assertEquals("MIUI 14", HyperOsDetector.formatVersionName("", "V140"))
        assertEquals("MIUI 12.5", HyperOsDetector.formatVersionName("", "V125"))
        assertEquals("MIUI 14.0.5", HyperOsDetector.formatVersionName("", "V14.0.5"))
        assertEquals("HyperOS", HyperOsDetector.formatVersionName("", ""))
    }
}
