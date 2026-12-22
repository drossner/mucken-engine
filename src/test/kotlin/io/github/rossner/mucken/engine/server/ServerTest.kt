package io.github.rossner.mucken.engine.server

import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import io.github.rossner.mucken.engine.model.GameType
import io.ktor.client.plugins.websocket.*
import io.ktor.http.HttpHeaders
import io.ktor.server.testing.*
import io.ktor.websocket.*
import kotlinx.coroutines.*
import kotlin.test.*

class ServerTest {
    private val fast = RoomTiming(aiMillis = 2, trickMillis = 2, disconnectGraceMillis = 20)
    private suspend fun WebSocketSession.command(message: ClientMessage) =
        send(json.encodeToString(ClientMessage.serializer(), message))

    private suspend inline fun <reified T : ServerMessage> WebSocketSession.next(timeoutMillis: Long = 5000): T = withTimeout(timeoutMillis) {
        while (true) {
            val frame = incoming.receive()
            if (frame is Frame.Text) {
                val message = json.decodeFromString(ServerMessage.serializer(), frame.readText())
                if (message is T) return@withTimeout message
            }
        }
        @Suppress("UNREACHABLE_CODE") error("No message")
    }

    @Test fun `server validates names origins and message limits`() {
        assertNull(validPlayerName(" "))
        assertNull(validPlayerName("x".repeat(21)))
        assertNull(validPlayerName("A\nB"))
        assertEquals("Anna", validPlayerName(" Anna "))
        assertTrue(isAllowedOrigin("https://mucken.example", "mucken.example", emptySet()))
        assertFalse(isAllowedOrigin("https://evil.example", "mucken.example", emptySet()))
        assertTrue(isAllowedOrigin("https://other.example", "mucken.example", setOf("https://other.example")))
        val limit = MessageLimit(maximum = 2)
        assertTrue(limit.allow())
        assertTrue(limit.allow())
        assertFalse(limit.allow())
    }

    @Test fun `tokens replace names for rejoin and old sockets cannot act`() = testApplication {
        application { gameModule(timing = fast) }
        val client = createClient { install(WebSockets) }
        val original = client.webSocketSession("/game")
        original.command(ClientMessage.CreateRoom("Anna"))
        val created = original.next<ServerMessage.RoomCreated>()
        original.next<ServerMessage.Snapshot>()
        val attacker = client.webSocketSession("/game")
        attacker.command(ClientMessage.RejoinRoom(created.roomCode, "Anna"))
        assertEquals("session_expired", attacker.next<ServerMessage.Error>().code)
        val replacement = client.webSocketSession("/game")
        replacement.command(ClientMessage.RejoinRoom(created.roomCode, created.reconnectToken))
        val restored = replacement.next<ServerMessage.RoomRejoined>()
        assertEquals(created.playerIndex, restored.playerIndex)
        assertEquals("lobby", replacement.next<ServerMessage.Snapshot>().phase)
        replacement.command(ClientMessage.StartGame)
        assertEquals("bidding", replacement.next<ServerMessage.Snapshot>().phase)
        replacement.close()
        attacker.close()
        original.close()
    }

    @Test fun `bidding and playing reconnect restore phase hand valid actions and final result`() = testApplication {
        application { gameModule(timing = fast) }
        val client = createClient { install(WebSockets) }
        var socket = client.webSocketSession("/game")
        socket.command(ClientMessage.CreateRoom("Anna"))
        val created = socket.next<ServerMessage.RoomCreated>()
        socket.next<ServerMessage.Snapshot>()
        for (seat in 1..3) {
            socket.command(ClientMessage.SetSeatAI(seat, false))
            socket.next<ServerMessage.Snapshot>()
        }
        socket.command(ClientMessage.StartGame)
        var snapshot = socket.next<ServerMessage.Snapshot>()
        while (snapshot.phase == "bidding" && snapshot.validBids.isEmpty()) snapshot = socket.next()
        assertEquals("bidding", snapshot.phase)
        assertEquals(6, snapshot.biddingHand.size)
        // Replace a live socket, reproducing the close/open ordering of a refresh.
        val replacement = client.webSocketSession("/game")
        replacement.command(ClientMessage.RejoinRoom(created.roomCode, created.reconnectToken))
        replacement.next<ServerMessage.RoomRejoined>()
        val restored = replacement.next<ServerMessage.Snapshot>()
        assertEquals(snapshot.biddingHand, restored.biddingHand)
        assertEquals(snapshot.validBids, restored.validBids)
        assertEquals(snapshot.biddingHistory, restored.biddingHistory)
        socket = replacement
        socket.command(ClientMessage.DeclareBid("WENZ"))
        snapshot = socket.next()
        while (snapshot.phase == "bidding") snapshot = socket.next()
        assertEquals("playing", snapshot.phase)
        while (snapshot.validCards.isEmpty()) snapshot = socket.next()
        val playing = client.webSocketSession("/game")
        playing.command(ClientMessage.RejoinRoom(created.roomCode, created.reconnectToken))
        playing.next<ServerMessage.RoomRejoined>()
        val restoredPlay = playing.next<ServerMessage.Snapshot>()
        assertEquals(snapshot.gameState!!.hand, restoredPlay.gameState!!.hand)
        assertEquals(snapshot.validCards, restoredPlay.validCards)
        assertTrue(restoredPlay.validBids.isEmpty())
        snapshot = restoredPlay
        while (snapshot.phase != "finished") {
            if (snapshot.validCards.isNotEmpty()) {
                val card = snapshot.validCards.first()
                playing.command(ClientMessage.PlayCard(card.color, card.value))
            }
            snapshot = playing.next()
        }
        assertEquals(120, snapshot.gameOver!!.scores.values.sum())
        assertEquals(4, snapshot.lastTrick!!.cards.size)
        assertTrue(snapshot.lastTrick.explanation.isNotBlank())
        val finished = client.webSocketSession("/game")
        finished.command(ClientMessage.RejoinRoom(created.roomCode, created.reconnectToken))
        finished.next<ServerMessage.RoomRejoined>()
        assertEquals(snapshot.gameOver, finished.next<ServerMessage.Snapshot>().gameOver)
        finished.close()
    }

