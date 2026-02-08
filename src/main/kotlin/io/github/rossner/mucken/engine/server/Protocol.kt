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
    @SerialName("play_card")
    data class PlayCard(val color: String, val value: String) : ClientMessage()

    @Serializable
    @SerialName("switch_seat")
    data class SwitchSeat(val targetIndex: Int) : ClientMessage()

    @Serializable
    @SerialName("declare_bid")
    data class DeclareBid(val gameType: String) : ClientMessage()  // "MUCK" or "WENZ"
}

// ── Server → Client messages ──────────────────────────────────────────

@Serializable
sealed class ServerMessage {
    @Serializable
    @SerialName("room_created")
    data class RoomCreated(val roomCode: String, val playerIndex: Int) : ServerMessage()

    @Serializable
    @SerialName("room_joined")
    data class RoomJoined(val roomCode: String, val playerIndex: Int) : ServerMessage()

    @Serializable
    @SerialName("lobby_update")
    data class LobbyUpdate(
        val players: List<PlayerInfo>,
        val hostIndex: Int
    ) : ServerMessage()

    @Serializable
    @SerialName("bidding_started")
    data class BiddingStarted(val hand: List<CardDto>) : ServerMessage()

    @Serializable
    @SerialName("bid_request")
    data class BidRequest(val validBids: List<String>) : ServerMessage()

    @Serializable
    @SerialName("bid_update")
    data class BidUpdate(val playerIndex: Int, val declaredType: String) : ServerMessage()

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
        val scores: Map<String, Int>
    ) : ServerMessage()

    @Serializable
    @SerialName("game_over")
    data class GameOver(
        val scores: Map<String, Int>,
        val winningTeam: String,
        val players: List<GamePlayerInfo>,
        val gamePoints: Int,
        val matchScores: Map<String, Int>,
        val matchWinner: String?
    ) : ServerMessage()

    @Serializable
    @SerialName("error")
    data class Error(val message: String) : ServerMessage()
}

// ── DTOs ──────────────────────────────────────────────────────────────

@Serializable
data class CardDto(val color: String, val value: String)

@Serializable
data class BoardCardDto(val card: CardDto, val playerIndex: Int, val playerName: String)

@Serializable
data class PlayerInfo(val index: Int, val name: String, val isHost: Boolean)

@Serializable
data class GamePlayerInfo(
    val index: Int,
    val name: String,
    val isAI: Boolean,
    val team: String,
    val cardsRemaining: Int
)
