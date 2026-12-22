package io.github.rossner.mucken.engine.functions

import io.github.rossner.mucken.engine.model.*
import kotlin.random.Random


fun initGame(randStart: Boolean = false): Game =
    initGame(startPlayer = if (randStart) PlayerIndex.entries.random() else PlayerIndex.A)

/** Explicit first player for room games; shuffling is independent of seat order. */
fun initGame(startPlayer: PlayerIndex): Game = initGame(startPlayer, Random)

/** Seedable dealing for reproducible simulations; existing entry points are unchanged. */
fun initGame(startPlayer: PlayerIndex, random: Random): Game {
    // create all cards first

    val deck = mutableListOf<Card>()
    Color.entries.forEach { color ->
        Value.entries.forEach { value ->
            deck.add(Card(color, value))
        }
    }
    deck.shuffle(random) //inline shuffle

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
        players.find { player -> player.playerIndex == startPlayer }!!
    )
}
