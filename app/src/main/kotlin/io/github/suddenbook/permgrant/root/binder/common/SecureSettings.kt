package io.github.suddenbook.permgrant.root.binder.common

import android.os.Bundle

/** Reads Android's secure settings, which every user has to itself. One provider answers for all users. */
class SecureSettings(
    private val provider: ExternalContentProvider = ExternalContentProvider(AUTHORITY, PROVIDER_USER),
) {
    /** Returns the value a setting has for a user; null for one nobody has touched. */
    fun read(name: String, userId: Int): String? = provider.use { settings ->
        settings.call(
            method = METHOD_GET_SECURE,
            extras = Bundle().apply { putInt(KEY_USER, userId) },
            arg = name,
        )
    }?.getString(KEY_VALUE)

    private companion object {
        const val AUTHORITY = "settings"

        /** The user the provider runs for, whichever user a request names. */
        const val PROVIDER_USER = 0
        const val METHOD_GET_SECURE = "GET_secure"
        const val KEY_USER = "_user"
        const val KEY_VALUE = "value"
    }
}
