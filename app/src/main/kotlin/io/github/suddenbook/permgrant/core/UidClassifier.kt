package io.github.suddenbook.permgrant.core

/**
 * Classifies Android multi-user Linux UIDs into core system UIDs versus application UIDs.
 */
object UidClassifier {
    /** Number of UIDs reserved per Android user profile (units: UIDs per user). */
    private const val PER_USER_RANGE: Int = 100_000

    /** Lowest appId allocated to regular installed applications (units: appId). */
    private const val FIRST_APPLICATION_UID: Int = 10_000

    /** Highest appId allocated to regular installed applications (units: appId). */
    private const val LAST_APPLICATION_UID: Int = 19_999

    /**
     * Extracts the user-independent application ID component from a multi-user Android UID.
     *
     * @param uid Effective Android Linux UID (shape: scalar Int, units: Android UID).
     * @return Base application ID in [0, 99999] (shape: scalar Int, units: Android appId).
     */
    fun extractAppId(uid: Int): Int = if (uid >= 0) uid % PER_USER_RANGE else -1

    /**
     * Determines whether a UID represents an installed application rather than a core OS daemon.
     *
     * @param uid Effective Android Linux UID (shape: scalar Int, units: Android UID).
     * @return True when appId lies within [10000, 19999] (shape: scalar Boolean, units: flag).
     */
    fun isAppUid(uid: Int): Boolean {
        val appId = extractAppId(uid)
        return appId in FIRST_APPLICATION_UID..LAST_APPLICATION_UID
    }
}
