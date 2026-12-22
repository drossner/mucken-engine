package io.github.rossner.mucken.engine.server

import io.github.rossner.mucken.engine.agent.rl.*
import io.github.rossner.mucken.engine.agent.BiddingAgent
import io.github.rossner.mucken.engine.agent.rl.bidding.BiddingObservation
import io.github.rossner.mucken.engine.agent.rl.bidding.RLBiddingAgent
import io.github.rossner.mucken.engine.functions.announceCounter
import io.github.rossner.mucken.engine.functions.legalCounter
import io.github.rossner.mucken.engine.functions.settleContract
import io.github.rossner.mucken.engine.functions.startContractPlay
import io.github.rossner.mucken.engine.functions.initGame
import io.github.rossner.mucken.engine.functions.step
import io.github.rossner.mucken.engine.model.*
import io.github.rossner.mucken.engine.util.isCardTrumpf
import io.github.rossner.mucken.engine.util.isValidMove
import io.ktor.websocket.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class RoomState { LOBBY, BIDDING, PLAYING, FINISHED }

internal fun aiName(index: PlayerIndex): String = when (index) {
    PlayerIndex.A -> "Wolfgang"
    PlayerIndex.B -> "Magic Mike"
    PlayerIndex.C -> "Saach Kadder"
    PlayerIndex.D -> "Berry"
}

data class RoomTiming(
    val aiMillis: Long = 800,
    val trickMillis: Long = 2500,
    val disconnectGraceMillis: Long = 10_000,
    val idleMillis: Long = 30 * 60_000,
    // Keep injected fast test timings fast, but allow a readable pause in real auctions.
    val biddingMillis: Long = aiMillis * 9 / 4
) {
    internal fun aiDelay(pace: String, bidding: Boolean): Long {
        val factor = if (bidding) {
            when (pace) { "fast" -> .6; "relaxed" -> 1.5; else -> 1.0 }
        } else {
            when (pace) { "fast" -> .2; "relaxed" -> 1.8; else -> 1.0 }
        }
        return ((if (bidding) biddingMillis else aiMillis) * factor).toLong()
    }
}

private data class Seat(
    val name: String,
    val token: String = UUID.randomUUID().toString(),
    var session: WebSocketSession?
)

/**
 * All mutable state belongs to this mutex. Timers enqueue a short transition rather
 * than holding a lock while waiting for a player. Each timer is tied to a room job
 * and a generation, so an old timeout cannot play a card in a later turn.
 */
