package io.github.rossner.mucken.engine.functions

import io.github.rossner.mucken.engine.model.*


fun initGame(): Game {
    // create all cards first

    val deck = mutableListOf<Card>()
    Color.entries.forEach { color ->
        Value.entries.forEach { value ->
            deck.add(Card(color, value))
        }
    }
    deck.shuffle() //inline shuffle

    val players = mutableSetOf<Player>()
    val cardsPerPlayer = deck.size / PlayerIndex.entries.size
    PlayerIndex.entries.forEach { playerIndex ->
        players.add(Player(playerIndex, deck.slice(playerIndex.value * cardsPerPlayer  until playerIndex.value * cardsPerPlayer + cardsPerPlayer).toMutableList()))
    }

    return Game(
        players,
        Board(mutableListOf()),
        mapOf(
            TeamIndex.M to ScoreStack(TeamIndex.M, mutableListOf()),
            TeamIndex.D to ScoreStack(TeamIndex.D, mutableListOf()),
        ),
        State.INIT,
        GameType.OFFEN,
        mutableListOf(),
        players.find { player -> player.playerIndex == PlayerIndex.A }!!
    )
}