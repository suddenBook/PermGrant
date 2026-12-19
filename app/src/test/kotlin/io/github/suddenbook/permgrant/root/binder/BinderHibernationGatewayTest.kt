package io.github.suddenbook.permgrant.root.binder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Verifies that un-hibernating is refused loudly when the platform offers no way to do it.
 */
class BinderHibernationGatewayTest {
    @Suppress("unused")
    private class SyntheticReadOnlyHibernationService {
        fun isHibernatingForUser(packageName: String, userId: Int): Boolean = true
        fun isHibernatingGlobally(packageName: String): Boolean = true
    }

    @Suppress("unused")
    private class SyntheticHibernationService {
        val calls = ArrayList<String>()

        fun isHibernatingForUser(packageName: String, userId: Int): Boolean = false
        fun setHibernatingForUser(packageName: String, userId: Int, hibernating: Boolean) {
            calls.add("user:$packageName:$userId:$hibernating")
        }
        fun isHibernatingGlobally(packageName: String): Boolean = false
        fun setHibernatingGlobally(packageName: String, hibernating: Boolean) {
            calls.add("global:$packageName:$hibernating")
        }
    }

    @Test
    fun throwsInsteadOfPretendingWhenASetterIsMissing() {
        for (service in listOf(null, SyntheticReadOnlyHibernationService())) {
            val gateway = BinderHibernationGateway(service)

            assertThrows(UnsupportedOperationException::class.java) {
                gateway.setHibernatingForUser("com.example.app", 0, false)
            }
            assertThrows(UnsupportedOperationException::class.java) {
                gateway.setHibernatingGlobally("com.example.app", false)
            }
        }
        assertFalse(BinderHibernationGateway(null).isHibernatingForUser("com.example.app", 0))
        assertFalse(BinderHibernationGateway(null).isHibernatingGlobally("com.example.app"))
    }

    @Test
    fun forwardsSettersWhenThePlatformHasThem() {
        val service = SyntheticHibernationService()
        val gateway = BinderHibernationGateway(service)

        gateway.setHibernatingForUser("com.example.app", 10, false)
        gateway.setHibernatingGlobally("com.example.app", false)

        assertEquals(listOf("user:com.example.app:10:false", "global:com.example.app:false"), service.calls)
    }
}