class GameRoom(
    val code: String,
    private val networks: Map<GameType, NeuralNetwork?>,
    parentScope: CoroutineScope,
    private val timing: RoomTiming = RoomTiming(),
    private val trainedBidder: RLBiddingAgent? = null
) {
    private val job = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + job)
    private val mutex = Mutex()
    private val seats = mutableMapOf<PlayerIndex, Seat>()
    private val smartAI = mutableMapOf(0 to true, 1 to true, 2 to true, 3 to true)
    private var host = PlayerIndex.A
    // Chosen once for the first hand, then advanced only on an accepted new game.
    // Host migration, reconnects and trick winners never change the dealer.
    private var dealer: PlayerIndex? = null
    private var game: Game? = null
    private var gameType = GameType.MUCK
    private var hintsAllowed = true
    private var turnSeconds = 0
    private var pace = "normal"
    private val matchScores = mutableMapOf("M" to 0, "D" to 0)
    private var bidding: Bidding? = null
    private val biddingAgent = BiddingAgent()
    private var lastTrick: ServerMessage.TrickWon? = null
    private var result: ServerMessage.GameOver? = null
    private var displayedBoard: List<BoardCardDto>? = null
    private var timer: Job? = null
    private var generation = 0L
    private var deadline: Long? = null
    private var humanDeadline: Long? = null
    private var closed = false
    private var lastActivity = System.currentTimeMillis()
    @Volatile var state = RoomState.LOBBY
        private set

    suspend fun join(session: WebSocketSession, rawName: String, created: Boolean = false): Boolean = mutex.withLock {
        val name = validPlayerName(rawName)
            ?: return@withLock reject(session, "Der Name muss 1–20 Zeichen lang sein und darf keine Steuerzeichen enthalten.")
        if (closed || state != RoomState.LOBBY) return@withLock reject(session, "Das Spiel läuft bereits.")
        val index = PlayerIndex.entries.firstOrNull { it !in seats }
            ?: return@withLock reject(session, "Der Raum ist voll.")
        val seat = Seat(name, session = session)
        seats[index] = seat
        if (!connected(host)) host = index
        touch()
        send(session, if (created) ServerMessage.RoomCreated(code, index.value, seat.token)
            else ServerMessage.RoomJoined(code, index.value, seat.token))
        broadcast()
        true
    }

    suspend fun rejoin(session: WebSocketSession, token: String): Boolean = mutex.withLock {
        val entry = seats.entries.firstOrNull { it.value.token == token }
        if (closed || entry == null) return@withLock reject(session, "Die Sitzung ist abgelaufen. Bitte erneut beitreten.", "session_expired")
        // A refresh may establish its new socket before the old close callback arrives.
        // Replace it, but only the currently registered socket can act or disconnect.
        val old = entry.value.session
        entry.value.session = session
        if (!connected(host)) host = entry.key
        if (old != null && old !== session) {
            withTimeoutOrNull(1000) { old.close(CloseReason(4001, "Sitzung in neuem Fenster geöffnet")) }
        }
        touch()
        send(session, ServerMessage.RoomRejoined(code, entry.key.value, entry.value.token))
        if (isActive(entry.key) && displayedBoard == null) scheduleTurn()
        broadcast()
        true
    }

    suspend fun disconnect(session: WebSocketSession, leave: Boolean = false) = mutex.withLock {
        val entry = seats.entries.firstOrNull { it.value.session === session } ?: return@withLock
        entry.value.session = null
        touch()
        // Explicitly leaving invalidates the reconnect token. Ordinary disconnects
        // reserve the seat until the room expires, including in the lobby.
        if (leave) seats.remove(entry.key)
        if (host == entry.key) {
            seats.entries.firstOrNull { it.value.session != null }?.let { host = it.key }
        }
        if (isActive(entry.key) && displayedBoard == null) scheduleTurn()
        broadcast()
    }

    suspend fun handle(session: WebSocketSession, message: ClientMessage) = mutex.withLock {
        val index = seats.entries.firstOrNull { it.value.session === session }?.key
        if (index == null) {
            reject(session, "Bitte zuerst einem Raum beitreten.", "session_expired")
            return@withLock
        }
        touch()
        when (message) {
            ClientMessage.StartGame -> {
                if (index != host || state !in listOf(RoomState.LOBBY, RoomState.FINISHED)) {
                    reject(session, "Nur der Host kann ein neues Spiel starten.")
                } else if (result?.matchWinner != null) {
                    reject(session, "Der Match ist beendet. Erstelle einen neuen Raum.")
                } else start()
            }
            is ClientMessage.SwitchSeat -> {
                val target = PlayerIndex.entries.getOrNull(message.targetIndex)
                if (state != RoomState.LOBBY || target == null || target in seats) {
                    reject(session, "Dieser Platz ist nicht verfügbar.")
                } else {
                    val seat = seats.remove(index)!!
                    seats[target] = seat
                    if (host == index) host = target
                    send(session, ServerMessage.RoomJoined(code, target.value, seat.token))
                    broadcast()
                }
            }
            is ClientMessage.SetSeatAI -> {
                if (canConfigure(index) && message.seatIndex in 0..3) {
                    smartAI[message.seatIndex] = message.useSmartAI
                    broadcast()
                } else reject(session, "Diese Einstellung kann nur der Host zwischen Spielen ändern.")
            }
            is ClientMessage.SetHintsAllowed -> {
                if (canConfigure(index)) {
                    hintsAllowed = message.allowed
                    broadcast()
                } else reject(session, "Diese Einstellung kann nur der Host zwischen Spielen ändern.")
            }
            is ClientMessage.SetRoomSettings -> {
                if (canConfigure(index) && message.turnSeconds in listOf(0, 15, 30, 60)
                    && message.pace in listOf("fast", "normal", "relaxed")) {
                    turnSeconds = message.turnSeconds
                    pace = message.pace
                    broadcast()
                } else reject(session, "Ungültige Raumeinstellung.")
            }
            is ClientMessage.DeclareBid -> {
                val bid = runCatching { Bid.valueOf(message.gameType) }.getOrNull()
                if (state != RoomState.BIDDING || !isActive(index)) {
                    reject(session, "Du bist mit der Ansage nicht dran.")
                } else if (message.gameType != "PASS" && (bid == null || bid !in bidding!!.legalBids(index))) {
                    reject(session, "Die Ansage muss höher sein als das aktuelle Spiel.")
                } else acceptBid(index, bid)
            }
            is ClientMessage.Counter -> {
                val counter = runCatching { Counter.valueOf(message.counter) }.getOrNull()
                if (counter == null || counter != counterFor(index)) reject(session, "Kontra/Re ist hier nicht erlaubt oder du hast bereits eine Karte gespielt.")
                else acceptCounter(index, counter)
            }
            is ClientMessage.PlayCard -> {
                val g = game
                val card = parseCard(message.color, message.value)
                if (state != RoomState.PLAYING || !isActive(index) || displayedBoard != null || g == null) {
                    reject(session, "Du bist nicht dran.")
                } else if (card == null || card !in g.activePlayer.cards || !isValidMove(g, card, g.activePlayer)) {
                    reject(session, "Bitte bediene die angespielte Farbe bzw. Trumpf, wenn du kannst.")
                } else play(index, card)
            }
            ClientMessage.RequestHint -> hint(session, index)
            else -> reject(session, "Diese Aktion ist hier nicht verfügbar.")
        }
    }

    private fun canConfigure(index: PlayerIndex) = index == host && state in listOf(RoomState.LOBBY, RoomState.FINISHED)
    private fun touch() { lastActivity = System.currentTimeMillis() }
    private fun activeIndex(): PlayerIndex? = when (state) {
        RoomState.BIDDING -> bidding?.activePlayer
        RoomState.PLAYING -> game?.activePlayer?.playerIndex
        else -> null
    }
    private fun isActive(index: PlayerIndex) = activeIndex() == index
    private fun name(index: PlayerIndex) = seats[index]?.name ?: aiName(index)
    private fun connected(index: PlayerIndex) = seats[index]?.session != null
    private fun network() = networks[if (gameType == GameType.PFLICHT_MUCK) GameType.MUCK else gameType]
    private fun currentContract() = if (state == RoomState.BIDDING) bidding?.contract else game?.contract
    private fun counterFor(index: PlayerIndex): Counter? = when (state) {
        RoomState.BIDDING -> bidding?.contract?.legalCounter(index, false)
        RoomState.PLAYING -> game?.let { legalCounter(it, index) }
        else -> null
    }
    private fun scoreMap() = game?.calculateScore()?.mapKeys { it.key.name } ?: mapOf("M" to 0, "D" to 0)
    private fun matchScore() = MatchScore(matchScores.getValue("M"), matchScores.getValue("D"))
    private fun delayFor(base: Long) = (base * when (pace) { "fast" -> .2; "relaxed" -> 1.8; else -> 1.0 }).toLong()

    private suspend fun start() {
        cancelTimer()
        humanDeadline = null
        val nextDealer = dealer?.nextClockwise() ?: PlayerIndex.entries.random()
        val forehand = nextDealer.nextClockwise()
        game = initGame(startPlayer = forehand).also { step(it, StateTransfer.InitTransfer) }
        dealer = nextDealer
        gameType = GameType.MUCK
        lastTrick = null
        displayedBoard = null
        result = null
        bidding = Bidding(forehand)
        state = RoomState.BIDDING
        scheduleTurn()
        broadcast()
    }

    private fun cancelTimer() {
        generation++
        timer?.cancel()
        timer = null
        deadline = null
    }

    private fun schedule(delayMillis: Long, visibleDeadline: Boolean = false, action: suspend () -> Unit) {
        cancelTimer()
        val expected = generation
        if (visibleDeadline) deadline = System.currentTimeMillis() + delayMillis
        timer = scope.launch {
            delay(delayMillis)
            mutex.withLock {
                if (!closed && generation == expected) {
                    // Do not cancel the coroutine that is executing this transition.
                    timer = null
                    action()
                }
            }
        }
    }

    private fun scheduleTurn(afterAuction: Boolean = false) {
        val index = activeIndex() ?: return
        val human = connected(index)
        val reserved = index in seats
        when {
            human && turnSeconds == 0 -> cancelTimer()
            human -> {
                val expires = humanDeadline ?: (System.currentTimeMillis() + turnSeconds * 1000L).also { humanDeadline = it }
                schedule((expires - System.currentTimeMillis()).coerceAtLeast(0), visibleDeadline = true) { automaticTurn(index) }
                deadline = expires
            }
            reserved -> {
                val remaining = humanDeadline?.let { (it - System.currentTimeMillis()).coerceAtLeast(0) }
                schedule(minOf(timing.disconnectGraceMillis, remaining ?: timing.disconnectGraceMillis), visibleDeadline = true) { automaticTurn(index) }
            }
            else -> schedule(timing.aiDelay(pace, state == RoomState.BIDDING || afterAuction)) { automaticTurn(index) }
        }
    }

    private suspend fun automaticTurn(index: PlayerIndex) {
        if (!isActive(index)) return
        when (state) {
            RoomState.BIDDING -> {
                val hand = game!!.player.first { it.playerIndex == index }.cards.toList()
                val decision = if (smartAI[index.value] == true && index !in seats) {
                    trainedBidder?.decide(BiddingObservation.auction(hand, index, bidding!!, matchScore()))?.decision()
                        ?: biddingAgent.decide(hand, index, bidding!!)
                } else null
                if (decision?.counter != null) acceptCounter(index, decision.counter)
                else acceptBid(index, decision?.bid)
            }
            RoomState.PLAYING -> {
                val g = game!!
                val player = g.player.first { it.playerIndex == index }
                if (smartAI[index.value] == true && !connected(index) && counterFor(index) != null) {
                    val counter = if (trainedBidder != null) {
                        trainedBidder.decide(BiddingObservation.counter(g, index, bidding!!, matchScore())).counter
                    } else g.contract?.let { biddingAgent.counter(player.cards.toList(), index, it) }
                    if (counter != null) acceptCounter(index, counter)
                }
                val valid = player.cards.filter { isValidMove(g, it, player) }
                val card = if (smartAI[index.value] == true && network() != null) {
                    // Same frozen, greedy card policy used to train/evaluate the bidder.
                    val logits = network()!!.forwardWithCache(FeatureEncoder.encode(Observation.fromGame(g, player))).z3
                    valid.maxBy { logits[FeatureEncoder.cardToIndex(it)] }
                } else valid.random()
                play(index, card)
            }
            else -> Unit
        }
    }

    private suspend fun acceptBid(index: PlayerIndex, bid: Bid?) {
        cancelTimer()
        humanDeadline = null
        bidding!!.announce(index, bid)
        if (bidding!!.completed) beginPlay()
        scheduleTurn(afterAuction = bidding!!.completed)
        broadcast()
    }

    private fun beginPlay() {
        startContractPlay(game!!, bidding!!)
        gameType = game!!.gameType
        state = RoomState.PLAYING
    }

    private suspend fun acceptCounter(index: PlayerIndex, counter: Counter) {
        if (state == RoomState.BIDDING) {
            cancelTimer()
            humanDeadline = null
            bidding!!.counter(index)
            beginPlay()
            scheduleTurn(afterAuction = true)
        } else {
            announceCounter(game!!, index, counter)
        }
        broadcast()
    }

    private suspend fun play(index: PlayerIndex, card: Card) {
        cancelTimer()
        humanDeadline = null
        val g = game!!
        val fullBoard = g.board.cards.map { (c, p) -> BoardCardDto(c.toDto(), p.playerIndex.value, name(p.playerIndex)) } +
            BoardCardDto(card.toDto(), index.value, name(index))
        val before = scoreMap()
        step(g, StateTransfer.CardTransfer(index, listOf(card), TransferType.INPUT))
        if (fullBoard.size == 4) {
            val after = scoreMap()
            val winningTeam = after.keys.firstOrNull { after.getValue(it) > before.getValue(it) }
            val winner = g.activePlayer.playerIndex
            lastTrick = ServerMessage.TrickWon(
                winner.value, name(winner), fullBoard.map { it.card }, after,
                trickExplanation(fullBoard, winner, gameType) +
                    " ${fullBoard.sumOf { parseCard(it.card.color, it.card.value)!!.value.points }} Augen für Team ${winningTeam ?: if (winner.value % 2 == 0) "M" else "D"}."
            )
            displayedBoard = fullBoard
            schedule(delayFor(timing.trickMillis)) {
                displayedBoard = null
                if (g.state != State.RUNNING) finish() else scheduleTurn()
                broadcast()
            }
        } else scheduleTurn()
        broadcast()
    }

    private fun finish() {
        cancelTimer()
        state = RoomState.FINISHED
        val scores = scoreMap()
        val settlement = settleContract(game!!)
        val winner = settlement.winningTeam?.name ?: "draw"
        val points = settlement.points
        if (winner != "draw") matchScores[winner] = matchScores.getValue(winner) + points
        result = ServerMessage.GameOver(scores, winner, playerInfos(), points, matchScores.toMap(),
            matchScores.entries.firstOrNull { it.value >= 21 }?.key, currentContract()?.toDto(),
            ScoringDto(settlement.basePoints, settlement.schneiderBonus, settlement.schwarzBonus,
                settlement.multiplier, settlement.declarationSucceeded, settlement.explanation))
    }

    private suspend fun hint(session: WebSocketSession, index: PlayerIndex) {
        val g = game
        val net = network()
        if (!hintsAllowed || state != RoomState.PLAYING || !isActive(index) || displayedBoard != null || g == null) {
            reject(session, "Tipps sind nur während deines Zuges verfügbar.")
            return
        }
        if (net == null) {
            reject(session, "Kein KI-Modell geladen — kein Tipp verfügbar.")
            return
        }
        val player = g.activePlayer
        val logits = net.forwardWithCache(FeatureEncoder.encode(Observation.fromGame(g, player))).z3.copyOf()
        val valid = player.cards.filter { isValidMove(g, it, player) }
        val card = valid.maxBy { logits[FeatureEncoder.cardToIndex(it)] }
        val lead = g.board.cards.firstOrNull()?.first
        val reason = when {
            lead == null -> "Du spielst aus und darfst jede Karte wählen."
            isCardTrumpf(lead, gameType) && isCardTrumpf(card, gameType) -> "Trumpf wurde angespielt; du bedienst Trumpf."
            !isCardTrumpf(lead, gameType) && card.color == lead.color && !isCardTrumpf(card, gameType) -> "Du bedienst die angespielte Farbe ${lead.color.commonName}."
            else -> "Du hast keine Karte zum Bedienen und darfst frei wählen."
        }
        send(session, ServerMessage.HintResponse(card.toDto(),
            "$reason Das Modell bevorzugt ${card.consolePrint()} unter den erlaubten Karten. Das ist eine Empfehlung, keine Gewinngarantie."))
    }

    private fun playerInfos() = PlayerIndex.entries.map { index ->
        GamePlayerInfo(index.value, name(index), !connected(index),
            if (index.value % 2 == 0) "M" else "D",
            game?.player?.first { it.playerIndex == index }?.cards?.size ?: 6)
    }

    private fun snapshot(index: PlayerIndex): ServerMessage.Snapshot {
        val g = game
        val hand = g?.player?.first { it.playerIndex == index }?.cards
            ?.sortedWith(compareBy({ it.color }, { it.value }))?.map { it.toDto() } ?: emptyList()
        val active = isActive(index) && displayedBoard == null
        return ServerMessage.Snapshot(
            phase = state.name.lowercase(),
            playerIndex = index.value,
            lobby = ServerMessage.LobbyUpdate(
                seats.map { (i, seat) -> PlayerInfo(i.value, seat.name + if (seat.session == null) " (offline)" else "", i == host) },
                host.value, smartAI.mapKeys { it.key.toString() }, hintsAllowed, turnSeconds, pace),
            gameState = if (g == null || state == RoomState.BIDDING) null else ServerMessage.GameState(
                hand, displayedBoard ?: g.board.cards.map { (c, p) -> BoardCardDto(c.toDto(), p.playerIndex.value, name(p.playerIndex)) },
                scoreMap(), g.activePlayer.playerIndex.value, g.scoreStacks.values.sumOf { it.cards.size } / 4,
                playerInfos(), matchScores.toMap(), gameType.name),
            biddingHand = if (state == RoomState.BIDDING) hand else emptyList(),
            biddingHistory = bidding?.history?.map { ServerMessage.BidUpdate(it.playerIndex.value, it.bid?.name ?: "PASS", it.round) } ?: emptyList(),
            validBids = if (state == RoomState.BIDDING && active) listOf("PASS") + bidding!!.legalBids(index).map { it.name } else emptyList(),
            validCards = if (state == RoomState.PLAYING && active) g!!.player.first { it.playerIndex == index }.cards
                .filter { isValidMove(g, it, g.activePlayer) }.map { it.toDto() } else emptyList(),
            gameOver = result, lastTrick = lastTrick, turnDeadline = deadline,
            aiAvailable = network() != null,
            dealerIndex = dealer?.value,
            forehandIndex = dealer?.nextClockwise()?.value,
            activeBidderIndex = if (state == RoomState.BIDDING) activeIndex()?.value else null,
            auctionRound = bidding?.round ?: 1,
            contract = currentContract()?.toDto(),
            legalCounters = listOfNotNull(counterFor(index)?.name),
            matchScores = matchScores.toMap()
        )
    }

    private suspend fun broadcast() {
        // Sending is bounded, so one stalled client cannot hold a room indefinitely.
        for ((index, seat) in seats.toMap()) seat.session?.let { send(it, snapshot(index)) }
    }

    suspend fun expire(now: Long = System.currentTimeMillis()): Boolean = mutex.withLock {
        if (closed) return@withLock true
        if (now - lastActivity < timing.idleMillis) return@withLock false
        closed = true
        cancelTimer()
        for (seat in seats.values) seat.session?.let {
            send(it, ServerMessage.Error("Der Raum wurde wegen Inaktivität geschlossen.", "room_expired"))
            withTimeoutOrNull(1000) { it.close(CloseReason(CloseReason.Codes.NORMAL, "Raum abgelaufen")) }
        }
        job.cancel()
        true
    }

    fun close() { job.cancel() }
}

