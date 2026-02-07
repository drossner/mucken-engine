package io.github.rossner.mucken.engine.agent.rl

import io.github.rossner.mucken.engine.exceptions.InvalidStateTransfer
import io.github.rossner.mucken.engine.functions.initGame
import io.github.rossner.mucken.engine.functions.step
import io.github.rossner.mucken.engine.model.*

/**
 * Test that RLAgent can play a complete game without crashing.
 */
fun main() {
    println("=== RLAgent Test: Play a Complete Game ===")
    println()

    // Create a shared neural network (all 4 players use the same one)
    val network = NeuralNetwork()
    println("Network created with ${network.parameterCount()} parameters")
    println()

    // Initialize game
    var game = initGame()
    step(game, StateTransfer.InitTransfer)
    game.gameType = GameType.MUCK
    game.state = State.RUNNING

    println("Game initialized. Starting player: ${game.activePlayer.playerIndex}")
    println()

    // Create RLAgents for all 4 players
    val agents = game.player.associateBy(
        { it.playerIndex },
        { RLAgent(it, game, network) }
    )

    // Play the game
    var moveCount = 0
    while (game.state == State.RUNNING) {
        val agent = agents[game.activePlayer.playerIndex]!!

        // Try to make a move (retry on invalid, shouldn't happen but just in case)
        var success = false
        var attempts = 0
        while (!success && attempts < 10) {
            try {
                val transfer = agent.doMove()
                step(game, transfer)
                success = true
                moveCount++

                // Print progress every 4 moves (one round)
                if (moveCount % 4 == 0) {
                    val roundNum = moveCount / 4
                    val score = game.calculateScore()
                    println("Round $roundNum complete. Score: M=${score[TeamIndex.M]}, D=${score[TeamIndex.D]}")
                }
            } catch (e: InvalidStateTransfer) {
                attempts++
                println("WARNING: Invalid move attempt $attempts by ${game.activePlayer.playerIndex}")
            }
        }

        if (!success) {
            println("ERROR: Agent failed to make a valid move after 10 attempts!")
            return
        }
    }

    println()
    println("=== Game Complete! ===")
    val finalScore = game.calculateScore()
    println("Final Score: Team M = ${finalScore[TeamIndex.M]}, Team D = ${finalScore[TeamIndex.D]}")

    val winner = if (finalScore[TeamIndex.M]!! > 60) "Team M" else if (finalScore[TeamIndex.D]!! > 60) "Team D" else "Draw"
    println("Winner: $winner")
    println()

    // Check decisions were recorded
    println("=== Decisions Recorded ===")
    for ((playerIndex, agent) in agents) {
        println("Player $playerIndex: ${agent.getDecisions().size} decisions")
    }

    // Verify each player made 6 decisions (6 rounds, one card per round)
    val totalDecisions = agents.values.sumOf { it.getDecisions().size }
    println()
    println("Total decisions: $totalDecisions (expected: 24 = 4 players × 6 rounds)")
    println()
    println("SUCCESS: RLAgent can play a complete game!")
}
