package io.github.rossner.mucken.engine

import io.github.rossner.mucken.engine.exceptions.InvalidStateTransfer
import io.github.rossner.mucken.engine.functions.initGame
import io.github.rossner.mucken.engine.functions.step
import io.github.rossner.mucken.engine.model.GameType
import io.github.rossner.mucken.engine.model.State
import io.github.rossner.mucken.engine.model.StateTransfer
import io.github.rossner.mucken.engine.model.TransferType

fun main() {
    val game = initGame()

    var stepData = step(game, StateTransfer.InitTransfer) //this creates output for players

    // dummy init to mucken
    game.gameType = GameType.MUCK
    game.state = State.RUNNING

    println(game.consolePrint())


    // fake it until we make it
    while(game.state == State.RUNNING) {
        var tryIt = true
        while(tryIt) {
            try {
                step(
                    game,
                    StateTransfer.CardTransfer(
                        game.activePlayer.playerIndex,
                        listOf(game.activePlayer.cards.random()),
                        TransferType.INPUT
                    )
                )
            } catch (e: InvalidStateTransfer) {
                continue
            }
            tryIt = false
        }

        println(game.consolePrint())
        println(game.calculateScore())
    }
}