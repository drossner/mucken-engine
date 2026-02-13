package io.github.rossner.mucken.engine.server

import io.github.rossner.mucken.engine.agent.rl.FeatureEncoder
import io.github.rossner.mucken.engine.agent.rl.Matrix
import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import io.github.rossner.mucken.engine.agent.rl.Observation
import io.github.rossner.mucken.engine.agent.rl.RLAgent
import io.github.rossner.mucken.engine.functions.initGame
import io.github.rossner.mucken.engine.functions.step
import io.github.rossner.mucken.engine.model.*
import io.github.rossner.mucken.engine.util.isValidMove
import io.ktor.websocket.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.ConcurrentHashMap

enum class RoomState { LOBBY, PLAYING, FINISHED }

data class ConnectedPlayer(
    val session: WebSocketSession,
    val name: String,
    val playerIndex: PlayerIndex
)

class GameRoom(val code: String, private val networks: Map<GameType, NeuralNetwork?>) {
    var state = RoomState.LOBBY
        private set

    private val players = mutableListOf<ConnectedPlayer>()
    private val aiSlots = mutableSetOf<PlayerIndex>()
    private var game: Game? = null
    private var hostIndex: PlayerIndex = PlayerIndex.A
    private var activeNetwork: NeuralNetwork? = null

    // Match scores persist across games in the same room
    private val matchScores = mutableMapOf("M" to 0, "D" to 0)
    private var activeGameType = GameType.MUCK

    // Per-seat AI type (true = smart, false = random); persists across games in same room
    private val seatAIType = mutableMapOf(0 to true, 1 to true, 2 to true, 3 to true)
    private var hintsAllowed = true

    // Remembers which human name belongs to each seat, for rejoin after disconnect
    private val humanSlots = mutableMapOf<PlayerIndex, String>()

    // Channel for receiving human moves during gameplay
    private val humanMoveChannel = Channel<Pair<PlayerIndex, Card>>(Channel.BUFFERED)

    // Channel for receiving human bids during bidding phase
    private var bidChannel = Channel<Pair<PlayerIndex, String>>(Channel.BUFFERED)

    val playerCount get() = players.size
    val isEmpty get() = players.isEmpty()

    @Synchronized
    fun addPlayer(session: WebSocketSession, name: String): ConnectedPlayer? {
        if (state != RoomState.LOBBY || players.size >= 4) return null
        val index = PlayerIndex.entries.first { idx -> players.none { it.playerIndex == idx } }
        val player = ConnectedPlayer(session, name, index)
        players.add(player)
        humanSlots[index] = name
        if (players.size == 1) hostIndex = index
        return player
    }

    @Synchronized
    fun switchSeat(fromIndex: PlayerIndex, toIndex: PlayerIndex): Boolean {
        if (state != RoomState.LOBBY) return false
        if (players.any { it.playerIndex == toIndex }) return false
        val player = players.find { it.playerIndex == fromIndex } ?: return false
        players.remove(player)
        players.add(ConnectedPlayer(player.session, player.name, toIndex))
        humanSlots.remove(fromIndex)
        humanSlots[toIndex] = player.name
        if (hostIndex == fromIndex) hostIndex = toIndex
        return true
    }

    @Synchronized
    fun rejoinPlayer(session: WebSocketSession, playerIndex: PlayerIndex, playerName: String): ConnectedPlayer? {
        if (humanSlots[playerIndex] != playerName) return null
        if (players.any { it.playerIndex == playerIndex }) return null  // seat already taken
        val cp = ConnectedPlayer(session, playerName, playerIndex)
        players.add(cp)
        aiSlots.remove(playerIndex)
        return cp
    }

    @Synchronized
    fun removePlayer(playerIndex: PlayerIndex) {
        players.removeAll { it.playerIndex == playerIndex }
        // If game is running, mark this seat as AI
        if (state == RoomState.PLAYING) {
            aiSlots.add(playerIndex)
        }
        // If lobby and players remain, reassign host
        if (state == RoomState.LOBBY && players.isNotEmpty()) {
            hostIndex = players.first().playerIndex
        }
    }

