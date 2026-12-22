package io.github.rossner.mucken.engine.server

import io.ktor.client.plugins.websocket.*
import io.ktor.server.testing.*
import io.ktor.websocket.*
import kotlinx.coroutines.withTimeout
import kotlin.test.*

class BiddingProtocolTest {
    private suspend fun WebSocketSession.command(message: ClientMessage) =
        send(json.encodeToString(ClientMessage.serializer(), message))
    private suspend inline fun <reified T : ServerMessage> WebSocketSession.next(
        crossinline matches: (T) -> Boolean = { true }
    ): T = withTimeout(5000) {
        while (true) {
            val frame = incoming.receive()
            if (frame is Frame.Text) {
                val message = json.decodeFromString(ServerMessage.serializer(), frame.readText())
                if (message is T && matches(message)) return@withTimeout message
            }
        }
        @Suppress("UNREACHABLE_CODE") error("No message")
    }

    @Test fun `overcalls round restoration Kontra and Re use the same authoritative contract`() = testApplication {
        application { gameModule(timing = RoomTiming(aiMillis = 1, trickMillis = 1)) }
        val client = createClient { install(WebSockets) }
        val host = client.webSocketSession("/game")
        host.command(ClientMessage.CreateRoom("Anna"))
        val created = host.next<ServerMessage.RoomCreated>()
        val sockets = mutableListOf(host)
        val tokens = mutableListOf(created.reconnectToken)
        for (seat in 1..3) {
            val socket = client.webSocketSession("/game")
            socket.command(ClientMessage.JoinRoom(created.roomCode, "Gast $seat"))
            tokens += socket.next<ServerMessage.RoomJoined>().reconnectToken
            sockets += socket
        }
        sockets.forEach { it.next<ServerMessage.Snapshot> { snapshot -> snapshot.lobby.players.size == 4 } }
        host.command(ClientMessage.StartGame)
        var snapshots = sockets.map { it.next<ServerMessage.Snapshot>() }
        val first = snapshots.first().activeBidderIndex!!
        val order = (0..3).map { (first + it) % 4 }
        for ((turn, bid) in listOf("MUCK", "WENZ", "SCHNEIDER_MUCK", "PASS").withIndex()) {
            sockets[order[turn]].command(ClientMessage.DeclareBid(bid))
            snapshots = sockets.map { it.next<ServerMessage.Snapshot>() }
        }
        assertTrue(snapshots.all { it.auctionRound == 2 && it.activeBidderIndex == first })
        assertEquals("SCHNEIDER_MUCK", snapshots.first().contract!!.bid)
        assertTrue("SCHNEIDER_WENZ" in snapshots[first].validBids)
        assertFalse("MUCK" in snapshots[first].validBids)

        // A refresh restores the extra auction round, not just the hand.
        val replacement = client.webSocketSession("/game")
        replacement.command(ClientMessage.RejoinRoom(created.roomCode, tokens[first]))
        replacement.next<ServerMessage.RoomRejoined>()
        val restored = replacement.next<ServerMessage.Snapshot>()
        assertEquals(snapshots[first].contract, restored.contract)
        assertEquals(2, restored.auctionRound)
        assertEquals(snapshots[first].validBids, restored.validBids)
        sockets[first] = replacement
        // Consume refresh broadcasts on all the other connections.
        sockets.forEachIndexed { index, socket -> if (index != first) socket.next<ServerMessage.Snapshot>() }
        for (seat in order) {
            sockets[seat].command(ClientMessage.DeclareBid("PASS"))
            snapshots = sockets.map { it.next<ServerMessage.Snapshot>() }
        }
        assertTrue(snapshots.all { it.phase == "playing" })
        val caller = order[2]
        val defender = order[3]
        sockets[defender].command(ClientMessage.Counter("KONTRA"))
        snapshots = sockets.map { it.next<ServerMessage.Snapshot>() }
        val kontra = snapshots.first().contract!!
        assertEquals(8, kontra.minimumPoints)
        assertEquals(if (caller % 2 == 0) "M" else "D", kontra.targetTeam)
        sockets[first].command(ClientMessage.DeclareBid("SCHWARZ_WENZ"))
        sockets[first].next<ServerMessage.Error>()

        // Vorhand has played, but the original caller still has a full hand.
        val card = snapshots[first].validCards.first()
        sockets[first].command(ClientMessage.PlayCard(card.color, card.value))
        snapshots = sockets.map { it.next<ServerMessage.Snapshot>() }
        sockets[first].command(ClientMessage.Counter("RE"))
        sockets[first].next<ServerMessage.Error>()
        assertTrue("RE" in snapshots[caller].legalCounters)
        sockets[caller].command(ClientMessage.Counter("RE"))
        snapshots = sockets.map { it.next<ServerMessage.Snapshot>() }
        assertEquals(16, snapshots.first().contract!!.minimumPoints)
        assertEquals(kontra.targetTeam, snapshots.first().contract!!.targetTeam)
        assertTrue(snapshots.all { it.legalCounters.isEmpty() })
        sockets[defender].command(ClientMessage.Counter("KONTRA"))
        sockets[defender].next<ServerMessage.Error>()
        sockets.forEach { it.close() }
    }

    @Test fun `Kontra closes bidding immediately and forbids all subsequent overcalls`() = testApplication {
        application { gameModule(timing = RoomTiming(aiMillis = 1, trickMillis = 1)) }
        val client = createClient { install(WebSockets) }
        val a = client.webSocketSession("/game")
        a.command(ClientMessage.CreateRoom("Anna"))
        val created = a.next<ServerMessage.RoomCreated>()
        a.next<ServerMessage.Snapshot>()
        val sockets = mutableListOf(a)
        for (seat in 1..3) {
            val socket = client.webSocketSession("/game")
            socket.command(ClientMessage.JoinRoom(created.roomCode, "Gast $seat"))
            socket.next<ServerMessage.RoomJoined>()
            sockets += socket
        }
        // Anna's initial one-player snapshot was already consumed above.
        sockets.forEach { it.next<ServerMessage.Snapshot> { snapshot -> snapshot.lobby.players.size == 4 } }
        a.command(ClientMessage.StartGame)
        var snapshots = sockets.map { it.next<ServerMessage.Snapshot>() }
        val caller = snapshots.first().activeBidderIndex!!
        sockets[caller].command(ClientMessage.DeclareBid("MUCK"))
        snapshots = sockets.map { it.next<ServerMessage.Snapshot>() }
        assertTrue(snapshots.all { it.phase == "bidding" })
        val defender = (caller + 1) % 4
        sockets[defender].command(ClientMessage.Counter("KONTRA"))
        snapshots = sockets.map { it.next<ServerMessage.Snapshot>() }
        assertTrue(snapshots.all { it.phase == "playing" && it.validBids.isEmpty() })
        assertEquals(1, snapshots.first().biddingHistory.size)
        assertEquals("MUCK", snapshots.first().contract!!.bid)
        assertEquals(2, snapshots.first().contract!!.multiplier)
        sockets[caller].command(ClientMessage.DeclareBid("WENZ"))
        sockets[caller].next<ServerMessage.Error>()
        sockets.forEach { it.close() }
    }
}
