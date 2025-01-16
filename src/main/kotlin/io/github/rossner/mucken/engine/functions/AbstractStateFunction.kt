package io.github.rossner.mucken.engine.functions

import io.github.rossner.mucken.engine.model.Game
import io.github.rossner.mucken.engine.model.StateTransfer

interface AbstractStateFunction {

    fun step(game: Game, stateTransfer: StateTransfer): Pair<Game, List<StateTransfer>>

}