    @Test fun `host departure reassigns host and settings require host and valid values`() = testApplication {
        application { gameModule(timing = fast) }
        val client = createClient { install(WebSockets) }
        val a = client.webSocketSession("/game")
        a.command(ClientMessage.CreateRoom("Anna"))
        val created = a.next<ServerMessage.RoomCreated>()
        a.next<ServerMessage.Snapshot>()
        val b = client.webSocketSession("/game")
        b.command(ClientMessage.JoinRoom(created.roomCode, "Bert"))
        b.next<ServerMessage.RoomJoined>()
        b.next<ServerMessage.Snapshot>()
        b.command(ClientMessage.SetRoomSettings(15, "fast"))
        b.next<ServerMessage.Error>()
        a.command(ClientMessage.SetRoomSettings(1, "fast"))
        a.next<ServerMessage.Error>()
        a.command(ClientMessage.SetRoomSettings(15, "fast"))
        assertEquals(15, a.next<ServerMessage.Snapshot>().lobby.turnSeconds)
        // Start, then leave while bidding: host migration also works mid-game.
        a.command(ClientMessage.StartGame)
        do { val s = b.next<ServerMessage.Snapshot>() } while (s.phase != "bidding")
        a.command(ClientMessage.LeaveRoom)
        var next = b.next<ServerMessage.Snapshot>()
        while (next.lobby.hostIndex != 1) next = b.next()
        assertEquals(1, next.lobby.hostIndex)
        assertEquals(1, next.lobby.players.size)
        b.close()
        a.close()
    }

    @Test fun `simultaneous join and seat claims cannot duplicate seats`() = testApplication {
        application { gameModule(timing = fast) }
        val client = createClient { install(WebSockets) }
        val a = client.webSocketSession("/game")
        a.command(ClientMessage.CreateRoom("Anna"))
        val created = a.next<ServerMessage.RoomCreated>()
        a.next<ServerMessage.Snapshot>()
        val guests = (1..3).map { client.webSocketSession("/game") }
        coroutineScope {
            guests.mapIndexed { i, socket -> async { socket.command(ClientMessage.JoinRoom(created.roomCode, "Gast $i")) } }.awaitAll()
        }
        val indexes = guests.map { it.next<ServerMessage.RoomJoined>().playerIndex }
        assertEquals(setOf(1, 2, 3), indexes.toSet())
        val fifth = client.webSocketSession("/game")
        fifth.command(ClientMessage.JoinRoom(created.roomCode, "Fünf"))
        assertTrue(fifth.next<ServerMessage.Error>().message.contains("voll"))
        guests.forEach { it.command(ClientMessage.SwitchSeat(0)) }
        guests.forEach { it.next<ServerMessage.Error>() }
        (guests + a + fifth).forEach { it.close() }
    }

