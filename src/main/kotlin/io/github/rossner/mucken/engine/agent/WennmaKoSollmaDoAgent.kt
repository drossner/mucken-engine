package io.github.rossner.mucken.engine.agent

import io.github.rossner.mucken.engine.model.Game
import io.github.rossner.mucken.engine.model.Player
import io.github.rossner.mucken.engine.model.StateTransfer
import io.github.rossner.mucken.engine.model.TransferType
import io.github.rossner.mucken.engine.util.isCardTrumpf

class WennmaKoSollmaDoAgent(player: Player, game: Game) : BaseAgent(player, game) {

    val worthItThreshold = 12 // best guess

    override fun doMove(): StateTransfer.CardTransfer {
        val boardValue = game.board.cards.sumOf { it.first.value.points }
        val randomCard = StateTransfer.CardTransfer(
            player.playerIndex,
            listOf(player.cards.random()),
            TransferType.INPUT
        )
        return if(game.board.cards.isEmpty() || boardValue < worthItThreshold) randomCard
        else {
            // Trumpf-Play: Higher Trumpf
            // Color-Play: Higher Color or Highest Trumpf if possible
            // else: Random

            val trumpfPlay = isCardTrumpf(game.board.cards.first().first, game.gameType)
            val color = game.board.cards.first().first.color

            val trumpfs = player.cards.filter { isCardTrumpf(it, game.gameType) }.sortedByDescending { it.value.trumpfStrength }

            if(trumpfPlay){
                if(trumpfs.isNotEmpty() && trumpfs.first().value.trumpfStrength > game.board.cards.maxBy { it.first.value.trumpfStrength }.first.value.trumpfStrength) {
                    StateTransfer.CardTransfer(player.playerIndex, listOf(trumpfs.first()), TransferType.INPUT)
                } else {
                    randomCard
                }
            } else {
                val colors = player.cards.filter { it.color == color }.sortedByDescending { it.value.stength }
                if(colors.isNotEmpty()) {
                    if(colors.first().value.stength > game.board.cards.maxBy { it.first.value.stength }.first.value.stength) {
                        StateTransfer.CardTransfer(player.playerIndex, listOf(colors.first()), TransferType.INPUT)
                    } else {
                        StateTransfer.CardTransfer(player.playerIndex, listOf(colors.last()), TransferType.INPUT)
                    }
                } else if(trumpfs.isNotEmpty()) {
                    StateTransfer.CardTransfer(player.playerIndex, listOf(trumpfs.first()), TransferType.INPUT)
                } else {
                    randomCard
                }

            }
        }
    }
}