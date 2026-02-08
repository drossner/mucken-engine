package io.github.rossner.mucken.engine.agent.rl

import io.github.rossner.mucken.engine.model.GameType
import io.github.rossner.mucken.engine.visualization.agent.rl.NetworkVisualizer
import java.io.File

/**
 * Main training script.
 *
 * Usage: run with game type as argument, e.g. "MUCK" or "WENZ".
 * Defaults to MUCK if no argument is given.
 *
 * 1. Measures baseline: random vs random (should be ~50%)
 * 2. Trains with mixed self-play + vs-random, in parallel batches
 * 3. Evaluates trained network vs random at checkpoints
 */
fun main(args: Array<String>) {
    val gameType = if (args.isNotEmpty()) {
        GameType.valueOf(args[0].uppercase())
    } else {
        GameType.MUCK
    }

    val typeName = gameType.name.lowercase()
    val checkpointDir = "checkpoints/$typeName"
    val finalModelPath = "models/rl_${typeName}_model.bin"

    File(checkpointDir).mkdirs()
    File("models").mkdirs()

    println("=== Training game type: ${gameType.commonName} ===")
    println("Checkpoints: $checkpointDir")
    println("Final model: $finalModelPath")
    println()

    val network = NeuralNetwork()
    val trainer = Trainer(network, gameType = gameType, learningRate = 0.001, weightDecay = 0.0001, diagnosticsEnabled = true)

    // Baseline: untrained network vs random
    println("=== Baseline (untrained vs random) ===")
    val baseline = trainer.evaluateVsRandom(1000)
    println("Untrained RL win rate: ${String.format("%.1f", baseline * 100)}%")
    println()

    // Training
    val totalGames = 5_000_000
    val checkpoints = 1000
    val gamesPerCheckpoint = totalGames / checkpoints

    val workers = 16
    val gamesPerPatch = 512
    val randomRatio = 0.3

    println("=== Training ($workers workers, $gamesPerPatch games/batch, ${(1-randomRatio)*100}% self-play, ${randomRatio*100}% vs random) ===")

    for (checkpoint in 1..checkpoints) {
        trainer.train(
            numGames = gamesPerCheckpoint,
            numWorkers = workers,
            gamesPerBatch = gamesPerPatch,
            vsRandomRatio = randomRatio,
            logEvery = gamesPerCheckpoint
        )

        val winRate = trainer.evaluateVsRandom(1000)
        println("  -> Eval vs random: ${String.format("%.1f", winRate * 100)}% win rate")
        println(trainer.lastDiagnostics)
        println()
        NetworkVisualizer.saveToFile(network)
        network.save("$checkpointDir/model_checkpoint_$checkpoint.bin")
    }

    // Final evaluation
    println("=== Final Evaluation (5000 games vs random) ===")
    val finalWinRate = trainer.evaluateVsRandom(5000)
    println("Final RL win rate: ${String.format("%.1f", finalWinRate * 100)}%")
    println()

    if (finalWinRate > 0.55) {
        println("SUCCESS: RL agent outperforms random!")
    } else {
        println("Agent has not clearly outperformed random yet. May need more training or tuning.")
    }

    network.save(finalModelPath)
    println("Model saved to $finalModelPath")
}