    fun getPlayer(playerIndex: PlayerIndex): ConnectedPlayer? = players.find { it.playerIndex == playerIndex }
    fun isHost(playerIndex: PlayerIndex): Boolean = playerIndex == hostIndex
    fun isAI(playerIndex: PlayerIndex): Boolean = playerIndex in aiSlots

    fun getPlayerName(playerIndex: PlayerIndex): String {
        return players.find { it.playerIndex == playerIndex }?.name
            ?: humanSlots[playerIndex]
            ?: "KI ${playerIndex.name}"
    }

    fun setSeatAI(seatIndex: Int, useSmartAI: Boolean) {
        seatAIType[seatIndex] = useSmartAI
    }

    fun setHintsAllowed(allowed: Boolean) {
        hintsAllowed = allowed
    }

    fun buildLobbyUpdate(): ServerMessage.LobbyUpdate {
        return ServerMessage.LobbyUpdate(
            players = players.map { PlayerInfo(it.playerIndex.value, it.name, it.playerIndex == hostIndex) },
            hostIndex = hostIndex.value,
            seatAI = seatAIType.entries.associate { it.key.toString() to it.value },
            hintsAllowed = hintsAllowed
        )
    }

    private fun resetForNewGame() {
        game = null
        aiSlots.clear()
        activeNetwork = null
        bidChannel = Channel(Channel.BUFFERED)
        activeGameType = GameType.MUCK
        state = RoomState.LOBBY
        // Rebuild humanSlots from currently connected players
        humanSlots.clear()
        players.forEach { humanSlots[it.playerIndex] = it.name }
    }

    suspend fun sendCurrentState(playerIndex: PlayerIndex) {
        when (state) {
            RoomState.LOBBY -> getPlayer(playerIndex)?.session?.sendMessage(buildLobbyUpdate())
            RoomState.PLAYING, RoomState.FINISHED -> broadcastGameState()
        }
    }

    suspend fun startGame(scope: CoroutineScope) {
        if (state == RoomState.FINISHED) {
            resetForNewGame()
        }
        if (state != RoomState.LOBBY || players.isEmpty()) return

        // Fill empty seats with AI
        PlayerIndex.entries.forEach { idx ->
            if (players.none { it.playerIndex == idx }) {
                aiSlots.add(idx)
            }
        }

        // Initialize the engine game
        val g = initGame(randStart = true)
        step(g, StateTransfer.InitTransfer)
        game = g

        state = RoomState.PLAYING

        // Send each player their hand for bidding phase
        for (cp in players) {
            val player = g.player.first { it.playerIndex == cp.playerIndex }
            val hand = player.cards.sortedWith(compareBy({ it.color }, { it.value })).map { it.toDto() }
            cp.session.sendMessage(ServerMessage.BiddingStarted(hand))
        }

        // Launch the game loop (includes bidding)
        scope.launch {
            runBidding(g)
            g.gameType = activeGameType
            g.state = State.RUNNING

            activeNetwork = networks[g.gameType]

            // Now signal playing phase
            broadcastToAll(ServerMessage.GameStarted)

            runGameLoop()
        }
    }

    private suspend fun runBidding(g: Game) {
        // Determine player order starting from g.activePlayer (circular)
        val allIndices = PlayerIndex.entries
        val startPos = allIndices.indexOf(g.activePlayer.playerIndex)
        val order = (0 until 4).map { allIndices[(startPos + it) % 4] }

        for (playerIndex in order) {
            val bid: String
            if (playerIndex in aiSlots) {
                // AI thinking delay
                delay(800)
                val player = g.player.first { it.playerIndex == playerIndex }
                val unterCount = player.cards.count { it.value == Value.UNTER }
                // Probabilistic Wenz decision — not a hard threshold
                val wenzProb = when (unterCount) {
                    0 -> 0.02
                    1 -> 0.12
                    2 -> 0.38
                    3 -> 0.68
                    else -> 0.92
                }
                bid = if (kotlin.random.Random.nextDouble() < wenzProb) "WENZ" else "MUCK"
            } else {
                // Human bid: send request and wait
                val connected = getPlayer(playerIndex) ?: continue
                connected.session.sendMessage(ServerMessage.BidRequest(listOf("MUCK", "WENZ")))
                bid = waitForBid(playerIndex)
            }

            broadcastToAll(ServerMessage.BidUpdate(playerIndex.value, bid))
            // Pause so all players can read who bid what
            delay(1000)

            if (bid == "WENZ") {
                activeGameType = GameType.WENZ
                return
            }
        }

        // All passed — play Muck
        activeGameType = GameType.MUCK
    }

