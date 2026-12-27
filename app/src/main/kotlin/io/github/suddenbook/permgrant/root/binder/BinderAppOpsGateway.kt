package io.github.suddenbook.permgrant.root.binder

import android.annotation.SuppressLint
import android.app.AppOpsManager
import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.root.binder.common.BinderServiceLookup
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import java.lang.reflect.Method

/**
 * Adaptive Binder adapter over AppOpsManager introspection and IAppOpsService ("appops").
 */
class BinderAppOpsGateway(
    private val appOpsService: Any = BinderServiceLookup.requireService(
        serviceName = "appops",
        interfaceClassName = "com.android.internal.app.IAppOpsService",
    ),
) : AppOpsGateway {
    private val checkOperationMethod = ReflectionMethodResolver.findMethodOrNull(
        appOpsService.javaClass,
        "checkOperation",
        Int::class.javaPrimitiveType!!,
        Int::class.javaPrimitiveType!!,
        String::class.java,
    ) ?: error("IAppOpsService.checkOperation(int, int, String) not found")

    private val checkOperationRaw4Method = ReflectionMethodResolver.findMethodOrNull(
        appOpsService.javaClass,
        "checkOperationRaw",
        Int::class.javaPrimitiveType!!,
        Int::class.javaPrimitiveType!!,
        String::class.java,
        String::class.java,
    )

    private val checkOperationRaw3Method = ReflectionMethodResolver.findMethodOrNull(
        appOpsService.javaClass,
        "checkOperationRaw",
        Int::class.javaPrimitiveType!!,
        Int::class.javaPrimitiveType!!,
        String::class.java,
    )

    private val setModeMethod = ReflectionMethodResolver.findMethodOrNull(
        appOpsService.javaClass,
        "setMode",
        Int::class.javaPrimitiveType!!,
        Int::class.javaPrimitiveType!!,
        String::class.java,
        Int::class.javaPrimitiveType!!,
    ) ?: error("IAppOpsService.setMode(int, int, String, int) not found")

    private val setUidModeMethod = ReflectionMethodResolver.findMethodOrNull(
        appOpsService.javaClass,
        "setUidMode",
        Int::class.javaPrimitiveType!!,
        Int::class.javaPrimitiveType!!,
        Int::class.javaPrimitiveType!!,
    ) ?: error("IAppOpsService.setUidMode(int, int, int) not found")

    private val getUidOpsMethod = ReflectionMethodResolver.findMethodOrNull(
        appOpsService.javaClass,
        "getUidOps",
        Int::class.javaPrimitiveType!!,
        IntArray::class.java,
    )

    private val getOpsForPackageMethod = ReflectionMethodResolver.findMethodOrNull(
        appOpsService.javaClass,
        "getOpsForPackage",
        Int::class.javaPrimitiveType!!,
        String::class.java,
        IntArray::class.java,
    )

    private val packageOpsEntries = CachedGetter("getOps")
    private val opEntryCode = CachedGetter("getOp")
    private val opEntryMode = CachedGetter("getMode")

    private val vendorOpCodes: IntRange by lazy { readVendorOpCodes(AppOpsManager::class.java) }

    /** Reflects AppOpsManager's full op table dynamically so future Android versions require zero hardcoding. */
    @SuppressLint("SoonBlockedPrivateApi", "DiscouragedPrivateApi", "PrivateApi")
    override fun discoverAppOps(): List<AppOpDescriptor> {
        val aomClass = Class.forName("android.app.AppOpsManager")
        val intType = Int::class.javaPrimitiveType!!
        val numOp = aomClass.getDeclaredField("_NUM_OP").apply { isAccessible = true }.getInt(null)
        val opToName = aomClass.getDeclaredMethod("opToName", intType).apply { isAccessible = true }
        val opToPublicName = aomClass.getDeclaredMethod("opToPublicName", intType).apply { isAccessible = true }
        val opToPermission = aomClass.getDeclaredMethod("opToPermission", intType).apply { isAccessible = true }
        val opToDefaultMode = aomClass.getDeclaredMethod("opToDefaultMode", intType).apply { isAccessible = true }
        val opToSwitch = aomClass.getDeclaredMethod("opToSwitch", intType).apply { isAccessible = true }
        val permissionToOpCode = aomClass.getDeclaredMethod("permissionToOpCode", String::class.java)
            .apply { isAccessible = true }

        return List(numOp) { opCode ->
            describeAppOp(
                opCode = opCode,
                name = { opToName.invoke(null, it) as String },
                publicName = { opToPublicName.invoke(null, it) as String? },
                permission = { opToPermission.invoke(null, it) as String? },
                defaultMode = { opToDefaultMode.invoke(null, it) as Int },
                switchOp = { opToSwitch.invoke(null, it) as Int },
                canonicalOpOf = { permissionToOpCode.invoke(null, it) as Int },
            )
        }
    }

    /** Compares with the range the framework of the running build states, which is empty everywhere but on HyperOS. */
    override fun isVendorOp(opCode: Int): Boolean = opCode in vendorOpCodes

    /** Reads the effective AppOps mode for an operation, UID, and package. */
    override fun checkOperation(opCode: Int, uid: Int, packageName: String): Int =
        ReflectionMethodResolver.invokeUnwrapped(
            checkOperationMethod,
            appOpsService,
            opCode,
            uid,
            packageName,
        ) as Int

    /** Reads the raw AppOps mode without collapsing MODE_FOREGROUND into MODE_IGNORED for backgrounded UIDs. */
    override fun checkOperationRaw(opCode: Int, uid: Int, packageName: String): Int = when {
        checkOperationRaw4Method != null -> ReflectionMethodResolver.invokeUnwrapped(
            checkOperationRaw4Method,
            appOpsService,
            opCode,
            uid,
            packageName,
            null,
        ) as Int
        checkOperationRaw3Method != null -> ReflectionMethodResolver.invokeUnwrapped(
            checkOperationRaw3Method,
            appOpsService,
            opCode,
            uid,
            packageName,
        ) as Int
        else -> checkOperation(opCode, uid, packageName)
    }

    /** Writes the package-level AppOps mode for an operation. */
    override fun setMode(opCode: Int, uid: Int, packageName: String, mode: Int) {
        ReflectionMethodResolver.invokeUnwrapped(setModeMethod, appOpsService, opCode, uid, packageName, mode)
    }

    /** Writes the UID-level AppOps mode for an operation (caller must guard dedicated UIDs). */
    override fun setUidMode(opCode: Int, uid: Int, mode: Int) {
        ReflectionMethodResolver.invokeUnwrapped(setUidModeMethod, appOpsService, opCode, uid, mode)
    }

    /** Reads the uid-level modes of a uid through IAppOpsService.getUidOps. */
    override fun getUidOpModes(uid: Int, opCodes: IntArray): Map<Int, Int>? {
        val method = getUidOpsMethod ?: return null
        return storedModesOrNull { ReflectionMethodResolver.invokeUnwrapped(method, appOpsService, uid, opCodes) }
    }

    /** Reads the package-level modes of a package through IAppOpsService.getOpsForPackage. */
    override fun getPackageOpModes(uid: Int, packageName: String, opCodes: IntArray): Map<Int, Int>? {
        val method = getOpsForPackageMethod ?: return null
        return storedModesOrNull {
            ReflectionMethodResolver.invokeUnwrapped(method, appOpsService, uid, packageName, opCodes)
        }
    }

    /**
     * Flattens the PackageOps list a batch read returns into op code to mode. The platform answers null when
     * nothing is stored, which is an empty result; a call or a result that cannot be read yields null.
     */
    private inline fun storedModesOrNull(batchRead: () -> Any?): Map<Int, Int>? {
        try {
            val batch = batchRead() as List<*>? ?: return emptyMap()
            val modes = HashMap<Int, Int>()
            for (packageOps in batch) {
                val entries = packageOps?.let(packageOpsEntries::read) as List<*>? ?: continue
                for (entry in entries) {
                    if (entry == null) continue
                    modes[opEntryCode.read(entry) as Int] = opEntryMode.read(entry) as Int
                }
            }
            return modes
        } catch (_: Exception) {
            return null
        }
    }

    /** Resolves a getter of a hidden result class on first use and keeps the handle for the objects that follow. */
    private class CachedGetter(private val name: String) {
        @Volatile
        private var getter: Method? = null

        fun read(target: Any): Any? {
            val method = getter?.takeIf { it.declaringClass.isInstance(target) }
                ?: target.javaClass.getMethod(name).apply { isAccessible = true }.also { getter = it }
            return method.invoke(target)
        }
    }
}

