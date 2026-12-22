package io.github.rossner.mucken.engine.functions

import io.github.rossner.mucken.engine.model.*

data class ContractResult(
    val winningTeam: TeamIndex?,
    val points: Int,
    val basePoints: Int,
    val schneiderBonus: Int,
    val schwarzBonus: Int,
    val multiplier: Int,
    val declarationSucceeded: Boolean?,
    val explanation: String
)

/** Optional contract layer. Existing training games can still set gameType directly. */
fun startContractPlay(game: Game, bidding: Bidding) {
    require(game.state == State.GAME_CALL && bidding.completed)
    require(game.playHistory.values.all { it.isEmpty() })
    val contract = requireNotNull(bidding.contract)
    game.contract = contract
    game.gameType = contract.gameType
    game.activePlayer = game.player.first { it.playerIndex == bidding.forehand }
    game.state = State.RUNNING
}

fun legalCounter(game: Game, player: PlayerIndex): Counter? {
    if (game.state != State.RUNNING) return null
    val hand = game.player.firstOrNull { it.playerIndex == player } ?: return null
    return game.contract?.legalCounter(player, hand.cards.size != 6 || game.playHistory.getValue(player).isNotEmpty())
}

fun announceCounter(game: Game, player: PlayerIndex, counter: Counter) {
    require(counter == legalCounter(game, player)) { "Counter is not allowed, or the player has already played" }
    game.contract = requireNotNull(game.contract).counter(player)
}

fun settleContract(game: Game): ContractResult {
    require(game.state == State.COUNTING)
    require(game.scoreStacks.values.all { it.cards.size % 4 == 0 })
    return settleContract(requireNotNull(game.contract), game.calculateScore(), game.calculateTricks())
}

/** No server or UI dependencies; suitable for simulations and contract-aware training. */
fun settleContract(contract: GameContract, scores: Map<TeamIndex, Int>, tricks: Map<TeamIndex, Int>): ContractResult {
    require(scores.keys == TeamIndex.entries.toSet() && tricks.keys == scores.keys)
    require(scores.values.all { it in 0..120 } && scores.values.sum() == 120)
    require(tricks.values.all { it in 0..6 } && tricks.values.sum() == 6)
    require(TeamIndex.entries.all { tricks.getValue(it) != 0 || scores.getValue(it) == 0 })

    val bid = contract.bid
    val caller = contract.declaringTeam
    val success = when (bid?.requirement) {
        WinningRequirement.SCHNEIDER -> scores.getValue(caller!!.opponent()) <= 30
        WinningRequirement.SCHWARZ -> tricks.getValue(caller!!.opponent()) == 0
        WinningRequirement.NORMAL -> scores.getValue(contract.targetTeam!!) > 60
        null -> null
    }
    val winner = if (bid == null) {
        when {
            scores.getValue(TeamIndex.M) > 60 -> TeamIndex.M
            scores.getValue(TeamIndex.D) > 60 -> TeamIndex.D
            else -> null
        }
    } else {
        val obligated = contract.targetTeam!!
        if (success == true) obligated else obligated.opponent()
    }
    val loser = winner?.opponent()
    val schneider = if (bid != null && bid.requirement == WinningRequirement.NORMAL && scores.getValue(loser!!) <= 30) 1 else 0
    val schwarz = if (bid != null && bid.requirement != WinningRequirement.SCHWARZ && tricks.getValue(loser!!) == 0) 1 else 0
    val points = if (winner == null) 0 else (contract.basePoints + schneider + schwarz) * contract.multiplier
    val explanation = when {
        winner == null -> "Pflichtmuck endet 60:60. Keine Matchpunkte."
        bid == null -> "Team $winner gewinnt den Pflichtmuck. Fester Wert: 1 Matchpunkt."
        bid.requirement == WinningRequirement.SCHNEIDER -> "Team $caller musste die Gegner bei höchstens 30 Punkten halten. Ansage ${if (success == true) "erfüllt" else "verloren"}; dieses Ziel bleibt auch nach Kontra/Re bestehen."
        bid.requirement == WinningRequirement.SCHWARZ -> "Team $caller musste alle sechs Stiche gewinnen. Ansage ${if (success == true) "erfüllt" else "verloren"}; auch ein Null-Punkte-Stich der Gegner zählt."
        else -> "Team ${contract.targetTeam} musste mehr als 60 Punkte erzielen${if (contract.counters.isNotEmpty()) " (${contract.counters.last().counter})" else ""}. ${if (success == true) "Ziel erreicht." else "Ziel verfehlt; auch 60:60 verliert das verpflichtete Team."}"
    }
    return ContractResult(winner, points, contract.basePoints, schneider, schwarz, contract.multiplier,
        if (bid == null) null else if (bid.requirement == WinningRequirement.NORMAL) winner == caller else success, explanation)
}
