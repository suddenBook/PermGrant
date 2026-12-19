package io.github.suddenbook.permgrant.root.gateway

/**
 * Abstraction for discovering active Android user profiles across OEM multi-user features.
 */
interface UserGateway {
    /**
     * Lists all currently running or active Android user IDs on the device.
     *
     * @return Distinct sorted active user IDs always containing user 0 when available (shape: [U] Ints, units: Android user IDs).
     */
    fun getActiveUserIds(): List<Int>
}