/**
 * Reads which op numbers HyperOS added to the framework of the running build. The framework names two bounds, which lie
 * just outside the range. Without them no number counts as an op: some versions let any number pass until it reaches
 * the AppOps service, and a few numbers beyond the range bring down the call there.
 */
internal fun readVendorOpCodes(appOpsManagerClass: Class<*>): IntRange = runCatching {
    fun bound(fieldName: String) = appOpsManagerClass.getField(fieldName).getInt(null)
    bound("MIUI_OP_START") + 1 until bound("MIUI_OP_END")
}.getOrDefault(IntRange.EMPTY)

/** MODE_IGNORED: an op whose table entry is unreadable is not taken to be allowed by default. */
private const val UNREADABLE_DEFAULT_MODE: Int = 1

/** No switch op, the marker the safety classifier treats as never grantable. */
private const val UNREADABLE_SWITCH_OP: Int = -1

/**
 * Builds the descriptor of one op from the platform's op tables. When any lookup fails, the op is described without
 * a name and without a switch op, which every tier treats as blocked: guessing a missing permission or default mode
 * could move the op into a tier that grants it.
 */
internal fun describeAppOp(
    opCode: Int,
    name: (opCode: Int) -> String,
    publicName: (opCode: Int) -> String?,
    permission: (opCode: Int) -> String?,
    defaultMode: (opCode: Int) -> Int,
    switchOp: (opCode: Int) -> Int,
    canonicalOpOf: (permission: String) -> Int,
): AppOpDescriptor = try {
    val backingPermission = permission(opCode)
    AppOpDescriptor(
        opCode = opCode,
        opName = name(opCode),
        publicName = publicName(opCode).orEmpty(),
        permission = backingPermission,
        defaultMode = defaultMode(opCode),
        switchOp = switchOp(opCode),
        isCanonicalForPermission = backingPermission != null && canonicalOpOf(backingPermission) == opCode,
    )
} catch (_: Exception) {
    AppOpDescriptor(
        opCode = opCode,
        opName = "",
        publicName = "",
        permission = null,
        defaultMode = UNREADABLE_DEFAULT_MODE,
        switchOp = UNREADABLE_SWITCH_OP,
    )
}
