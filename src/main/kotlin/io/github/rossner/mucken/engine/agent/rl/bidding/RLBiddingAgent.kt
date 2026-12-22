package io.github.rossner.mucken.engine.agent.rl.bidding

import io.github.rossner.mucken.engine.agent.rl.Matrix
import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import kotlin.random.Random

/** Small 236 → 48 → 24 → 9 policy. It never receives the full game or other hands. */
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

    fun sample(observation: BiddingObservation, greedy: Boolean = false): Decision {
        val cached = network.forwardWithCache(BiddingFeatureEncoder.encode(observation))
        require(cached.z3.size == BiddingAction.entries.size)
        val legal = observation.legalActions
        val logits = DoubleArray(BiddingAction.entries.size) { Double.NEGATIVE_INFINITY }
        legal.forEach { logits[it.ordinal] = cached.z3[it.ordinal] }
        val probabilities = Matrix.softmax(logits)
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
        fun newNetwork(random: Random = Random) = NeuralNetwork(
            inputSize = BiddingFeatureEncoder.FEATURE_SIZE,
            hidden1Size = 48,
            hidden2Size = 24,
            outputSize = BiddingAction.entries.size,
            random = random
        )

        fun load(path: String, random: Random = Random): RLBiddingAgent =
            RLBiddingAgent(newNetwork().also { it.load(path) }, random)
    }
}
