package dev.earpop.app.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BudsSessionManagerTest {
    @Test
    fun `alias only changes the local display name`() {
        val previous = BudsSessionManager.state.value.alias
        try {
            BudsSessionManager.setAlias("  我的 6i  ")
            assertEquals("我的 6i", BudsSessionManager.state.value.alias)
            assertEquals(
                "我的 6i",
                BudsSessionManager.state.value
                    .toCardUi()
                    .name,
            )

            BudsSessionManager.setAlias("   ")
            assertNull(BudsSessionManager.state.value.alias)
            assertEquals(
                "HUAWEI FreeBuds 6i",
                BudsSessionManager.state.value
                    .toCardUi()
                    .name,
            )
        } finally {
            BudsSessionManager.setAlias(previous ?: "")
        }
    }
}
