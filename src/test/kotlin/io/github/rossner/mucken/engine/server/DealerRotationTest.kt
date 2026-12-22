package io.github.rossner.mucken.engine.server

import io.ktor.client.plugins.websocket.*
import io.ktor.server.testing.*
import io.ktor.websocket.*
import kotlinx.coroutines.withTimeout
import kotlin.test.*

class DealerRotationTest {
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

    @Test fun `five complete games rotate the dealer and forehand without moving seats`() = testApplication {
        application { gameModule(timing = RoomTiming(aiMillis = 1, trickMillis = 1)) }
        val client = createClient { install(WebSockets) }
        val host = client.webSocketSession("/game")
        host.command(ClientMessage.CreateRoom("Anna"))
        val created = host.next<ServerMessage.RoomCreated>()
        val sockets = mutableListOf(host)
        val tokens = mutableListOf(created.reconnectToken)
        for ((seat, name) in listOf("Bert", "Leni", "Max").withIndex()) {
            val socket = client.webSocketSession("/game")
            socket.command(ClientMessage.JoinRoom(created.roomCode, name))
            val joined = socket.next<ServerMessage.RoomJoined>()
            assertEquals(seat + 1, joined.playerIndex)
            sockets += socket
            tokens += joined.reconnectToken
        }
        var snapshots = sockets.map { it.next<ServerMessage.Snapshot> { snapshot -> snapshot.lobby.players.size == 4 } }
        assertTrue(snapshots.all { it.dealerIndex == null && it.forehandIndex == null && it.activeBidderIndex == null })

        val dealers = mutableListOf<Int>()
        repeat(5) { handNumber ->
            if (handNumber > 0) {
                // Refresh each player's connection between hands, exercising role
                // restoration without exceeding the per-socket gameplay rate limit.
                for (seat in sockets.indices) {
                    val replacement = client.webSocketSession("/game")
                    replacement.command(ClientMessage.RejoinRoom(created.roomCode, tokens[seat]))
                    val rejoined = replacement.next<ServerMessage.RoomRejoined>()
                    assertEquals(seat, rejoined.playerIndex)
                    val restored = replacement.next<ServerMessage.Snapshot>()
                    assertEquals(dealers.last(), restored.dealerIndex, "A reconnect must not rotate the dealer")
                    assertEquals((dealers.last() + 1) % 4, restored.forehandIndex)
                    sockets[seat] = replacement
                }
            }

            sockets[0].command(ClientMessage.StartGame)
            snapshots = sockets.map { it.next<ServerMessage.Snapshot> { snapshot -> snapshot.phase == "bidding" } }
            val dealer = assertNotNull(snapshots.first().dealerIndex)
            val forehand = (dealer + 1) % 4
            if (dealers.isNotEmpty()) assertEquals((dealers.last() + 1) % 4, dealer)
            dealers += dealer
            val order = (0..3).map { (forehand + it) % 4 }
            assertEquals(dealer, order.last())
            assertTrue(snapshots.all { it.forehandIndex == forehand && it.activeBidderIndex == forehand })

            // Rejected starts and out-of-turn bids must not advance any role.
            sockets[0].command(ClientMessage.StartGame)
            sockets[0].next<ServerMessage.Error>()
            val wrongBidder = (forehand + 1) % 4
            sockets[wrongBidder].command(ClientMessage.DeclareBid("MUCK"))
            sockets[wrongBidder].next<ServerMessage.Error>()

            for ((turn, bidder) in order.withIndex()) {
                assertTrue(snapshots.all { it.activeBidderIndex == bidder })
                assertTrue(snapshots[bidder].validBids.isNotEmpty())
                assertTrue(snapshots.filterIndexed { index, _ -> index != bidder }.all { it.validBids.isEmpty() })
                // On alternate hands, the dealer calls Wenz last. Vorhand must
                // still lead the first trick, not the player who made the call.
                val bid = if (turn == 3 && handNumber % 2 == 1) "WENZ" else "PASS"
                sockets[bidder].command(ClientMessage.DeclareBid(bid))
                snapshots = sockets.map { it.next<ServerMessage.Snapshot>() }
                assertTrue(snapshots.all { it.dealerIndex == dealer && it.forehandIndex == forehand })
                assertEquals(order.take(turn + 1), snapshots.first().biddingHistory.map { it.playerIndex })
            }
            assertTrue(snapshots.all { it.phase == "playing" && it.activeBidderIndex == null })
            assertEquals(if (handNumber % 2 == 1) "WENZ" else "PFLICHT_MUCK", snapshots.first().contract!!.bid)
            if (handNumber % 2 == 0) assertTrue(snapshots.all { it.legalCounters.isEmpty() })
            assertEquals(forehand, snapshots.first().gameState!!.activePlayerIndex)

            var cardsPlayed = 0
            while (snapshots.first().phase != "finished") {
                val game = assertNotNull(snapshots.first().gameState)
                val active = game.activePlayerIndex
                val card = snapshots[active].validCards.first()
                sockets[active].command(ClientMessage.PlayCard(card.color, card.value))
                snapshots = sockets.map { it.next<ServerMessage.Snapshot>() }
                cardsPlayed++
                assertTrue(snapshots.all { it.dealerIndex == dealer && it.forehandIndex == forehand })
                if (game.board.size == 3) {
                    assertEquals(4, snapshots.first().gameState!!.board.size)
                    val winner = assertNotNull(snapshots.first().lastTrick).winnerIndex
                    snapshots = sockets.map {
                        it.next<ServerMessage.Snapshot> { snapshot ->
                            snapshot.phase == "finished" || snapshot.gameState?.board?.isEmpty() == true
                        }
                    }
                    assertEquals(winner, snapshots.first().gameState!!.activePlayerIndex,
                        "A trick winner leads the next trick without becoming the dealer")
                } else {
                    assertEquals((active + 1) % 4, snapshots.first().gameState!!.activePlayerIndex)
                }
            }
            assertEquals(24, cardsPlayed)
            assertEquals(120, snapshots.first().gameOver!!.scores.values.sum())
            assertTrue(snapshots.all { it.dealerIndex == dealer && it.forehandIndex == forehand })
            assertEquals(listOf(0, 1, 2, 3), snapshots.first().lobby.players.map { it.index })
        }
        assertEquals(4, dealers.take(4).toSet().size)
        assertEquals(dealers.first(), dealers.last(), "The fifth hand wraps to the initial dealer")
        sockets.forEach { it.close() }
    }
}
