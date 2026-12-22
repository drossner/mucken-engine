package io.github.rossner.mucken.engine

import io.github.rossner.mucken.engine.agent.rl.Matrix
import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import io.github.rossner.mucken.engine.agent.rl.bidding.*
import io.github.rossner.mucken.engine.functions.initGame
import io.github.rossner.mucken.engine.model.*
import kotlin.math.*
import kotlin.random.Random
import kotlin.test.*

class BiddingOptimizerTest {
    @Test fun `explicit logit backprop preserves original card policy gradients exactly`() {
        val network = NeuralNetwork(random = Random(1))
        val cached = network.forwardWithCache(DoubleArray(243) { it / 243.0 })
        val probabilities = Matrix.softmax(cached.z3)
        val old = network.backward(cached, 7, -0.5, probabilities)
        val explicit = network.backwardLogits(cached, DoubleArray(24) {
            -0.5 * (probabilities[it] - if (it == 7) 1.0 else 0.0)
        })
        old.dWeights1.zip(explicit.dWeights1).forEach { (a, b) -> assertContentEquals(a, b) }
        old.dWeights2.zip(explicit.dWeights2).forEach { (a, b) -> assertContentEquals(a, b) }
        old.dWeights3.zip(explicit.dWeights3).forEach { (a, b) -> assertContentEquals(a, b) }
        assertContentEquals(old.dBiases1, explicit.dBiases1)
        assertContentEquals(old.dBiases2, explicit.dBiases2)
        assertContentEquals(old.dBiases3, explicit.dBiases3)
    }

    @Test fun `PPO and entropy gradients match finite differences including clipping`() {
        val legal = listOf(BiddingAction.PASS, BiddingAction.MUCK)
        val logits = DoubleArray(9)
        logits[0] = 0.8
        logits[1] = -0.4
        fun loss(z: DoubleArray, oldProbability: Double, advantage: Double): Double {
            val p = RLBiddingAgent.maskedProbabilities(z, legal)
            val ratio = p[0] / oldProbability
            val entropy = -p.filter { it > 0 }.sumOf { it * ln(it) }
            return -min(ratio * advantage, ratio.coerceIn(0.8, 1.2) * advantage) - 0.02 * entropy
        }
        for (oldProbability in listOf(0.3, 0.75, 0.99)) for (advantage in listOf(-1.0, 1.0)) {
            val probabilities = RLBiddingAgent.maskedProbabilities(logits, legal)
            val gradient = BiddingOptimizer.policyGradient(probabilities, BiddingAction.PASS,
                oldProbability, advantage)
            for (index in logits.indices) {
                val plus = logits.copyOf().also { it[index] += 1e-5 }
                val minus = logits.copyOf().also { it[index] -= 1e-5 }
                assertEquals((loss(plus, oldProbability, advantage) - loss(minus, oldProbability, advantage)) / 2e-5,
                    gradient[index], 1e-7)
            }
        }
    }

    @Test fun `balanced imitation repairs an almost always passing policy`() {
        val agent = RLBiddingAgent(RLBiddingAgent.newNetwork(Random(1)))
        agent.network.biases3[BiddingAction.PASS.ordinal] = 8.0
        val game = initGame(PlayerIndex.A, Random(2))
        val observation = BiddingObservation.auction(game.activePlayer.cards.toList(),
            PlayerIndex.A, Bidding(PlayerIndex.A), MatchScore())
        val original = agent.sample(observation, greedy = true)
        assertEquals(BiddingAction.PASS, original.action)
        val optimizer = BiddingOptimizer(agent.network, learningRate = 0.01,
            epochs = 4, minibatchSize = 32, random = Random(3))
        // Even when PASS labels outnumber bids 15:1, the rare bid isn't ignored.
        val samples = List(64) { index ->
            BiddingTrainingSample(original.cached.input, observation.legalActions, BiddingAction.PASS,
                original.probabilities[0], 0.0, if (index % 16 == 0) BiddingAction.MUCK else BiddingAction.PASS)
        }
        val before = original.probabilities[BiddingAction.MUCK.ordinal]
        repeat(30) { optimizer.update(samples, imitate = true) }
        val after = agent.sample(observation, greedy = true).probabilities[BiddingAction.MUCK.ordinal]
        assertTrue(after > 0.2, "Rare bid probability remained $after (was $before)")
        assertTrue(agent.network.weights1.all { row -> row.all { it.isFinite() } })
    }

    @Test fun `value network learns match outcomes and bounded estimates`() {
        val agent = RLBiddingAgent(RLBiddingAgent.newNetwork(Random(1)))
        val optimizer = BiddingOptimizer(agent.network, learningRate = 0.01, random = Random(2))
        val features = DoubleArray(BiddingFeatureEncoder.FEATURE_SIZE) { 0.5 }
        assertEquals(0.0, optimizer.value(features))
        val sample = BiddingTrainingSample(features, listOf(BiddingAction.PASS, BiddingAction.MUCK),
            BiddingAction.MUCK, 0.5, 0.0, BiddingAction.MUCK, outcome = 1.0)
        repeat(20) { optimizer.update(listOf(sample), imitate = true) }
        assertTrue(optimizer.value(features) in 0.8..1.0)
    }
}
