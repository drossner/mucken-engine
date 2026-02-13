package io.github.rossner.mucken.engine.agent.rl

import io.github.rossner.mucken.engine.agent.RandomAgent
import io.github.rossner.mucken.engine.exceptions.InvalidStateTransfer
import io.github.rossner.mucken.engine.functions.initGame
import io.github.rossner.mucken.engine.functions.step
import io.github.rossner.mucken.engine.model.*
import kotlinx.coroutines.*
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Trains the neural network using REINFORCE with:
 * - Adam optimizer
 * - Reward baseline subtraction (reduces gradient variance)
 * - Mixed training: self-play + games vs random + games vs baseline model
 * - Parallel game simulation (multithreading)
 */
class Trainer(
    private val network: NeuralNetwork,
    private val baselineModel: NeuralNetwork? = null,
    private val gameType: GameType = GameType.MUCK,
    private val learningRate: Double = 0.001,
    private val weightDecay: Double = 0.0001,
    var diagnosticsEnabled: Boolean = false,
    private val random: Random = Random
) {
    var gamesPlayed = 0
        private set
    var teamMWins = 0
        private set
    var teamDWins = 0
        private set

    /** Stats per opponent type */
    var gamesVsRandom = 0
        private set
    var gamesVsBaseline = 0
        private set
    var gamesSelfPlay = 0
        private set

    /** Last diagnostics string (populated when diagnosticsEnabled = true) */
    var lastDiagnostics: String = ""
        private set

    /** Running average of rewards (baseline for variance reduction) */
    private var rewardBaseline = 0.0
    private val baselineDecay = 0.99  // exponential moving average

    /** Opponent type for training games */
    private enum class OpponentType {
        RANDOM,      // vs RandomAgent
        BASELINE,    // vs baseline model
        SELF_PLAY    // vs current network
    }

    /**
     * Result from playing one game: the decisions and raw reward (before baseline).
     */
    private data class GameResult(
        val decisions: List<Pair<RLAgent.Decision, Double>>,  // decision + raw reward
        val winningTeam: TeamIndex?
    )

    /**
     * Train for a number of games using parallel workers.
     *
     * @param numGames Total games to play
     * @param numWorkers Number of parallel worker threads
     * @param gamesPerBatch Games per batch (split across workers). After each batch, gradients are applied.
     * @param vsRandomRatio Fraction of games played vs random
     * @param vsBaselineRatio Fraction of games played vs baseline model (if provided)
     * @param logEvery Print progress every N games
     */
    fun train(
        numGames: Int,
        numWorkers: Int = 16,
        gamesPerBatch: Int = 64,
        vsRandomRatio: Double = 0.3,
        vsBaselineRatio: Double = 0.25,
        logEvery: Int = 1000
    ) {
        var trained = 0
        while (trained < numGames) {
            val currentBatch = minOf(gamesPerBatch, numGames - trained)
            trainBatch(currentBatch, numWorkers, vsRandomRatio, vsBaselineRatio)
            trained += currentBatch

            if (logEvery > 0 && trained % logEvery < gamesPerBatch) {
                val winRate = if (gamesPlayed > 0) teamMWins.toDouble() / gamesPlayed * 100 else 0.0
                val mixStr = buildString {
                    append("${String.format("%.0f", (vsRandomRatio * 100))}% random")
                    if (baselineModel != null && vsBaselineRatio > 0) {
                        append(", ${String.format("%.0f", (vsBaselineRatio * 100))}% baseline")
                    }
                    val selfPlayPct = 100 - (vsRandomRatio * 100) - (if (baselineModel != null) vsBaselineRatio * 100 else 0.0)
                    append(", ${String.format("%.0f", selfPlayPct)}% self")
                }
                println("Games: $gamesPlayed | M wins: ${String.format("%.1f", winRate)}% | baseline: ${String.format("%.2f", rewardBaseline)} | mix: $mixStr")
            }
        }
    }

    /**
     * Play a batch of games in parallel, then apply accumulated gradients once.
     * Each worker plays multiple games back-to-back, minimizing coroutine overhead.
     */
    private fun trainBatch(totalGames: Int, numWorkers: Int, vsRandomRatio: Double, vsBaselineRatio: Double) {
        // Divide games across workers
        val gamesPerWorker = totalGames / numWorkers
        val remainder = totalGames % numWorkers

        // Each worker plays multiple games and returns all results
        val allResults = runBlocking(Dispatchers.Default) {
            (0 until numWorkers).map { workerIndex ->
                async {
                    val count = gamesPerWorker + if (workerIndex < remainder) 1 else 0
                    val results = mutableListOf<GameResult>()
                    repeat(count) {
                        // Select opponent type based on ratios
                        val roll = random.nextDouble()
                        val opponentType = when {
                            roll < vsRandomRatio -> OpponentType.RANDOM
                            roll < vsRandomRatio + vsBaselineRatio && baselineModel != null -> OpponentType.BASELINE
                            else -> OpponentType.SELF_PLAY
                        }

                        playOneGame(opponentType)?.let { results.add(it) }
                    }
                    results
                }
            }.awaitAll().flatten()
        }

        // Collect results and update stats (single-threaded)
        val rawDecisions = mutableListOf<Pair<RLAgent.Decision, Double>>()

        for (result in allResults) {
            gamesPlayed++
            when (result.winningTeam) {
                TeamIndex.M -> teamMWins++
                TeamIndex.D -> teamDWins++
                null -> {}
            }

            for ((decision, rawReward) in result.decisions) {
                rawDecisions.add(decision to rawReward)
            }
        }

        if (rawDecisions.isEmpty()) return

        // Compute batch mean and subtract it — guarantees zero-centered rewards
        val batchMean = rawDecisions.map { it.second }.average()
        rewardBaseline = batchMean  // for logging only
        val allDecisions = rawDecisions.map { (decision, reward) ->
            decision to (reward - batchMean)
        }

        // Accumulate gradients and apply once
        if (allDecisions.isEmpty()) return

        var accGrad: NeuralNetwork.Gradients? = null
        for ((decision, reward) in allDecisions) {
            val grad = network.backward(decision.forwardResult, decision.actionIndex, reward, decision.maskedProbs)
            accGrad = if (accGrad == null) grad else addGradients(accGrad, grad)
        }

        if (accGrad != null) {
            val scale = 1.0 / allDecisions.size
            val scaledGrad = scaleGradients(accGrad, scale)
            if (diagnosticsEnabled) {
                lastDiagnostics = network.diagnostics(scaledGrad)
            }
            network.applyGradients(scaledGrad, learningRate, weightDecay)
        }
    }

    /**
     * Play one complete game and return decisions with combined rewards:
     * - Per-round reward: did my team win this round's points? (immediate feedback)
     * - Game reward: did my team win the game? (strategic feedback)
     *
     * Combined: reward = roundWeight * roundReward + gameWeight * gameReward
     *
     * @param opponentType Type of opponent (RANDOM, BASELINE, or SELF_PLAY)
     * @param roundWeight How much to weight per-round feedback (default 0.0)
     * @param gameWeight How much to weight game outcome feedback (default 1.0)
     */
    private fun playOneGame(
        opponentType: OpponentType,
        roundWeight: Double = 0.0,
        gameWeight: Double = 1.0
    ): GameResult? {
        val game = initGame(randStart = true)
        step(game, StateTransfer.InitTransfer)
        game.gameType = gameType
        game.state = State.RUNNING

        // Track stats
        when (opponentType) {
            OpponentType.RANDOM -> gamesVsRandom++
            OpponentType.BASELINE -> gamesVsBaseline++
            OpponentType.SELF_PLAY -> gamesSelfPlay++
        }

        // Create agents
        val rlAgents = mutableListOf<RLAgent>()
        val agents = mutableMapOf<PlayerIndex, Any>()

        for (player in game.player) {
            // Team M (players A=0, C=2) always uses current network for training
            val isTeamM = player.playerIndex.value % 2 == 0

            if (isTeamM) {
                // Training players - always use current network
                val rl = RLAgent(player, game, network, random)
                rlAgents.add(rl)
                agents[player.playerIndex] = rl
            } else {
                // Opponent players - depends on opponent type
                agents[player.playerIndex] = when (opponentType) {
                    OpponentType.RANDOM -> RandomAgent(player, game)
                    OpponentType.BASELINE -> RLAgent(player, game, baselineModel!!, random)
                    OpponentType.SELF_PLAY -> RLAgent(player, game, network, random)
                }
            }
        }

        // Track per-round: which RL decisions were made, and what score changed
        data class RoundDecision(val decision: RLAgent.Decision, val playerIndex: PlayerIndex)
        val roundDecisions = mutableListOf<RoundDecision>()
        // Per-round rewards stored here, indexed by decision identity
        val roundRewards = mutableMapOf<RLAgent.Decision, Double>()
        var prevTotalScored = 0
        var prevScoreM = 0
        var prevScoreD = 0

        // Play the game
        while (game.state == State.RUNNING) {
            val currentPlayerIndex = game.activePlayer.playerIndex
            val agent = agents[currentPlayerIndex]!!

            val moved = when (agent) {
                is RLAgent -> {
                    val result = playValidMove(game) { agent.doMove() }
                    if (result != null) {
                        roundDecisions.add(RoundDecision(agent.getDecisions().last(), currentPlayerIndex))
                    }
                    result
                }
                is RandomAgent -> playValidMove(game) { agent.doMove() }
                else -> null
            }
            if (moved == null) return null

            // Check if a round just ended (score stacks grew)
            val totalScored = game.scoreStacks.values.sumOf { it.cards.size }
            if (totalScored > prevTotalScored) {
                val scores = game.calculateScore()
                val mScore = scores[TeamIndex.M] ?: 0
                val dScore = scores[TeamIndex.D] ?: 0
                val mGained = mScore - prevScoreM
                val dGained = dScore - prevScoreD

                for (rd in roundDecisions) {
                    val isTeamM = rd.playerIndex.value % 2 == 0
                    val rr = if (isTeamM) (mGained - dGained) / 20.0 else (dGained - mGained) / 20.0
                    roundRewards[rd.decision] = rr
                }

                prevScoreM = mScore
                prevScoreD = dScore
                prevTotalScored = totalScored
                roundDecisions.clear()
            }
        }

        // Compute game-level reward
        val scores = game.calculateScore()
        val mScore = scores[TeamIndex.M] ?: 0
        val dScore = scores[TeamIndex.D] ?: 0
        val gameRewardM = (mScore - dScore) / 60.0

        val winningTeam: TeamIndex? = when {
            mScore > 60 -> TeamIndex.M
            dScore > 60 -> TeamIndex.D
            else -> null
        }

        // Combine per-round + game reward for each decision
        val decisions = mutableListOf<Pair<RLAgent.Decision, Double>>()
        for (rlAgent in rlAgents) {
            val isTeamM = rlAgent.player.playerIndex.value % 2 == 0
            val gameReward = if (isTeamM) gameRewardM else -gameRewardM

            for (decision in rlAgent.getDecisions()) {
                val rr = roundRewards[decision] ?: 0.0
                val combinedReward = roundWeight * rr + gameWeight * gameReward
                decisions.add(decision to combinedReward)
            }
        }

        return GameResult(decisions, winningTeam)
    }

    /**
     * Evaluate the trained network against RandomAgent.
     * RL plays Team M (players A & C), Random plays Team D (players B & D).
     */
    fun evaluateVsRandom(numGames: Int): Double {
        var rlWins = 0
        var draws = 0

        for (i in 1..numGames) {
            val game = initGame(randStart = true)
            step(game, StateTransfer.InitTransfer)
            game.gameType = gameType
            game.state = State.RUNNING

            val agents = mapOf<PlayerIndex, Any>(
                PlayerIndex.A to RLAgent(game.player.first { it.playerIndex == PlayerIndex.A }, game, network, random),
                PlayerIndex.B to RandomAgent(game.player.first { it.playerIndex == PlayerIndex.B }, game),
                PlayerIndex.C to RLAgent(game.player.first { it.playerIndex == PlayerIndex.C }, game, network, random),
                PlayerIndex.D to RandomAgent(game.player.first { it.playerIndex == PlayerIndex.D }, game)
            )

            while (game.state == State.RUNNING) {
                val agent = agents[game.activePlayer.playerIndex]!!
                val moved = when (agent) {
                    is RLAgent -> playValidMove(game) { agent.doMove() }
                    is RandomAgent -> playValidMove(game) { agent.doMove() }
                    else -> null
                }
                if (moved == null) break
            }

            val mScore = game.calculateScore()[TeamIndex.M] ?: 0
            if (mScore > 60) rlWins++
            else if (mScore == 60) draws++
        }

        return (rlWins.toDouble() + (draws / 2)) / numGames
    }

    /**
     * Evaluate two networks head-to-head.
     * network1 plays Team M (players A & C), network2 plays Team D (players B & D).
     * Returns win rate of network1.
     */
    fun evaluateHeadToHead(network1: NeuralNetwork, network2: NeuralNetwork, numGames: Int): Double {
        var network1Wins = 0
        var draws = 0

        for (i in 1..numGames) {
            val game = initGame(randStart = true)
            step(game, StateTransfer.InitTransfer)
            game.gameType = gameType
            game.state = State.RUNNING

            val agents = mapOf<PlayerIndex, Any>(
                PlayerIndex.A to RLAgent(game.player.first { it.playerIndex == PlayerIndex.A }, game, network1, random),
                PlayerIndex.B to RLAgent(game.player.first { it.playerIndex == PlayerIndex.B }, game, network2, random),
                PlayerIndex.C to RLAgent(game.player.first { it.playerIndex == PlayerIndex.C }, game, network1, random),
                PlayerIndex.D to RLAgent(game.player.first { it.playerIndex == PlayerIndex.D }, game, network2, random)
            )

            while (game.state == State.RUNNING) {
                val agent = agents[game.activePlayer.playerIndex]!!
                val moved = when (agent) {
                    is RLAgent -> playValidMove(game) { agent.doMove() }
                    else -> null
                }
                if (moved == null) break
            }

            val mScore = game.calculateScore()[TeamIndex.M] ?: 0
            if (mScore > 60) network1Wins++
            else if (mScore == 60) draws++
        }

        return (network1Wins.toDouble() + (draws / 2)) / numGames
    }

    // --- Gradient utilities ---

    private fun addGradients(a: NeuralNetwork.Gradients, b: NeuralNetwork.Gradients): NeuralNetwork.Gradients {
        return NeuralNetwork.Gradients(
            dWeights1 = addMatrices(a.dWeights1, b.dWeights1),
            dBiases1 = addVectors(a.dBiases1, b.dBiases1),
            dWeights2 = addMatrices(a.dWeights2, b.dWeights2),
            dBiases2 = addVectors(a.dBiases2, b.dBiases2),
            dWeights3 = addMatrices(a.dWeights3, b.dWeights3),
            dBiases3 = addVectors(a.dBiases3, b.dBiases3)
        )
    }

    private fun scaleGradients(g: NeuralNetwork.Gradients, scale: Double): NeuralNetwork.Gradients {
        return NeuralNetwork.Gradients(
            dWeights1 = Matrix.scale(g.dWeights1, scale),
            dBiases1 = Matrix.scale(g.dBiases1, scale),
            dWeights2 = Matrix.scale(g.dWeights2, scale),
            dBiases2 = Matrix.scale(g.dBiases2, scale),
            dWeights3 = Matrix.scale(g.dWeights3, scale),
            dBiases3 = Matrix.scale(g.dBiases3, scale)
        )
    }

    private fun addMatrices(a: Array<DoubleArray>, b: Array<DoubleArray>): Array<DoubleArray> =
        Array(a.size) { i -> DoubleArray(a[i].size) { j -> a[i][j] + b[i][j] } }

    private fun addVectors(a: DoubleArray, b: DoubleArray): DoubleArray =
        DoubleArray(a.size) { i -> a[i] + b[i] }

    private fun playValidMove(game: Game, makeMove: () -> StateTransfer.CardTransfer): Boolean? {
        repeat(20) {
            try {
                step(game, makeMove())
                return true
            } catch (e: InvalidStateTransfer) {
                // Retry with a different move
            }
        }
        return null
    }
}
