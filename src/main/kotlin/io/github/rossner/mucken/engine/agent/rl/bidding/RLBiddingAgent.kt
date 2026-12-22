package io.github.rossner.mucken.engine.agent.rl.bidding

import io.github.rossner.mucken.engine.agent.rl.Matrix
import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import kotlin.random.Random

/** Small 103 → 32 → 16 → 9 match-aware policy. Never receives other hands. */
class RLBiddingAgent(
    val network: NeuralNetwork = newNetwork(),
    private val random: Random = Random
) {
    data class Decision(
        val action: BiddingAction,
        val probabilities: DoubleArray,
        val cached: NeuralNetwork.ForwardResult
    )

    fun decide(observation: BiddingObservation, greedy: Boolean = true): BiddingAction =
        sample(observation, greedy).action

    fun sample(observation: BiddingObservation, greedy: Boolean = false, random: Random = this.random): Decision {
        val cached = network.forwardWithCache(BiddingFeatureEncoder.encode(observation))
        require(cached.z3.size == BiddingAction.entries.size)
        val legal = observation.legalActions
        val probabilities = maskedProbabilities(cached.z3, legal)
        val action = if (greedy) legal.maxBy { probabilities[it.ordinal] } else {
            val draw = random.nextDouble()
            var cumulative = 0.0
            legal.firstOrNull {
                cumulative += probabilities[it.ordinal]
                draw < cumulative
            } ?: legal.last()
        }
        return Decision(action, probabilities, cached)
    }

    /** Includes Adam state; deliberately separate from card-play checkpoints. */
    fun save(path: String) = network.save(path)

    companion object {
        fun maskedProbabilities(logits: DoubleArray, legal: List<BiddingAction>): DoubleArray {
            val masked = DoubleArray(BiddingAction.entries.size) { Double.NEGATIVE_INFINITY }
            legal.forEach { masked[it.ordinal] = logits[it.ordinal] }
            return Matrix.softmax(masked)
        }

        fun newNetwork(random: Random = Random) = NeuralNetwork(
            inputSize = BiddingFeatureEncoder.FEATURE_SIZE,
            hidden1Size = 32,
            hidden2Size = 16,
            outputSize = BiddingAction.entries.size,
            random = random
        )

        fun load(path: String, random: Random = Random): RLBiddingAgent {
            val network = newNetwork()
            try {
                network.load(path)
            } catch (error: IllegalArgumentException) {
                throw IllegalArgumentException(
                    "Expected a match-aware bidding v2 checkpoint (103→32→16→9). " +
                        "Score-blind v1 and card-play checkpoints cannot be resumed as v2; " +
                        "train a new bidder without --continue. The source file was not modified.",
                    error
                )
            }
            return RLBiddingAgent(network, random)
        }
    }
}
