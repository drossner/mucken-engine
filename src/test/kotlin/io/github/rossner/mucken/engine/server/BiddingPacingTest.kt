package io.github.rossner.mucken.engine.server

import io.ktor.client.plugins.websocket.*
import io.ktor.server.testing.*
import io.ktor.websocket.*
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.*

class BiddingPacingTest {
    private suspend fun WebSocketSession.command(message: ClientMessage) =
        send(json.encodeToString(ClientMessage.serializer(), message))

    private suspend inline fun <reified T : ServerMessage> WebSocketSession.next(): T = withTimeout(5000) {
        while (true) {
            val frame = incoming.receive()
            if (frame is Frame.Text) {
                val message = json.decodeFromString(ServerMessage.serializer(), frame.readText())
                if (message is T) return@withTimeout message
            }
        }
        @Suppress("UNREACHABLE_CODE") error("No message")
    }

    @Test fun `actual AI bidding waits for the auction interval rather than the card interval`() = testApplication {
        application {
            gameModule(timing = RoomTiming(aiMillis = 1, trickMillis = 1, biddingMillis = 500))
        }
        val client = createClient { install(WebSockets) }
        val socket = client.webSocketSession("/game")
        socket.command(ClientMessage.CreateRoom("Anna"))
        socket.next<ServerMessage.RoomCreated>()
        socket.next<ServerMessage.Snapshot>()
        for (seat in 1..3) {
            socket.command(ClientMessage.SetSeatAI(seat, false))
            socket.next<ServerMessage.Snapshot>()
        }
        socket.command(ClientMessage.StartGame)
        var snapshot = socket.next<ServerMessage.Snapshot>()
        if (snapshot.validBids.isNotEmpty()) {
            socket.command(ClientMessage.DeclareBid("PASS"))
            snapshot = socket.next()
        }
        val before = snapshot.biddingHistory.size
        assertTrue(snapshot.validBids.isEmpty())
        assertNull(withTimeoutOrNull(50) { socket.next<ServerMessage.Snapshot>() },
            "AI used the 1ms card interval instead of waiting for the bidding pause")
        val after = socket.next<ServerMessage.Snapshot>()
        assertEquals(before + 1, after.biddingHistory.size)
        socket.close()
    }
}
