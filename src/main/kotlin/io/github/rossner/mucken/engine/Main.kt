package io.github.rossner.mucken.engine

import io.github.rossner.mucken.engine.agent.RandomAgent
import io.github.rossner.mucken.engine.agent.WennmaKoSollmaDoAgent
import io.github.rossner.mucken.engine.exceptions.InvalidStateTransfer
import io.github.rossner.mucken.engine.functions.initGame
import io.github.rossner.mucken.engine.functions.step
import io.github.rossner.mucken.engine.model.*
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.*

fun main() {
    //val totalGames = 10_000_000
    val totalGames = 1_000_000

    val victoryCounter = ConcurrentHashMap<TeamIndex, Int>().apply {
        put(TeamIndex.M, 0)
        put(TeamIndex.D, 0)
    }

    val handRatingPositive = ConcurrentHashMap<List<Card>, Int>()
    val handRatingNegative = ConcurrentHashMap<List<Card>, Int>()

    suspend fun simulateGames() = coroutineScope {

        val numThreads = Runtime.getRuntime().availableProcessors() // Use available cores
        val gamesPerThread = totalGames / numThreads

        // Launch multiple coroutines
        val jobs = List(numThreads) {
            launch(Dispatchers.Default) {
                for (i in 1..gamesPerThread) {
                    var game = initGame()
                    val hands = mapOf(*game.player.map { it.playerIndex to it.normalizedHand() }.toTypedArray())
                    game = runGame(game)
                    if (game.calculateScore()[TeamIndex.M]!! > 60) {
                        victoryCounter.merge(TeamIndex.M, 1, Int::plus)
                        handRatingPositive.merge(hands[PlayerIndex.A]!!, 1, Int::plus)
                        handRatingPositive.merge(hands[PlayerIndex.C]!!, 1, Int::plus)
                        //negative
                        handRatingNegative.merge(hands[PlayerIndex.B]!!, 1, Int::plus)
                        handRatingNegative.merge(hands[PlayerIndex.D]!!, 1, Int::plus)
                    } else {
                        victoryCounter.merge(TeamIndex.D, 1, Int::plus)
                        handRatingPositive.merge(hands[PlayerIndex.B]!!, 1, Int::plus)
                        handRatingPositive.merge(hands[PlayerIndex.D]!!, 1, Int::plus)
                        //negative
                        handRatingNegative.merge(hands[PlayerIndex.A]!!, 1, Int::plus)
                        handRatingNegative.merge(hands[PlayerIndex.C]!!, 1, Int::plus)

                    }
                }
            }
        }

        // Wait for all coroutines to complete
        jobs.forEach { it.join() }
    }

    runBlocking { simulateGames() }

    val winRatios: Map<List<Card>, Double> = (handRatingPositive.keys + handRatingNegative.keys)
        .associateWith { key ->
            val wins = handRatingPositive[key] ?: 0
            val losses = handRatingNegative[key] ?: 0
            if (wins + losses > 0) wins.toDouble() / (wins + losses) else 0.0
        }

    println("############ Counter ###########")
    println("Wins per Team")
    println(victoryCounter)
    // Erkenntnis: Bei zufälliger Spielweise (Muck) gewinnt das Team D (spielt nicht die Eröffnung) mit ca. 52.1%
    // Erkenntnis: Spielt Team M mit dem WennmaKoSollmaDoAgent gegen den Zufall, sinkt die Quote von Team D auf ca. 50.2%
    // Note, there are 134_596 unique hands
    println("Best 5 Hands")
    winRatios.entries.sortedByDescending { it.value }.subList(0, 5).forEach { println("${it.key}: ${it.value}") }
    println("Worst 5 Hands")
    winRatios.entries.sortedBy { it.value }.subList(0, 5).forEach { println("${it.key}: ${it.value}") }



}

fun runGame(game: Game): Game {
    var stepData = step(game, StateTransfer.InitTransfer) //this creates output for players

    // dummy init to mucken
    game.gameType = GameType.MUCK
    game.state = State.RUNNING

    // create agents
    val agents = mapOf(
        PlayerIndex.A to WennmaKoSollmaDoAgent(game.player.find { it.playerIndex == PlayerIndex.A }!!, game),
        PlayerIndex.B to RandomAgent(game.player.find { it.playerIndex == PlayerIndex.B }!!, game),
        PlayerIndex.C to WennmaKoSollmaDoAgent(game.player.find { it.playerIndex == PlayerIndex.C }!!, game),
        PlayerIndex.D to RandomAgent(game.player.find { it.playerIndex == PlayerIndex.D }!!, game),
    )

    // fake it 'til we make it
    while(game.state == State.RUNNING) {
        var tryIt = true
        while(tryIt) {
            try {
                step(
                    game,
                    agents[game.activePlayer.playerIndex]!!.doMove()
                )
            } catch (e: InvalidStateTransfer) {
                continue
            }
            tryIt = false
        }
    }

    return game
}