package io.github.suddenbook.permgrant.root.gateway

import io.github.suddenbook.permgrant.model.InstalledAppDescriptor

/**
 * Abstraction over the records HyperOS's permission manager keeps of what the user decided.
 *
 * The permission manager has its own idea of every switch and, on builds for China, of every runtime permission. It
 * restores that idea after every update of an app or of the system and, up to Android 15, at every restart and often
 * within a day. What it has on record as the user's decision it leaves alone. Each record is known by a number.
 */
interface GrantRecordGateway {
    /** Whether the permission manager that looks after a user can be asked. */
    fun availability(userId: Int): Availability

    /**
     * Picks from [numbers] those that are missing from the record of a package. A number the permission manager does
     * not manage for the package is not missing. Null when it looks after no such package.
     */
    fun findMissing(app: InstalledAppDescriptor, numbers: Set<Int>): Set<Int>?

    /**
     * Records that the user allowed everything in [numbers]. They have to include all that is allowed for the package
     * and not only what is missing, because an earlier permission manager applies its whole idea of the app along with
     * the record and takes back what was left out.
     *
     * The permission manager works on it after the call has returned. Whether it did shows in a later [findMissing],
     * once [refresh] has been called.
     *
     * @return whether the numbers stay missing until the permission manager has carried everything out. Without that
     * sign they show as soon as they are written down, and what comes along with the record may still be on its way.
     */
    fun record(app: InstalledAppDescriptor, numbers: Set<Int>): Boolean

    /** Forgets what was read about the records of a user, so that the next question gets a fresh answer. */
    fun refresh(userId: Int)

    /** Answer to whether a permission manager can be asked. */
    enum class Availability {
        READY,

        /** The user has no permission manager, so nothing takes a grant back either. */
        NOT_INSTALLED,

        /** The user has one that does not answer, which is the case until the user unlocks the device. */
        UNREACHABLE,
    }
}
