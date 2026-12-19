package io.github.suddenbook.permgrant.root.binder

import android.annotation.SuppressLint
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

        val descriptors = ArrayList<AppOpDescriptor>(numOp)
        for (opCode in 0 until numOp) {
            val opName = runCatching { opToName.invoke(null, opCode) as? String }.getOrNull().orEmpty()
            val publicName = runCatching { opToPublicName.invoke(null, opCode) as? String }.getOrNull().orEmpty()
            val permission = runCatching { opToPermission.invoke(null, opCode) as? String }.getOrNull()
            val defaultMode = runCatching { opToDefaultMode.invoke(null, opCode) as Int }.getOrDefault(1)
            val switchOp = runCatching { opToSwitch.invoke(null, opCode) as Int }.getOrDefault(-1)
            val isCanonicalForPermission = permission != null &&
                runCatching { permissionToOpCode.invoke(null, permission) as Int == opCode }.getOrDefault(false)
            descriptors.add(
                AppOpDescriptor(
                    opCode = opCode,
                    opName = opName,
                    publicName = publicName,
                    permission = permission,
                    defaultMode = defaultMode,
                    switchOp = switchOp,
                    isCanonicalForPermission = isCanonicalForPermission,
                ),
            )
        }
        return descriptors
    }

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
