package io.github.suddenbook.permgrant.root.gateway

/** Do Not Disturb access as the platform reveals it at one moment, across every user. */
fun interface NotificationPolicyAccess {
    /**
     * True or false when the answer is known for that user, null when the platform does not reveal it. A question
     * the platform should be able to answer but fails on throws.
     */
    fun isGranted(packageName: String, userId: Int): Boolean?
}
