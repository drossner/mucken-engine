package io.github.rossner.mucken.engine.server

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val json = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
}

// ── Client → Server messages ──────────────────────────────────────────

@Serializable
sealed class ClientMessage {
    @Serializable
    @SerialName("create_room")
    data class CreateRoom(val playerName: String) : ClientMessage()

    @Serializable
    @SerialName("join_room")
    data class JoinRoom(val roomCode: String, val playerName: String) : ClientMessage()

    @Serializable
    @SerialName("start_game")
    data object StartGame : ClientMessage()

    @Serializable
    @SerialName("set_seat_ai")
    data class SetSeatAI(val seatIndex: Int, val useSmartAI: Boolean) : ClientMessage()

    @Serializable
    @SerialName("set_hints_allowed")
    data class SetHintsAllowed(val allowed: Boolean) : ClientMessage()

    @Serializable
    @SerialName("request_hint")
    data object RequestHint : ClientMessage()

    @Serializable
    @SerialName("play_card")
    data class PlayCard(val color: String, val value: String) : ClientMessage()

    @Serializable
    @SerialName("switch_seat")
    data class SwitchSeat(val targetIndex: Int) : ClientMessage()

    @Serializable
    @SerialName("declare_bid")
    data class DeclareBid(val gameType: String) : ClientMessage()  // "PASS" or a Bid enum name

    @Serializable
    @SerialName("counter")
    data class Counter(val counter: String) : ClientMessage()

    @Serializable
    @SerialName("rejoin_room")
    data class RejoinRoom(val roomCode: String, val reconnectToken: String) : ClientMessage()

    @Serializable
    @SerialName("leave_room")
    data object LeaveRoom : ClientMessage()

    @Serializable
    @SerialName("set_room_settings")
    data class SetRoomSettings(val turnSeconds: Int, val pace: String) : ClientMessage()
}

// ── Server → Client messages ──────────────────────────────────────────

@Serializable
sealed class ServerMessage {
    @Serializable
    @SerialName("room_created")
    data class RoomCreated(val roomCode: String, val playerIndex: Int, val reconnectToken: String) : ServerMessage()

    @Serializable
    @SerialName("room_joined")
    data class RoomJoined(val roomCode: String, val playerIndex: Int, val reconnectToken: String) : ServerMessage()

    @Serializable
    @SerialName("lobby_update")
    data class LobbyUpdate(
        val players: List<PlayerInfo>,
        val hostIndex: Int,
        val seatAI: Map<String, Boolean>,
        val hintsAllowed: Boolean,
        val turnSeconds: Int = 0,
        val pace: String = "normal"
    ) : ServerMessage()

    @Serializable
    @SerialName("bidding_started")
    data class BiddingStarted(val hand: List<CardDto>) : ServerMessage()

    @Serializable
    @SerialName("bid_request")
    data class BidRequest(val validBids: List<String>) : ServerMessage()

    @Serializable
    @SerialName("bid_update")
    data class BidUpdate(val playerIndex: Int, val declaredType: String, val round: Int = 1) : ServerMessage()

    @Serializable
    @SerialName("game_started")
    data object GameStarted : ServerMessage()

    @Serializable
    @SerialName("game_state")
    data class GameState(
        val hand: List<CardDto>,
        val board: List<BoardCardDto>,
        val scores: Map<String, Int>,
        val activePlayerIndex: Int,
        val round: Int,
        val players: List<GamePlayerInfo>,
        val matchScores: Map<String, Int>,
        val gameType: String
    ) : ServerMessage()

    @Serializable
    @SerialName("your_turn")
    data class YourTurn(val validCards: List<CardDto>) : ServerMessage()

    @Serializable
    @SerialName("card_played")
    data class CardPlayed(
        val playerIndex: Int,
        val playerName: String,
        val card: CardDto
    ) : ServerMessage()

    @Serializable
    @SerialName("trick_won")
    data class TrickWon(
        val winnerIndex: Int,
        val winnerName: String,
        val cards: List<CardDto>,
        val scores: Map<String, Int>,
        val explanation: String = ""
    ) : ServerMessage()

    @Serializable
    @SerialName("game_over")
    data class GameOver(
        val scores: Map<String, Int>,
        val winningTeam: String,
        val players: List<GamePlayerInfo>,
        val gamePoints: Int,
        val matchScores: Map<String, Int>,
        val matchWinner: String?,
        val contract: ContractDto? = null,
        val scoring: ScoringDto? = null
    ) : ServerMessage()

    @Serializable
    @SerialName("room_rejoined")
    data class RoomRejoined(val roomCode: String, val playerIndex: Int, val reconnectToken: String) : ServerMessage()

    @Serializable
    @SerialName("hint_response")
    data class HintResponse(val card: CardDto, val explanation: String) : ServerMessage()

    /** Authoritative, per-player state. Never contains another player's hand or token. */
    @Serializable
    @SerialName("snapshot")
    data class Snapshot(
        val phase: String,
        val playerIndex: Int,
        val lobby: LobbyUpdate,
        val gameState: GameState? = null,
        val biddingHand: List<CardDto> = emptyList(),
        val biddingHistory: List<BidUpdate> = emptyList(),
        val validBids: List<String> = emptyList(),
        val validCards: List<CardDto> = emptyList(),
        val gameOver: GameOver? = null,
        val lastTrick: TrickWon? = null,
        val turnDeadline: Long? = null,
        val aiAvailable: Boolean = false,
        val dealerIndex: Int? = null,
        val forehandIndex: Int? = null,
        val activeBidderIndex: Int? = null,
        val auctionRound: Int = 1,
        val contract: ContractDto? = null,
        val legalCounters: List<String> = emptyList(),
        val matchScores: Map<String, Int> = mapOf("M" to 0, "D" to 0)
    ) : ServerMessage()

    @Serializable
    @SerialName("error")
    data class Error(val message: String, val code: String = "invalid_action") : ServerMessage()
}

// ── DTOs ──────────────────────────────────────────────────────────────

@Serializable
data class CardDto(val color: String, val value: String)

@Serializable
data class CounterDto(val playerIndex: Int, val counter: String)

@Serializable
data class ContractDto(
    val bid: String,
    val label: String,
    val gameType: String,
    val declarerIndex: Int?,
    val declaringTeam: String?,
    val targetTeam: String?,
    val requirement: String,
    val basePoints: Int,
    val multiplier: Int,
    val minimumPoints: Int,
    val counters: List<CounterDto>
)

@Serializable
data class ScoringDto(
    val basePoints: Int,
    val schneiderBonus: Int,
    val schwarzBonus: Int,
    val multiplier: Int,
    val declarationSucceeded: Boolean?,
    val explanation: String
)

@Serializable
data class BoardCardDto(val card: CardDto, val playerIndex: Int, val playerName: String)

@Serializable
data class PlayerInfo(val index: Int, val name: String, val isHost: Boolean)

@Serializable
data class NetworkLayerDto(val rows: Int, val cols: Int, val weights: List<Double>, val biases: List<Double>)

@Serializable
data class NetworkDto(
    val type: String,
    val available: Boolean,
    val inputSize: Int = 0,
    val hidden1Size: Int = 0,
    val hidden2Size: Int = 0,
    val outputSize: Int = 0,
    val adamT: Int = 0,
    val paramCount: Int = 0,
    val layers: List<NetworkLayerDto> = emptyList()
)

@Serializable
data class GamePlayerInfo(
    val index: Int,
    val name: String,
    val isAI: Boolean,
    val team: String,
    val cardsRemaining: Int
)
