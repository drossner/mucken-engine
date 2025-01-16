package io.github.rossner.mucken.engine.functions

import io.github.rossner.mucken.engine.exceptions.InvalidStateTransfer
import io.github.rossner.mucken.engine.model.*

fun step(game: Game, stateTransfer: StateTransfer): Pair<Game, List<StateTransfer>> {
    if(stateTransfer.transferType != TransferType.INPUT) throw InvalidStateTransfer()

    return when(stateTransfer) {
        is StateTransfer.InitTransfer -> {
            if(game.state != State.INIT) throw InvalidStateTransfer()
            val outputTransfers = game.player.map { StateTransfer.CardTransfer(it.playerIndex, it.cards, TransferType.OUTPUT) }.toList()
            val nGame = game.stateStransition(State.GAME_CALL)
            val promptTansfer = StateTransfer.PromptTransfer(nGame.activePlayer.playerIndex, nGame.state)
            Pair(nGame, outputTransfers + promptTansfer)
        }
        is StateTransfer.CardTransfer -> throw NotImplementedError()
        is StateTransfer.GameTypeTransfer -> throw NotImplementedError()
        else ->throw NotImplementedError()
    }


}


