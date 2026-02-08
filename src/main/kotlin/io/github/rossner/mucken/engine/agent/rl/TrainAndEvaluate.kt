package io.github.rossner.mucken.engine.agent.rl

import io.github.rossner.mucken.engine.visualization.agent.rl.NetworkVisualizer

/**
 * Main training script.
 *
 * 1. Measures baseline: random vs random (should be ~50%)
 * 2. Trains with mixed self-play + vs-random, in parallel batches
 * 3. Evaluates trained network vs random at checkpoints
 */
fun main() {
    val network = NeuralNetwork()
    val trainer = Trainer(network, learningRate = 0.001, weightDecay = 0.0001, diagnosticsEnabled = true)

    // Baseline: untrained network vs random
    println("=== Baseline (untrained vs random) ===")
    val baseline = trainer.evaluateVsRandom(1000)
    println("Untrained RL win rate: ${String.format("%.1f", baseline * 100)}%")
    println()

    // Training
    println("=== Training (16 workers, 64 games/batch, 70% self-play, 30% vs random) ===")
    val totalGames = 5_000_000
    val checkpoints = 1000
    val gamesPerCheckpoint = totalGames / checkpoints

    for (checkpoint in 1..checkpoints) {
        trainer.train(
            numGames = gamesPerCheckpoint,
            numWorkers = 16,
            gamesPerBatch = 512,
            vsRandomRatio = 0.3,
            logEvery = gamesPerCheckpoint
        )

        val winRate = trainer.evaluateVsRandom(1000)
        println("  -> Eval vs random: ${String.format("%.1f", winRate * 100)}% win rate")
        println(trainer.lastDiagnostics)
        println()
        NetworkVisualizer.saveToFile(network)
        network.save("checkpoints/model_checkpoint_$checkpoint.bin")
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
}
