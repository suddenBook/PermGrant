package io.github.suddenbook.permgrant.root.binder

import android.annotation.SuppressLint
import io.github.suddenbook.permgrant.model.HyperOsInfo

/**
 * Recognizes HyperOS and MIUI by the framework class only they ship. Build properties would not do: custom ROMs for
 * Xiaomi hardware keep many of them without having the permission layer behind them.
 */
object HyperOsDetector {
    /** Describes the running build, or returns null when it is not HyperOS. */
    fun detect(): HyperOsInfo? = describe(findVendorBuildClass(), ::readSystemProperty)

    /** Puts the description together from the vendor's build class and the system properties. */
    internal fun describe(vendorBuildClass: Class<*>?, readProperty: (name: String) -> String): HyperOsInfo? {
        if (vendorBuildClass == null) return null
        val isInternational = runCatching {
            vendorBuildClass.getField(INTERNATIONAL_BUILD_FIELD).getBoolean(null)
        }.getOrElse { readProperty(DEVICE_VARIANT_PROPERTY).contains(INTERNATIONAL_VARIANT_MARK) }
        return HyperOsInfo(
            versionName = formatVersionName(
                hyperOsVersion = readProperty(HYPEROS_VERSION_PROPERTY),
                miuiVersion = readProperty(MIUI_VERSION_PROPERTY),
            ),
            isInternational = isInternational,
        )
    }

    /**
     * Turns "OS3.0" into "HyperOS 3.0" and, for builds from before HyperOS, "V140" into "MIUI 14". Whatever its own
     * version, HyperOS gives V816 as the version of MIUI.
     */
    internal fun formatVersionName(hyperOsVersion: String, miuiVersion: String): String {
        val hyperOs = hyperOsVersion.trim().removePrefix("OS")
        if (hyperOs.isNotEmpty()) return "HyperOS $hyperOs"
        val miui = miuiVersion.trim().removePrefix("V")
        if (miui.isEmpty() || miui == MIUI_CODE_OF_HYPEROS) return "HyperOS"
        val isThreeDigitCode = miui.length == MIUI_CODE_LENGTH && miui.all(Char::isDigit)
        if (!isThreeDigitCode) return "MIUI $miui"
        val major = miui.dropLast(1)
        val minor = miui.last()
        return if (minor == '0') "MIUI $major" else "MIUI $major.$minor"
    }

    @SuppressLint("PrivateApi")
    private fun findVendorBuildClass(): Class<*>? = runCatching { Class.forName(VENDOR_BUILD_CLASS) }.getOrNull()

    @SuppressLint("PrivateApi")
    private fun readSystemProperty(name: String): String = runCatching {
        Class.forName("android.os.SystemProperties")
            .getMethod("get", String::class.java, String::class.java)
            .invoke(null, name, "") as String
    }.getOrDefault("")

    private const val VENDOR_BUILD_CLASS = "miui.os.Build"
    private const val INTERNATIONAL_BUILD_FIELD = "IS_INTERNATIONAL_BUILD"
    private const val DEVICE_VARIANT_PROPERTY = "ro.product.mod_device"
    private const val INTERNATIONAL_VARIANT_MARK = "_global"
    private const val HYPEROS_VERSION_PROPERTY = "ro.mi.os.version.name"
    private const val MIUI_VERSION_PROPERTY = "ro.miui.ui.version.name"
    private const val MIUI_CODE_LENGTH = 3
    private const val MIUI_CODE_OF_HYPEROS = "816"
}
