package io.github.rossner.mucken.engine

import io.github.rossner.mucken.engine.functions.initGame
import io.github.rossner.mucken.engine.functions.step
import io.github.rossner.mucken.engine.model.StateTransfer

fun main() {
    val game = initGame()

    var stepData = step(game, StateTransfer.InitTransfer) //this creates output for players

    println(stepData)
}