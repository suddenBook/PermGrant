package io.github.suddenbook.permgrant.root.binder

import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import io.github.suddenbook.permgrant.root.gateway.MediaAccessGateway

/**
 * Tells the media provider that HyperOS's permission manager changed something for an app. The provider takes the
 * notice only from the permission manager and compares no more than the package name, which uid 0 may state freely.
 */
class MediaProviderAccessGateway(
    private val openProvider: (userId: Int) -> ExternalContentProvider = { userId ->
        ExternalContentProvider(AUTHORITY, userId)
    },
) : MediaAccessGateway, AutoCloseable {
    private val providers = HashMap<Int, ExternalContentProvider>()

    override fun refreshHiddenFolders(packageName: String, userId: Int) {
        try {
            providers.getOrPut(userId) { openProvider(userId) }.call(
                method = METHOD_NOTIFY_CHANGED,
                extras = null,
                arg = "$packageName@$ANY_FOLDER_OP",
                callerPackage = PERMISSION_MANAGER,
            )
        } catch (_: UnsupportedOperationException) {
            // A provider that does not know the notice hides no folders either, so it has nothing to forget.
        }
    }

    /** Lets go of every provider this gateway has used. */
    override fun close() {
        providers.values.forEach(ExternalContentProvider::close)
    }

    private companion object {
        const val AUTHORITY = "media"
        const val METHOD_NOTIFY_CHANGED = "notifyChanged"
        const val PERMISSION_MANAGER = "com.lbe.security.miui"

        /** The provider wants an op with the package name, looks at the package alone and refreshes all it knows. */
        const val ANY_FOLDER_OP = 10034
    }
}
