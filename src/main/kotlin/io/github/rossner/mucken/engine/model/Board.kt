package io.github.rossner.mucken.engine.model

data class Board(
    val cards: MutableList<Pair<Card, Player>>
)
