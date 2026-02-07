package io.github.rossner.mucken.engine.agent.rl

import io.github.rossner.mucken.engine.model.*

/**
 * What an agent can see during a game - no opponent hand information.
 *
 * In real Mucken, you can see:
 * - Your own cards
 * - Cards played on the board (and who played them)
 * - Cards that have been won by each team (in score stacks)
 * - The game type being played
 * - Which player you are
 */
data class Observation(
    val myHand: List<Card>,
    val board: List<Pair<Card, PlayerIndex>>,
    val myScoreStack: List<Card>,
    val opponentScoreStack: List<Card>,
    val gameType: GameType,
    val myPlayerIndex: PlayerIndex
) {
    /** Which team am I on? */
    val myTeam: TeamIndex
        get() = if (myPlayerIndex.value % 2 == 0) TeamIndex.M else TeamIndex.D

    companion object {
        /**
         * Create an Observation from the game state for a specific player.
         * This is the ONLY way an agent should "see" the game.
         */
        fun fromGame(game: Game, player: Player): Observation {
            val myTeam = player.teamIndex
            val opponentTeam = if (myTeam == TeamIndex.M) TeamIndex.D else TeamIndex.M

            return Observation(
                myHand = player.cards.toList(),  // defensive copy
                board = game.board.cards.map { it.first to it.second.playerIndex },
                myScoreStack = game.scoreStacks[myTeam]?.cards?.toList() ?: emptyList(),
                opponentScoreStack = game.scoreStacks[opponentTeam]?.cards?.toList() ?: emptyList(),
                gameType = game.gameType,
                myPlayerIndex = player.playerIndex
            )
        }
    }

    /** Human-readable representation for debugging */
    fun prettyPrint(): String {
        val sb = StringBuilder()
        sb.appendLine("=== Observation for Player $myPlayerIndex (Team $myTeam) ===")
        sb.appendLine("My hand: ${myHand.joinToString { "${it.color.commonName} ${it.value.commonName}" }}")
        sb.appendLine("Board (${board.size} cards): ${board.joinToString { "(${it.first.color.commonName} ${it.first.value.commonName} by ${it.second})" }}")
        sb.appendLine("My team's score stack: ${myScoreStack.size} cards, ${myScoreStack.sumOf { it.value.points }} points")
        sb.appendLine("Opponent's score stack: ${opponentScoreStack.size} cards, ${opponentScoreStack.sumOf { it.value.points }} points")
        sb.appendLine("Game type: $gameType")
        return sb.toString()
    }
}