internal suspend fun send(session: WebSocketSession, message: ServerMessage) {
    try {
        withTimeout(2000) { session.send(json.encodeToString(ServerMessage.serializer(), message)) }
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
        // A slow socket timed out; its close handler will release the seat.
        session.cancel()
    } catch (_: Exception) {
        session.cancel()
    }
}

internal suspend fun reject(session: WebSocketSession, message: String, code: String = "invalid_action"): Boolean {
    send(session, ServerMessage.Error(message, code))
    return false
}

fun validPlayerName(raw: String): String? = raw.trim().takeIf {
    it.length in 1..20 && it.none { c -> c.isISOControl() || c in listOf('\u202a', '\u202b', '\u202d', '\u202e', '\u2066', '\u2067', '\u2068', '\u2069') }
}

fun Card.toDto() = CardDto(color.name, value.name)
fun parseCard(color: String, value: String): Card? = runCatching { Card(Color.valueOf(color), Value.valueOf(value)) }.getOrNull()

private fun GameContract.toDto() = ContractDto(
    bid?.name ?: "PFLICHT_MUCK", commonName, gameType.name, declarer?.value, declaringTeam?.name, targetTeam?.name,
    bid?.requirement?.name ?: "PFLICHT", basePoints, multiplier, basePoints * multiplier,
    counters.map { CounterDto(it.playerIndex.value, it.counter.name) }
)

