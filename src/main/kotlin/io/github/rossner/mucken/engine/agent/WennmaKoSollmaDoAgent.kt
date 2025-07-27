package io.github.rossner.mucken.engine.agent

import io.github.rossner.mucken.engine.model.*
import io.github.rossner.mucken.engine.util.isCardTrumpf

class WennmaKoSollmaDoAgent(player: Player, game: Game) : BaseAgent(player, game) {

    private val worthItThreshold = 16 // best guess
    private val gameTypeTrumpfThresholdMap = mapOf(
        GameType.MUCK to Value.UNTER.trumpfStrength * 10 + Color.EICHEL.stength,
        GameType.PFLICHT_MUCK to Value.OBER.trumpfStrength * 10 + Color.SCHELLEN.stength,
        GameType.WENZ to Value.UNTER.trumpfStrength * 10 + Color.GRUEN.stength,
        GameType.GEIER to Value.OBER.trumpfStrength * 10 + Color.GRUEN.stength,
    )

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
                val highestCard = game.board.cards.maxBy { it.first.value.trumpfStrength }
                if(trumpfs.isNotEmpty()) {
                    val trumpfStrength = trumpfs.first().let { it.value.trumpfStrength * 10 + it.color.stength }
                    if(
                        highestCard.second.teamIndex != player.teamIndex &&
                        trumpfs.first().value.trumpfStrength > highestCard.first.value.trumpfStrength &&
                        trumpfStrength >= gameTypeTrumpfThresholdMap[game.gameType]!!) {
                        StateTransfer.CardTransfer(player.playerIndex, listOf(trumpfs.first()), TransferType.INPUT)
                    } else {
                        StateTransfer.CardTransfer(player.playerIndex, listOf(trumpfs.last()), TransferType.INPUT)
                    }
                } else {
                    randomCard
                }
            } else {
                val colors = player.cards.filter { it.color == color }.sortedByDescending { it.value.stength }
                val highestCard = game.board.cards.maxBy { it.first.value.stength }
                if(colors.isNotEmpty()) {
                    if(highestCard.second.teamIndex != player.teamIndex && colors.first().value.stength > highestCard.first.value.stength) {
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