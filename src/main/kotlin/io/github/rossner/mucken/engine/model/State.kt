package io.github.rossner.mucken.engine.model

enum class State {
    INIT, // Game needs to be initialized, cards shuffled and given to players etc. Next state is
    GAME_CALL, // What will be played?
    RUNNING, // Game is running
    COUNTING,
    FINISHED,
}