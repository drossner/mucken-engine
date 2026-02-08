package io.github.rossner.mucken.engine.server

import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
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
        if (hostIndex == fromIndex) hostIndex = toIndex
        return true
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
        return players.find { it.playerIndex == playerIndex }?.name ?: "KI ${playerIndex.name}"
    }

    fun buildLobbyUpdate(): ServerMessage.LobbyUpdate {
        return ServerMessage.LobbyUpdate(
            players = players.map { PlayerInfo(it.playerIndex.value, it.name, it.playerIndex == hostIndex) },
            hostIndex = hostIndex.value
        )
    }

    private fun resetForNewGame() {
        game = null
        aiSlots.clear()
        activeNetwork = null
        bidChannel = Channel(Channel.BUFFERED)
        activeGameType = GameType.MUCK
        state = RoomState.LOBBY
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
            if (playerIndex in aiSlots) {
                // AI bid: delay then decide based on Unter count
                delay(500)
                val player = g.player.first { it.playerIndex == playerIndex }
                val unterCount = player.cards.count { it.value == Value.UNTER }
                val bid = if (unterCount >= 2) "WENZ" else "MUCK"
                broadcastToAll(ServerMessage.BidUpdate(playerIndex.value, bid))
                if (bid == "WENZ") {
                    activeGameType = GameType.WENZ
                    return
                }
            } else {
                // Human bid: send request and wait
                val connected = getPlayer(playerIndex) ?: continue
                connected.session.sendMessage(ServerMessage.BidRequest(listOf("MUCK", "WENZ")))

                val bid = waitForBid(playerIndex)
                broadcastToAll(ServerMessage.BidUpdate(playerIndex.value, bid))
                if (bid == "WENZ") {
                    activeGameType = GameType.WENZ
                    return
                }
            }
        }

        // All passed — play Muck
        activeGameType = GameType.MUCK
    }

    private suspend fun waitForBid(expectedIndex: PlayerIndex): String {
        while (true) {
            val (fromIndex, bid) = bidChannel.receive()
            if (fromIndex != expectedIndex) continue
            return bid
        }
    }

    fun submitBid(playerIndex: PlayerIndex, gameType: String) {
        if (state != RoomState.PLAYING) return
        bidChannel.trySend(playerIndex to gameType)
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

        if (activeNetwork != null) {
            val agent = RLAgent(player, g, activeNetwork!!)
            val transfer = agent.doMove()
            card = transfer.cards.first()
            step(g, transfer)
        } else {
            // Fallback: random valid card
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
            val (fromIndex, card) = humanMoveChannel.receive()
            if (fromIndex != expectedIndex) continue

            val player = g.player.first { it.playerIndex == fromIndex }
            if (card !in player.cards || !isValidMove(g, card, player)) {
                getPlayer(fromIndex)?.session?.sendMessage(
                    ServerMessage.Error("Invalid move. Choose a valid card.")
                )
                // Re-send valid cards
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
