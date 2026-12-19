package io.github.suddenbook.permgrant.root.gateway

/**
 * Abstraction for discovering active Android user profiles across OEM multi-user features.
 */
interface UserGateway {
    /** Lists all currently running or active Android user IDs on the device. */
    fun getActiveUserIds(): List<Int>
}
