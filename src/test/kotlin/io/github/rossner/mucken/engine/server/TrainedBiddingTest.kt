package io.github.rossner.mucken.engine.server

import io.github.rossner.mucken.engine.agent.rl.bidding.BiddingAction
import io.github.rossner.mucken.engine.agent.rl.bidding.RLBiddingAgent
import io.github.rossner.mucken.engine.model.PlayerIndex
import io.ktor.client.plugins.websocket.*
import io.ktor.server.testing.*
import io.ktor.websocket.*
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.*

class TrainedBiddingTest {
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

    @Test fun `trained bidder is injected into actual room auctions and random seats still pass`() = testApplication {
        val network = RLBiddingAgent.newNetwork(Random(1))
        listOf(network.weights1, network.weights2, network.weights3).forEach { matrix ->
            matrix.forEach { it.fill(0.0) }
        }
        network.biases3[BiddingAction.PASS.ordinal] = 1.0
        network.biases3[BiddingAction.SCHWARZ_WENZ.ordinal] = 100.0
        application {
            gameModule(timing = RoomTiming(aiMillis = 1, trickMillis = 1),
                biddingAgent = RLBiddingAgent(network))
        }
        val client = createClient { install(WebSockets) }
        val socket = client.webSocketSession("/game")
        socket.command(ClientMessage.CreateRoom("Anna"))
        socket.next<ServerMessage.RoomCreated>()
        socket.next<ServerMessage.Snapshot>()
        socket.command(ClientMessage.StartGame)
        var snapshot = socket.next<ServerMessage.Snapshot>()
        while (snapshot.phase == "bidding") {
            assertEquals(mapOf("M" to 0, "D" to 0), snapshot.matchScores)
            if (snapshot.validBids.isNotEmpty()) socket.command(ClientMessage.DeclareBid("PASS"))
            snapshot = socket.next()
        }
        // A constant learned preference is used, rather than the hand-based heuristic.
        assertEquals("SCHWARZ_WENZ", snapshot.contract!!.bid)
        assertEquals(listOf("Anna", "Magic Mike", "Saach Kadder", "Berry"),
            snapshot.gameState!!.players.sortedBy { it.index }.map { it.name })
        assertTrue(snapshot.biddingHistory.any { it.declaredType == "SCHWARZ_WENZ" })
        while (snapshot.phase != "finished") {
            snapshot.validCards.firstOrNull()?.let { card ->
                socket.command(ClientMessage.PlayCard(card.color, card.value))
            }
            snapshot = socket.next()
        }
        val matchScore = snapshot.gameOver!!.matchScores
        assertEquals(matchScore, snapshot.matchScores)
        assertTrue(matchScore.values.sum() > 0)
        for (seat in 1..3) {
            socket.command(ClientMessage.SetSeatAI(seat, false))
            socket.next<ServerMessage.Snapshot>()
        }
        socket.command(ClientMessage.StartGame)
        snapshot = socket.next()
        while (snapshot.phase == "bidding") {
            assertEquals(matchScore, snapshot.matchScores)
            if (snapshot.validBids.isNotEmpty()) socket.command(ClientMessage.DeclareBid("PASS"))
            snapshot = socket.next()
        }
        assertEquals("PFLICHT_MUCK", snapshot.contract!!.bid)
        assertTrue(snapshot.biddingHistory.all { it.declaredType == "PASS" })
        socket.close()
    }

    @Test fun `app loads the inference-only bidding checkpoint and falls back when missing`() {
        val file = Files.createTempFile("mucken-app-bidder-", ".bin").toFile()
        try {
            RLBiddingAgent(RLBiddingAgent.newNetwork(Random(1))).save(file.path)
            assertNotNull(loadBiddingAgent(file.path))
            assertNull(loadBiddingAgent("${file.path}.missing"))
            // No critic sidecar is needed by the app.
            assertFalse(java.io.File("${file.path}.value.bin").exists())
        } finally {
            file.delete()
        }
    }

    @Test fun `AI names follow the fixed seat order`() {
        assertEquals(listOf("Wolfgang", "Magic Mike", "Saach Kadder", "Berry"),
            PlayerIndex.entries.map(::aiName))
    }
}
