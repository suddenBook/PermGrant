package io.github.suddenbook.permgrant.root.gateway

/** What HyperOS's framework says about the running build and about single apps. */
interface HyperOsPlatformGateway {
    /** International builds leave runtime permissions to Android; builds for China manage those too. */
    val isInternational: Boolean

    /** Whether HyperOS holds back the autostart of a preinstalled app the way it does for apps people install. */
    fun restrictsAutostart(packageName: String): Boolean
}
