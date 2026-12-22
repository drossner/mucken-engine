package io.github.rossner.mucken.engine.server

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoomTimingTest {
    @Test fun `bidding has a readable pause even with fast card play`() {
        val timing = RoomTiming()
        assertEquals(1800, timing.aiDelay("normal", bidding = true))
        assertEquals(1080, timing.aiDelay("fast", bidding = true))
        assertEquals(2700, timing.aiDelay("relaxed", bidding = true))
        assertEquals(800, timing.aiDelay("normal", bidding = false))
        assertEquals(160, timing.aiDelay("fast", bidding = false))
        assertEquals(1440, timing.aiDelay("relaxed", bidding = false))
    }

    @Test fun `bidding timing can be tuned independently without slowing simulations or test fixtures`() {
        val fast = RoomTiming(aiMillis = 2)
        assertTrue(fast.aiDelay("normal", bidding = true) < 10)
        val custom = RoomTiming(aiMillis = 10, biddingMillis = 1500)
        assertEquals(1500, custom.aiDelay("normal", bidding = true))
        assertEquals(10, custom.aiDelay("normal", bidding = false))
    }
}
