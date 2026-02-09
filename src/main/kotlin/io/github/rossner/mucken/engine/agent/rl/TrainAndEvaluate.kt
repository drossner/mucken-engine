package io.github.rossner.mucken.engine.agent.rl

import io.github.rossner.mucken.engine.model.GameType
import io.github.rossner.mucken.engine.visualization.agent.rl.NetworkVisualizer
import java.io.File

/**
 * Main training script with league training support.
 *
 * Usage:
 *   - Fresh training: <gameType> (e.g. "MUCK" or "WENZ")
 *   - Continue training: <gameType> --continue <modelPath>
 *
 * When continuing from a model, uses league training:
 * 1. Measures baseline performance vs random and vs original model
 * 2. Trains with mixed opponents: self-play + vs-random + vs-baseline
 * 3. Evaluates at checkpoints against both random and original model
 *
 * League training ratios (when baseline available):
 * - 45% self-play
 * - 30% vs random
 * - 25% vs baseline model
 */
fun main(args: Array<String>) {
    val gameType = if (args.isNotEmpty()) {
        GameType.valueOf(args[0].uppercase())
    } else {
        GameType.MUCK
    }

    // Check for --continue flag
    val continueFromModel = if (args.contains("--continue")) {
        val idx = args.indexOf("--continue")
        if (idx + 1 < args.size) args[idx + 1] else null
    } else null

    val typeName = gameType.name.lowercase()
    val checkpointDir = "checkpoints/$typeName"
    val finalModelPath = "models/rl_${typeName}_model.bin"
    val baselineModelPath = "models/rl_${typeName}_baseline.bin"

    File(checkpointDir).mkdirs()
    File("models").mkdirs()

    println("=== Training game type: ${gameType.commonName} ===")
    println("Checkpoints: $checkpointDir")
    println("Final model: $finalModelPath")
    if (continueFromModel != null) {
        println("Continuing from: $continueFromModel")
    }
    println()

    val network = NeuralNetwork()
    var originalNetwork: NeuralNetwork? = null

    // Load existing model if continuing
    if (continueFromModel != null && File(continueFromModel).exists()) {
        println("=== Loading existing model ===")
        network.load(continueFromModel)
        println("Loaded model from $continueFromModel")

        // Save a copy as baseline for comparison
        originalNetwork = NeuralNetwork()
        originalNetwork.load(continueFromModel)
        originalNetwork.save(baselineModelPath)
        println("Saved baseline copy to $baselineModelPath")
        println()
    }

    // Pass baseline model to trainer for league training
    val trainer = Trainer(
        network = network,
        baselineModel = originalNetwork,
        gameType = gameType,
        learningRate = 0.0005,
        weightDecay = 0.0001,
        diagnosticsEnabled = true
    )

    // Baseline: current network vs random
    println("=== Baseline (current network vs random) ===")
    val baseline = trainer.evaluateVsRandom(1000)
    println("Current RL win rate vs random: ${String.format("%.1f", baseline * 100)}%")

    // If we loaded an original model, also evaluate head-to-head
    if (originalNetwork != null) {
        println()
        println("=== Baseline (current network vs original) ===")
        val vsOriginal = trainer.evaluateHeadToHead(network, originalNetwork, 1000)
        println("Current network win rate vs original: ${String.format("%.1f", vsOriginal * 100)}%")
    }
    println()

    // Training
    val totalGames = 2_000_000
    val checkpoints = 200
    val gamesPerCheckpoint = totalGames / checkpoints

    val workers = 16
    val gamesPerPatch = 512
    val randomRatio = 0.3
    val baselineRatio = if (originalNetwork != null) 0.25 else 0.0  // 25% vs baseline if available
    val selfPlayRatio = 1.0 - randomRatio - baselineRatio

    if (originalNetwork != null) {
        println("=== Training with League: ${String.format("%.0f", selfPlayRatio * 100)}% self-play, ${String.format("%.0f", randomRatio * 100)}% vs random, ${String.format("%.0f", baselineRatio * 100)}% vs baseline ===")
    } else {
        println("=== Training ($workers workers, $gamesPerPatch games/batch, ${(1-randomRatio)*100}% self-play, ${randomRatio*100}% vs random) ===")
    }

    for (checkpoint in 1..checkpoints) {
        trainer.train(
            numGames = gamesPerCheckpoint,
            numWorkers = workers,
            gamesPerBatch = gamesPerPatch,
            vsRandomRatio = randomRatio,
            vsBaselineRatio = baselineRatio,
            logEvery = gamesPerCheckpoint
        )

        val winRate = trainer.evaluateVsRandom(1000)
        println("  -> Eval vs random: ${String.format("%.1f", winRate * 100)}% win rate")

        // Also evaluate against original model if continuing training
        if (originalNetwork != null) {
            val vsOriginal = trainer.evaluateHeadToHead(network, originalNetwork, 1000)
            println("  -> Eval vs original: ${String.format("%.1f", vsOriginal * 100)}% win rate")
        }

        println(trainer.lastDiagnostics)
        println()
        NetworkVisualizer.saveToFile(network)
        network.save("$checkpointDir/model_checkpoint_$checkpoint.bin")
    }

    // Final evaluation
    println("=== Final Evaluation (5000 games vs random) ===")
    val finalWinRate = trainer.evaluateVsRandom(5000)
    println("Final RL win rate vs random: ${String.format("%.1f", finalWinRate * 100)}%")
    println()

    // Final evaluation against original model if continuing
    if (originalNetwork != null) {
        println("=== Final Evaluation (5000 games vs original) ===")
        val finalVsOriginal = trainer.evaluateHeadToHead(network, originalNetwork, 5000)
        println("Final win rate vs original: ${String.format("%.1f", finalVsOriginal * 100)}%")
        println()

        if (finalVsOriginal > 0.55) {
            println("SUCCESS: Continued training improved the model!")
        } else if (finalVsOriginal < 0.45) {
            println("WARNING: Continued training made the model worse. Consider reverting to baseline.")
        } else {
            println("NEUTRAL: No significant improvement over original model.")
        }
        println()
    }

    if (finalWinRate > 0.55) {
        println("SUCCESS: RL agent outperforms random!")
    } else {
        println("Agent has not clearly outperformed random yet. May need more training or tuning.")
    }

    network.save(finalModelPath)
    println("Model saved to $finalModelPath")
}