    private suspend fun waitForBid(expectedIndex: PlayerIndex): String {
        while (true) {
            val result = withTimeoutOrNull(3_000) { bidChannel.receive() }
            if (result == null) {
                if (getPlayer(expectedIndex) == null) return "MUCK" // auto-pass
                continue
            }
            val (fromIndex, bid) = result
            if (fromIndex != expectedIndex) continue
            return bid
        }
    }

    fun submitBid(playerIndex: PlayerIndex, gameType: String) {
        if (state != RoomState.PLAYING) return
        bidChannel.trySend(playerIndex to gameType)
    }

    suspend fun requestHint(playerIndex: PlayerIndex) {
        if (!hintsAllowed) return
        val g = game ?: return
        val network = activeNetwork ?: run {
            getPlayer(playerIndex)?.session?.sendMessage(ServerMessage.Error("Kein Modell geladen — kein Tipp verfügbar"))
            return
        }
        if (g.state != State.RUNNING) return
        val player = g.player.first { it.playerIndex == playerIndex }

        val observation = Observation.fromGame(g, player)
        val features = FeatureEncoder.encode(observation)
        val logits = network.forwardWithCache(features).z3.copyOf()

        // Mask invalid actions
        for (i in logits.indices) {
            val card = FeatureEncoder.indexToCard(i)
            if (card !in player.cards || !isValidMove(g, card, player)) {
                logits[i] = -1e9
            }
        }

        val bestIndex = logits.indices.maxByOrNull { logits[it] } ?: return
        val bestCard = FeatureEncoder.indexToCard(bestIndex)
        getPlayer(playerIndex)?.session?.sendMessage(ServerMessage.HintResponse(bestCard.toDto()))
    }

    private suspend fun runGameLoop() {
        val g = game ?: return

        // Send initial state to all players
        broadcastGameState()

        while (g.state == State.RUNNING) {
            val activeIdx = g.activePlayer.playerIndex

            if (activeIdx in aiSlots) {
                // AI turn
                delay(500) // Small delay so humans can see what's happening
                playAIMove(g, activeIdx)
            } else {
                // Human turn — send your_turn message and wait
                sendYourTurn(g, activeIdx)
                waitForHumanMove(g, activeIdx)
            }
        }

        // Delay so the last card/trick is visible before game over
        delay(1500)

        // Game over — compute match scores
        state = RoomState.FINISHED
        val scores = g.calculateScore()
        val mScore = scores[TeamIndex.M] ?: 0
        val dScore = scores[TeamIndex.D] ?: 0
        val winningTeam = when {
            mScore > dScore -> "M"
            dScore > mScore -> "D"
            else -> "draw"
        }

        val gamePoints = if (activeGameType == GameType.WENZ) 3 else 2
        if (winningTeam != "draw") {
            matchScores[winningTeam] = (matchScores[winningTeam] ?: 0) + gamePoints
        }
        val matchWinner = matchScores.entries.firstOrNull { it.value >= 21 }?.key

        broadcastToAll(ServerMessage.GameOver(
            scores = mapOf("M" to mScore, "D" to dScore),
            winningTeam = winningTeam,
            players = buildGamePlayerInfos(),
            gamePoints = gamePoints,
            matchScores = matchScores.toMap(),
            matchWinner = matchWinner
        ))
    }

