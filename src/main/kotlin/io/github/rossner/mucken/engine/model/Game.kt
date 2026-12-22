package io.github.rossner.mucken.engine.model

data class Game(
    val player: Set<Player>,
    val board: Board,
    val scoreStacks: Map<TeamIndex, ScoreStack>,
    var state: State,
    var gameType: GameType,
    val gameTypeCalls: List<Pair<Player, GameType>>,
    var activePlayer: Player,
    /** Null for legacy card-play-only simulations; optional for trained agents. */
    var contract: GameContract? = null
) {
    /** Per-player play history: which cards each player has played across all rounds */
    val playHistory: MutableMap<PlayerIndex, MutableList<Card>> = mutableMapOf(
        PlayerIndex.A to mutableListOf(),
        PlayerIndex.B to mutableListOf(),
        PlayerIndex.C to mutableListOf(),
        PlayerIndex.D to mutableListOf()
    )

    fun calculateScore(): Map<TeamIndex, Int> {
        val rc = mutableMapOf<TeamIndex, Int>()
        scoreStacks.forEach { (index, value) ->
            rc[index] = value.cards.sumOf { it.value.points }
        }
        return rc
    }

    fun calculateTricks(): Map<TeamIndex, Int> = scoreStacks.mapValues { it.value.cards.size / player.size }

    fun consolePrint(): String {
        val sb = StringBuilder()
        sb.append("====================== GAME PRINT =========================")
        sb.append(System.lineSeparator())
        sb.append(player.joinToString(separator = System.lineSeparator()) { it.consolePrint() })
        sb.append(System.lineSeparator())
        sb.append(System.lineSeparator())
        sb.append("##### Board")
        sb.append(System.lineSeparator())
        sb.append("Next Player: ${activePlayer.playerIndex}")
        sb.append(System.lineSeparator())
        sb.append(board.cards.joinToString { it.first.consolePrint() })
        sb.append(System.lineSeparator())
        sb.append("======================")
        return sb.toString()
    }

}
