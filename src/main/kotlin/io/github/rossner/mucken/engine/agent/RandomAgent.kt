package io.github.rossner.mucken.engine.agent

import io.github.rossner.mucken.engine.model.Game
import io.github.rossner.mucken.engine.model.Player
import io.github.rossner.mucken.engine.model.StateTransfer
import io.github.rossner.mucken.engine.model.TransferType

class RandomAgent(player: Player, game: Game) : BaseAgent(player, game) {

    override fun doMove(): StateTransfer.CardTransfer {
        return StateTransfer.CardTransfer(
            player.playerIndex,
            listOf(player.cards.random()), // this is our actually playing strategy :)
            TransferType.INPUT
        )
    }
}