    private suspend fun playAIMove(g: Game, playerIndex: PlayerIndex) {
        val player = g.player.first { it.playerIndex == playerIndex }
        val card: Card

        // Save board before step() resolves it atomically
        val boardBeforeStep = g.board.cards.map { (c, p) ->
            BoardCardDto(c.toDto(), p.playerIndex.value, getPlayerName(p.playerIndex))
        }

        if (seatAIType[playerIndex.value] == true && activeNetwork != null) {
            val agent = RLAgent(player, g, activeNetwork!!)
            val transfer = agent.doMove()
            card = transfer.cards.first()
            step(g, transfer)
        } else {
            // Random valid card
            val validCards = player.cards.filter { isValidMove(g, it, player) }
            card = validCards.random()
            val transfer = StateTransfer.CardTransfer(playerIndex, listOf(card), TransferType.INPUT)
            step(g, transfer)
        }

        broadcastCardPlayed(playerIndex, card)

        // If a trick was just completed, show all 4 cards before clearing
        if (g.board.cards.isEmpty() && boardBeforeStep.size == 3) {
            val fullBoard = boardBeforeStep + BoardCardDto(card.toDto(), playerIndex.value, getPlayerName(playerIndex))
            broadcastGameState(boardOverride = fullBoard)
            delay(2500)
        }

        checkTrickEnd(g)
    }

    private suspend fun sendYourTurn(g: Game, playerIndex: PlayerIndex) {
        val player = g.player.first { it.playerIndex == playerIndex }
        val validCards = player.cards.filter { isValidMove(g, it, player) }

        val connected = getPlayer(playerIndex) ?: return
        connected.session.sendMessage(ServerMessage.YourTurn(
            validCards = validCards.map { it.toDto() }
        ))

        // Also broadcast updated state so everyone sees the board
        broadcastGameState()
    }

    private suspend fun waitForHumanMove(g: Game, expectedIndex: PlayerIndex) {
        while (true) {
            // Poll every 3s so we can detect disconnects
            val received = withTimeoutOrNull(3_000) { humanMoveChannel.receive() }

            if (received == null) {
                if (getPlayer(expectedIndex) == null) {
                    // Player disconnected — AI takes over this move
                    playAIMove(g, expectedIndex)
                    return
                }
                continue // still connected but no move yet, keep waiting
            }

            val (fromIndex, card) = received
            if (fromIndex != expectedIndex) continue

            val player = g.player.first { it.playerIndex == fromIndex }
            if (card !in player.cards || !isValidMove(g, card, player)) {
                getPlayer(fromIndex)?.session?.sendMessage(
                    ServerMessage.Error("Invalid move. Choose a valid card.")
                )
                sendYourTurn(g, fromIndex)
                continue
            }

            val boardBeforeStep = g.board.cards.map { (c, p) ->
                BoardCardDto(c.toDto(), p.playerIndex.value, getPlayerName(p.playerIndex))
            }
            val transfer = StateTransfer.CardTransfer(fromIndex, listOf(card), TransferType.INPUT)
            step(g, transfer)
            broadcastCardPlayed(fromIndex, card)

            if (g.board.cards.isEmpty() && boardBeforeStep.size == 3) {
                val fullBoard = boardBeforeStep + BoardCardDto(card.toDto(), fromIndex.value, getPlayerName(fromIndex))
                broadcastGameState(boardOverride = fullBoard)
                delay(2500)
            }

            checkTrickEnd(g)
            break
        }
    }

    suspend fun submitMove(playerIndex: PlayerIndex, color: String, value: String) {
        if (state != RoomState.PLAYING) return
        val card = parseCard(color, value) ?: run {
            getPlayer(playerIndex)?.session?.sendMessage(
                ServerMessage.Error("Unknown card: $color $value")
            )
            return
        }
        humanMoveChannel.send(playerIndex to card)
    }