    @Test fun `idle rooms expire cancel jobs and enforce capacity`() = runBlocking<Unit> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val manager = RoomManager(scope, fast.copy(idleMillis = 10), maxRooms = 1)
        try {
            val room = assertNotNull(manager.createRoom(emptyMap()))
            assertNull(manager.createRoom(emptyMap()))
            manager.cleanup(System.currentTimeMillis() + 100)
            assertNull(manager.getRoom(room.code))
            assertNotNull(manager.createRoom(emptyMap()))
        } finally { manager.close(); scope.cancel() }
    }

    @Test fun `a newcomer becomes host if the only previous player disconnected`() = testApplication {
        application { gameModule(timing = fast) }
        val client = createClient { install(WebSockets) }
        val a = client.webSocketSession("/game")
        a.command(ClientMessage.CreateRoom("Anna"))
        val created = a.next<ServerMessage.RoomCreated>()
        a.next<ServerMessage.Snapshot>()
        a.close()
        a.closeReason.await()
        val b = client.webSocketSession("/game")
        b.command(ClientMessage.JoinRoom(created.roomCode, "Bert"))
        b.next<ServerMessage.RoomJoined>()
        var snapshot = b.next<ServerMessage.Snapshot>()
        // The socket close handler may run just after the join.
        while (snapshot.lobby.hostIndex != 1) snapshot = b.next()
        assertEquals(2, snapshot.lobby.players.size) // Anna's private seat stays reserved.
        b.command(ClientMessage.StartGame)
        assertEquals("bidding", b.next<ServerMessage.Snapshot>().phase)
        b.close()
    }

    @Test fun `leaving revokes the seat token and permits a fresh lobby join`() = testApplication {
        application { gameModule(timing = fast) }
        val client = createClient { install(WebSockets) }
        val a = client.webSocketSession("/game")
        a.command(ClientMessage.CreateRoom("Anna"))
        val created = a.next<ServerMessage.RoomCreated>()
        a.next<ServerMessage.Snapshot>()
        a.command(ClientMessage.LeaveRoom)
        a.command(ClientMessage.RejoinRoom(created.roomCode, created.reconnectToken))
        assertEquals("session_expired", a.next<ServerMessage.Error>().code)
        a.command(ClientMessage.JoinRoom(created.roomCode, "Bert"))
        val joined = a.next<ServerMessage.RoomJoined>()
        assertEquals(created.playerIndex, joined.playerIndex)
        assertNotEquals(created.reconnectToken, joined.reconnectToken)
        a.close()
    }

    @Test fun `refresh preserves turn deadline and timer automatically passes an idle bidder`() = testApplication {
        application { gameModule(timing = fast) }
        val client = createClient { install(WebSockets) }
        val a = client.webSocketSession("/game")
        a.command(ClientMessage.CreateRoom("Anna"))
        val created = a.next<ServerMessage.RoomCreated>()
        a.next<ServerMessage.Snapshot>()
        for (seat in 1..3) {
            a.command(ClientMessage.SetSeatAI(seat, false))
            a.next<ServerMessage.Snapshot>()
        }
        a.command(ClientMessage.SetRoomSettings(15, "fast"))
        a.next<ServerMessage.Snapshot>()
        a.command(ClientMessage.StartGame)
        var snapshot = a.next<ServerMessage.Snapshot>()
        while (snapshot.validBids.isEmpty()) snapshot = a.next()
        val deadline = assertNotNull(snapshot.turnDeadline)
        a.command(ClientMessage.DeclareBid("OFFEN"))
        a.next<ServerMessage.Error>()
        val b = client.webSocketSession("/game")
        b.command(ClientMessage.RejoinRoom(created.roomCode, created.reconnectToken))
        b.next<ServerMessage.RoomRejoined>()
        snapshot = b.next()
        assertEquals(deadline, snapshot.turnDeadline)
        snapshot = b.next(20_000)
        assertTrue(snapshot.biddingHistory.any { it.playerIndex == created.playerIndex && it.declaredType == "PASS" })
        assertTrue(snapshot.validBids.isEmpty())
        b.close()
    }

    @Test fun `hints recommend a legal card with an honest explanation`() = testApplication {
        val network = NeuralNetwork(random = kotlin.random.Random(1))
        application { gameModule(mapOf(GameType.MUCK to network, GameType.WENZ to network), fast) }
        val client = createClient { install(WebSockets) }
        val a = client.webSocketSession("/game")
        a.command(ClientMessage.CreateRoom("Anna"))
        a.next<ServerMessage.RoomCreated>()
        a.next<ServerMessage.Snapshot>()
        for (seat in 1..3) {
            a.command(ClientMessage.SetSeatAI(seat, false))
            a.next<ServerMessage.Snapshot>()
        }
        a.command(ClientMessage.StartGame)
        var snapshot = a.next<ServerMessage.Snapshot>()
        while (snapshot.validBids.isEmpty()) snapshot = a.next()
        a.command(ClientMessage.DeclareBid("WENZ"))
        snapshot = a.next()
        while (snapshot.phase == "bidding") snapshot = a.next()
        while (snapshot.validCards.isEmpty()) snapshot = a.next()
        a.command(ClientMessage.RequestHint)
        val hint = a.next<ServerMessage.HintResponse>()
        assertTrue(hint.card in snapshot.validCards)
        assertTrue(hint.explanation.contains("keine Gewinngarantie"))
        a.close()
    }

    @Test fun `cross-origin sockets and excess messages are rejected`() = testApplication {
        application { gameModule(timing = fast) }
        val client = createClient { install(WebSockets) }
        val crossOrigin = client.webSocketSession("/game") {
            headers.append(HttpHeaders.Origin, "https://evil.example")
        }
        assertEquals(CloseReason.Codes.VIOLATED_POLICY.code, crossOrigin.closeReason.await()!!.code)
        val socket = client.webSocketSession("/game")
        repeat(31) { socket.send("{}") }
        val reason = withTimeout(5000) { socket.closeReason.await() }
        assertEquals(CloseReason.Codes.VIOLATED_POLICY.code, reason!!.code)
    }
}
