package io.github.rossner.mucken.engine.agent

import io.github.rossner.mucken.engine.model.Game
import io.github.rossner.mucken.engine.model.Player
import io.github.rossner.mucken.engine.model.StateTransfer

abstract class BaseAgent(
    val player: Player,
    val game: Game
) {

    abstract fun doMove(): StateTransfer.CardTransfer

}