private fun trickExplanation(board: List<BoardCardDto>, winner: PlayerIndex, type: GameType): String {
    val card = board.first { it.playerIndex == winner.value }.card.let { parseCard(it.color, it.value)!! }
    return if (isCardTrumpf(card, type)) "${card.consolePrint()} gewinnt als höchster Trumpf."
    else "${card.consolePrint()} gewinnt als höchste Karte der angespielten Farbe."
}

class RoomManager(
    private val scope: CoroutineScope,
    private val timing: RoomTiming = RoomTiming(),
    private val maxRooms: Int = 1000,
    private val biddingAgent: RLBiddingAgent? = null
) {
    private val rooms = ConcurrentHashMap<String, GameRoom>()
    private val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    @Synchronized
    fun createRoom(networks: Map<GameType, NeuralNetwork?>): GameRoom? {
        if (rooms.size >= maxRooms) return null
        while (true) {
            val code = (1..4).map { chars.random() }.joinToString("")
            val room = GameRoom(code, networks, scope, timing, biddingAgent)
            if (rooms.putIfAbsent(code, room) == null) return room
            room.close()
        }
    }

    fun getRoom(code: String): GameRoom? = rooms[code.uppercase()]
    suspend fun cleanup(now: Long = System.currentTimeMillis()) {
        for ((code, room) in rooms) if (room.expire(now)) rooms.remove(code, room)
    }
    fun close() { rooms.values.forEach { it.close() }; rooms.clear() }
}