    private suspend fun checkTrickEnd(g: Game) {
        // If the board was just cleared (trick completed), broadcast trick result
        if (g.board.cards.isEmpty() && g.state == State.RUNNING) {
            val scores = g.calculateScore()
            broadcastToAll(ServerMessage.TrickWon(
                winnerIndex = g.activePlayer.playerIndex.value,
                winnerName = getPlayerName(g.activePlayer.playerIndex),
                cards = emptyList(),
                scores = mapOf("M" to (scores[TeamIndex.M] ?: 0), "D" to (scores[TeamIndex.D] ?: 0))
            ))
        }
        broadcastGameState()
    }

    private fun buildGamePlayerInfos(): List<GamePlayerInfo> {
        val g = game ?: return emptyList()
        return PlayerIndex.entries.map { idx ->
            val player = g.player.first { it.playerIndex == idx }
            GamePlayerInfo(
                index = idx.value,
                name = getPlayerName(idx),
                isAI = idx in aiSlots,
                team = if (idx.value % 2 == 0) "M" else "D",
                cardsRemaining = player.cards.size
            )
        }
    }

    private suspend fun broadcastGameState(boardOverride: List<BoardCardDto>? = null) {
        val g = game ?: return
        val scores = g.calculateScore()
        val round = 6 - (g.player.first().cards.size.coerceAtLeast(
            if (g.board.cards.isNotEmpty()) g.player.first().cards.size else g.player.first().cards.size
        ))

        for (cp in players) {
            val player = g.player.first { it.playerIndex == cp.playerIndex }
            val hand = player.cards.sortedWith(compareBy({ it.color }, { it.value })).map { it.toDto() }
            val board = boardOverride ?: g.board.cards.map { (card, boardPlayer) ->
                BoardCardDto(card.toDto(), boardPlayer.playerIndex.value, getPlayerName(boardPlayer.playerIndex))
            }

            cp.session.sendMessage(ServerMessage.GameState(
                hand = hand,
                board = board,
                scores = mapOf("M" to (scores[TeamIndex.M] ?: 0), "D" to (scores[TeamIndex.D] ?: 0)),
                activePlayerIndex = g.activePlayer.playerIndex.value,
                round = round.coerceIn(0, 5),
                players = buildGamePlayerInfos(),
                matchScores = matchScores.toMap(),
                gameType = activeGameType.name
            ))
        }
    }

    private suspend fun broadcastCardPlayed(playerIndex: PlayerIndex, card: Card) {
        broadcastToAll(ServerMessage.CardPlayed(
            playerIndex = playerIndex.value,
            playerName = getPlayerName(playerIndex),
            card = card.toDto()
        ))
    }

    private suspend fun broadcastToAll(msg: ServerMessage) {
        val text = json.encodeToString(ServerMessage.serializer(), msg)
        for (cp in players) {
            try {
                cp.session.send(text)
            } catch (_: Exception) {
                // Player disconnected
            }
        }
    }

    private suspend fun WebSocketSession.sendMessage(msg: ServerMessage) {
        try {
            send(json.encodeToString(ServerMessage.serializer(), msg))
        } catch (_: Exception) {
            // Disconnected
        }
    }
}

// ── Helpers ───────────────────────────────────────────────────────────

fun Card.toDto() = CardDto(color.name, value.name)

fun parseCard(color: String, value: String): Card? {
    val c = try { Color.valueOf(color) } catch (_: Exception) { return null }
    val v = try { Value.valueOf(value) } catch (_: Exception) { return null }
    return Card(c, v)
}

// ── Room Manager ──────────────────────────────────────────────────────

object RoomManager {
    private val rooms = ConcurrentHashMap<String, GameRoom>()
    private val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun createRoom(networks: Map<GameType, NeuralNetwork?>): GameRoom {
        var code: String
        do {
            code = (1..4).map { chars.random() }.joinToString("")
        } while (rooms.containsKey(code))

        val room = GameRoom(code, networks)
        rooms[code] = room
        return room
    }

    fun getRoom(code: String): GameRoom? = rooms[code.uppercase()]

    fun removeRoom(code: String) {
        rooms.remove(code)
    }

    fun cleanupFinished() {
        rooms.entries.removeAll { it.value.state == RoomState.FINISHED && it.value.isEmpty }
    }
}
