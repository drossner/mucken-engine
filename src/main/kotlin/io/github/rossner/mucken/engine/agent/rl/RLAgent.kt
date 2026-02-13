package io.github.rossner.mucken.engine.agent.rl

import io.github.rossner.mucken.engine.agent.BaseAgent
import io.github.rossner.mucken.engine.model.*
import io.github.rossner.mucken.engine.util.isValidMove
import kotlin.random.Random

/**
 * Reinforcement Learning agent that uses a neural network to select cards.
 *
 * The agent:
 * 1. Observes the game state (only what's legally visible)
 * 2. Encodes it as features
 * 3. Runs the neural network to get card preferences
 * 4. Samples a valid card based on those preferences
 *
 * During training, we record each decision so we can learn from game outcomes.
 */
class RLAgent(
    player: Player,
    game: Game,
    private val network: NeuralNetwork,
    private val random: Random = Random
) : BaseAgent(player, game) {

    /**
     * Records a single decision made during a game.
     * We store these to update the network after the game ends.
     */
    data class Decision(
        val features: DoubleArray,           // The encoded observation
        val forwardResult: NeuralNetwork.ForwardResult,  // Cached forward pass (for backprop)
        val maskedProbs: DoubleArray,        // Probabilities after masking invalid actions (for correct backprop)
        val actionIndex: Int,                // Which card index was chosen (0-23)
        val card: Card,                      // The actual card played
        val round: Int                       // round from 0 .. 5
    )

    /** Decisions made during this game (for training) */
    private val decisions = mutableListOf<Decision>()

    /**
     * Select a card to play using the neural network.
     */
    override fun doMove(): StateTransfer.CardTransfer {
        // 1. Build observation (only what we can legally see)
        val observation = Observation.fromGame(game, player)

        // 2. Encode to features
        val features = FeatureEncoder.encode(observation)

        // 3. Build validity mask: which of the 24 cards can we actually play?
        val validMask = BooleanArray(FeatureEncoder.NUM_CARDS) { false }
        var check = false
        for (card in player.cards) {
            if (isValidMove(game, card, player)) {
                check = true
                validMask[FeatureEncoder.cardToIndex(card)] = true
            }
        }
        if(!check) System.err.println("ERROR for ${player.playerIndex}!!!\n${game.consolePrint()}")

        // 4. Get probabilities from network (with caching for backprop)
        val forwardResult = network.forwardWithCache(features)
        val logits = forwardResult.z3.copyOf()

        // Mask invalid actions
        for (i in logits.indices) {
            if (!validMask[i]) {
                logits[i] = -1e9
            }
        }
        val probs = Matrix.softmax(logits)

        // 5. Sample an action based on probabilities
        val actionIndex = sampleFromProbabilities(probs)
        val chosenCard = FeatureEncoder.indexToCard(actionIndex)

        // 6. Record this decision for training
        decisions.add(Decision(features, forwardResult, probs, actionIndex, chosenCard, 6 - player.cards.size))

        // 7. Return the card transfer
        return StateTransfer.CardTransfer(
            player.playerIndex,
            listOf(chosenCard),
            TransferType.INPUT
        )
    }

    /**
     * Sample an index from a probability distribution.
     */
    private fun sampleFromProbabilities(probs: DoubleArray): Int {
        val r = random.nextDouble()
        var cumulative = 0.0
        for (i in probs.indices) {
            cumulative += probs[i]
            if (r < cumulative) {
                return i
            }
        }
        // Fallback (shouldn't happen if probs sum to 1)
        return probs.indices.last { probs[it] > 0 }
    }

    /**
     * Get all decisions made by this agent during the game.
     * Called after game ends to perform training.
     */
    fun getDecisions(): List<Decision> = decisions.toList()

    /**
     * Clear recorded decisions (call before starting a new game).
     */
    fun clearDecisions() {
        decisions.clear()
    }
}
