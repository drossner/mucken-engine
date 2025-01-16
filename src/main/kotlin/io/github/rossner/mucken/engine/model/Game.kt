package io.github.rossner.mucken.engine.model

data class Game(
    val player: Set<Player>,
    val board: Board,
    val scoreStacks: Map<TeamIndex, ScoreStack>,
    val state: State,
    val gameType: GameType,
    val gameTypeCalls: List<Pair<Player, GameType>>,
    val activePlayer: Player
) {
    fun stateStransition(state: State) = this.copy(state = state)
}
