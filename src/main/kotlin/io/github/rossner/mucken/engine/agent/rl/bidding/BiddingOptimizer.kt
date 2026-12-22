package io.github.rossner.mucken.engine.agent.rl.bidding

import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import kotlin.math.*
import kotlin.random.Random

/** All information in a sample was visible to the bidding player. */
data class BiddingTrainingSample(
    val features: DoubleArray,
    val legal: List<BiddingAction>,
    val action: BiddingAction,
    val oldProbability: Double,
    val value: Double,
    val teacher: BiddingAction,
    val outcome: Double = 0.0
)

/**
 * Clipped PPO with a separate value baseline, entropy regularization, and a
 * small, class-balanced heuristic anchor. The task reward remains match win/loss.
 * The teacher is a regularizer, not an outcome oracle; it sees no hidden cards.
 */
class BiddingOptimizer(
    private val policy: NeuralNetwork,
    val valueNetwork: NeuralNetwork = newValueNetwork(),
    private val learningRate: Double = 0.0005,
    private val epochs: Int = 4,
    private val minibatchSize: Int = 128,
    private val entropyWeight: Double = 0.02,
    private val anchorWeight: Double = 0.02,
    private val random: Random = Random
) {
    init {
        require(learningRate.isFinite() && learningRate > 0)
        require(epochs > 0 && minibatchSize > 0)
        require(entropyWeight.isFinite() && entropyWeight >= 0)
        require(anchorWeight.isFinite() && anchorWeight >= 0)
    }

    fun value(features: DoubleArray): Double = tanh(valueNetwork.forwardWithCache(features).z3[0])

    fun update(samples: List<BiddingTrainingSample>, imitate: Boolean) {
        if (samples.isEmpty()) return
        val rawAdvantages = samples.map { it.outcome - it.value }
        val mean = rawAdvantages.average()
        val deviation = sqrt(rawAdvantages.sumOf { (it - mean).pow(2) } / samples.size).coerceAtLeast(1e-6)
        val classCounts = samples.groupingBy { it.teacher }.eachCount()
        val teacherWeights = classCounts.mapValues { (_, count) ->
            (samples.size.toDouble() / (classCounts.size * count)).coerceAtMost(10.0)
        }
        val indices = samples.indices.toMutableList()
        repeat(epochs) { epoch ->
            indices.shuffle(random)
            for (batch in indices.chunked(minibatchSize)) {
                var actorGradient: NeuralNetwork.Gradients? = null
                var criticGradient: NeuralNetwork.Gradients? = null
                var divergence = 0.0
                for (index in batch) {
                    val sample = samples[index]
                    val cached = policy.forwardWithCache(sample.features)
                    val probabilities = RLBiddingAgent.maskedProbabilities(cached.z3, sample.legal)
                    val advantage = (rawAdvantages[index] - mean) / deviation
                    val ratio = probabilities[sample.action.ordinal] / sample.oldProbability.coerceAtLeast(1e-12)
                    divergence += ratio - 1.0 - ln(ratio.coerceAtLeast(1e-12))
                    val gradient = if (imitate) {
                        crossEntropyGradient(probabilities, sample.teacher, teacherWeights.getValue(sample.teacher))
                    } else {
                        policyGradient(probabilities, sample.action, sample.oldProbability, advantage,
                            entropyWeight = entropyWeight).also { output ->
                            val anchor = crossEntropyGradient(probabilities, sample.teacher,
                                anchorWeight * teacherWeights.getValue(sample.teacher))
                            output.indices.forEach { output[it] += anchor[it] }
                        }
                    }
                    val nextActor = policy.backwardLogits(cached, gradient)
                    actorGradient = accumulate(actorGradient, nextActor)

                    val valueCached = valueNetwork.forwardWithCache(sample.features)
                    val prediction = tanh(valueCached.z3[0])
                    val nextCritic = valueNetwork.backwardLogits(valueCached,
                        doubleArrayOf((prediction - sample.outcome) * (1.0 - prediction * prediction)))
                    criticGradient = accumulate(criticGradient, nextCritic)
                }
                // Stop repeated policy passes once the rollout policy has changed too much.
                if (!imitate && epoch > 0 && divergence / batch.size > 0.03) return
                apply(policy, actorGradient!!, batch.size)
                apply(valueNetwork, criticGradient!!, batch.size)
            }
        }
    }

    private fun apply(network: NeuralNetwork, gradient: NeuralNetwork.Gradients, count: Int) {
        val vectors = vectors(gradient)
        vectors.forEach { row -> row.indices.forEach { row[it] /= count } }
        val norm = sqrt(vectors.sumOf { row -> row.sumOf { it * it } })
        check(norm.isFinite()) { "Non-finite bidding gradient" }
        if (norm > 1.0) vectors.forEach { row -> row.indices.forEach { row[it] /= norm } }
        network.applyGradients(gradient, learningRate, weightDecay = 0.00001)
    }

    companion object {
        fun newValueNetwork(random: Random = Random) = NeuralNetwork(
            inputSize = BiddingFeatureEncoder.FEATURE_SIZE, hidden1Size = 32, hidden2Size = 16,
            outputSize = 1, random = random
        ).also { network ->
            // A neutral initial baseline, rather than a random preference for one team.
            network.weights3.forEach { it.fill(0.0) }
        }

        fun crossEntropyGradient(probabilities: DoubleArray, action: BiddingAction, weight: Double): DoubleArray =
            DoubleArray(probabilities.size) {
                weight * (probabilities[it] - if (it == action.ordinal) 1.0 else 0.0)
            }

        /** Derivative of -min(ratio*A, clippedRatio*A) - beta*H w.r.t. logits. */
        fun policyGradient(
            probabilities: DoubleArray, action: BiddingAction, oldProbability: Double,
            advantage: Double, clip: Double = 0.2, entropyWeight: Double = 0.02
        ): DoubleArray {
            val ratio = probabilities[action.ordinal] / oldProbability.coerceAtLeast(1e-12)
            val clipped = (advantage >= 0 && ratio > 1.0 + clip) ||
                (advantage < 0 && ratio < 1.0 - clip)
            val multiplier = if (clipped) 0.0 else ratio * advantage
            val entropy = -probabilities.filter { it > 0 }.sumOf { it * ln(it) }
            return DoubleArray(probabilities.size) { index ->
                val p = probabilities[index]
                multiplier * (p - if (index == action.ordinal) 1.0 else 0.0) +
                    if (p > 0) entropyWeight * p * (ln(p) + entropy) else 0.0
            }
        }

        private fun vectors(g: NeuralNetwork.Gradients): List<DoubleArray> =
            g.dWeights1.toList() + listOf(g.dBiases1) + g.dWeights2.toList() +
                listOf(g.dBiases2) + g.dWeights3.toList() + listOf(g.dBiases3)

        private fun accumulate(a: NeuralNetwork.Gradients?, b: NeuralNetwork.Gradients): NeuralNetwork.Gradients {
            if (a == null) return b
            vectors(a).zip(vectors(b)).forEach { (target, source) ->
                target.indices.forEach { target[it] += source[it] }
            }
            return a
        }
    }
}
