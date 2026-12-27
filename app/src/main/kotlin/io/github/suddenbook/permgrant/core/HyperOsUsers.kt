package io.github.suddenbook.permgrant.core

/** User ids that have a fixed meaning on HyperOS. */
object HyperOsUsers {
    const val MAIN: Int = 0

    /** Holds the second copies of dual apps. Much of what HyperOS decides for them it decides in the main user. */
    const val DUAL_APPS: Int = 999
}
