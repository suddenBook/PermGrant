package io.github.suddenbook.permgrant.root.gateway

/** Abstraction over the media storage, which remembers per app whether HyperOS hides folders from it. */
interface MediaAccessGateway {
    /** Makes the media storage of a user look again at what is hidden from a package. */
    fun refreshHiddenFolders(packageName: String, userId: Int)
}
