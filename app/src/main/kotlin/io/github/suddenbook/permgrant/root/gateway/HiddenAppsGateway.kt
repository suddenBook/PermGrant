package io.github.suddenbook.permgrant.root.gateway

/** Abstraction over the apps people hide in HyperOS's Security app. */
interface HiddenAppsGateway {
    /**
     * Lists the packages a user has hidden together with their notifications. Whenever one of them posts something, the
     * Security app removes it and takes the permission to post away from the app. While the user hides no more than the
     * apps themselves, the list is empty. A dual app is listed along with its original, whose notifications it follows.
     */
    fun listPackagesWithHiddenNotifications(userId: Int): Set<String>
}
