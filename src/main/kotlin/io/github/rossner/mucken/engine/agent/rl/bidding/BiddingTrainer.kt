package io.github.rossner.mucken.engine.agent.rl.bidding

import io.github.rossner.mucken.engine.agent.BiddingAgent
import io.github.rossner.mucken.engine.agent.rl.FeatureEncoder
import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import io.github.rossner.mucken.engine.agent.rl.Observation
import io.github.rossner.mucken.engine.functions.*
import io.github.rossner.mucken.engine.model.*
import io.github.rossner.mucken.engine.util.isValidMove
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Contract-aware REINFORCE. Half the episodes are self-play, half play a team
 * against the fixed heuristic bidder. Both teams always use the same frozen
 * card policies, so bidding alone is being optimized.
 *
 * A trajectory receives signed match points / 32 (the maximum contract stake),
 * not card points or merely win/loss. A zero baseline is unbiased; rewards are
 * bounded, averaged by games, and gradients are clipped before Adam updates.
 */
class BiddingTrainer(
    val agent: RLBiddingAgent,
    private val cardNetworks: Map<GameType, NeuralNetwork> = emptyMap(),
    private val learningRate: Double = 0.0005,
    private val random: Random = Random
) {
    init {
        require(learningRate.isFinite() && learningRate > 0)
    }

    data class Statistics(
        val games: Int,
        val meanMatchPointDifference: Double,
        val winRate: Double,
        val actions: Map<BiddingAction, Int>
    )

    private data class Trace(val decision: RLBiddingAgent.Decision, val team: TeamIndex)
    private data class Episode(
        val result: ContractResult,
        val learnerTeam: TeamIndex,
        val traces: List<Trace>,
        val actions: List<BiddingAction>
    )

    private val heuristic = BiddingAgent()
    private var episodes = 0

    /**
     * Optional imitation warm-up learns sensible starting bids from the existing
     * heuristic. Subsequent on-policy training uses settlement rewards, not labels.
     * No held-out evaluation games are used for updates.
     */
    fun train(games: Int, batchSize: Int = 64, imitate: Boolean = false): Statistics {
        require(games > 0 && batchSize > 0)
        val results = mutableListOf<Episode>()
        var completed = 0
        while (completed < games) {
            val count = min(batchSize, games - completed)
            var gradients: NeuralNetwork.Gradients? = null
            repeat(count) {
                val index = episodes++
                val episode = play(
                    seed = random.nextInt(),
                    forehand = PlayerIndex.entries[index % 4],
                    learnerTeam = TeamIndex.entries[(index / 4) % 2],
                    selfPlay = index % 2 == 0,
                    training = true,
                    imitate = imitate
                )
                // Forward caches remain valid until this whole batch is accumulated.
                for (trace in episode.traces) {
                    val reward = if (imitate) 1.0 else signedPoints(episode.result, trace.team) / 32.0
                    val decision = trace.decision
                    val gradient = agent.network.backward(decision.cached, decision.action.ordinal,
                        reward, decision.probabilities)
                    if (gradients == null) gradients = gradient else add(gradients, gradient)
                }
                // Do not retain forward caches for the entire training run.
                results += episode.copy(traces = emptyList())
            }
            gradients?.let { gradient ->
                val vectors = vectors(gradient)
                vectors.forEach { row -> row.indices.forEach { row[it] /= count } }
                val norm = sqrt(vectors.sumOf { row -> row.sumOf { it * it } })
                check(norm.isFinite()) { "Non-finite bidding gradient" }
                if (norm > 5.0) vectors.forEach { row -> row.indices.forEach { row[it] *= 5.0 / norm } }
                agent.network.applyGradients(gradient, learningRate, weightDecay = 0.00001)
            }
            completed += count
        }
        return summarize(results)
    }

    /** Greedy evaluation against the heuristic, paired deals with teams swapped. */
    fun evaluate(games: Int, seed: Int = 2026): Statistics {
        require(games > 0 && games % 2 == 0) { "Use a positive even evaluation game count for paired deals" }
        val deals = Random(seed)
        val results = mutableListOf<Episode>()
        repeat(games / 2) { pair ->
            val deal = deals.nextInt()
            for (team in TeamIndex.entries) {
                results += play(deal, PlayerIndex.entries[pair % 4], team,
                    selfPlay = false, training = false, imitate = false)
            }
        }
        return summarize(results)
    }

    private fun play(
        seed: Int,
        forehand: PlayerIndex,
        learnerTeam: TeamIndex,
        selfPlay: Boolean,
        training: Boolean,
        imitate: Boolean
    ): Episode {
        val cardRandom = Random(seed)
        val game = initGame(forehand, cardRandom)
        step(game, StateTransfer.InitTransfer)
        val bidding = Bidding(forehand)
        val traces = mutableListOf<Trace>()
        val actions = mutableListOf<BiddingAction>()

        fun choose(observation: BiddingObservation, baseline: () -> BiddingAction): BiddingAction {
            val learner = selfPlay || observation.player.teamIndex == learnerTeam
            if (!learner) return baseline().also { check(it in observation.legalActions) }
            val decision = agent.sample(observation, greedy = !training || imitate)
            val chosen = if (imitate) baseline() else decision.action
            check(chosen in observation.legalActions)
            actions += chosen
            if (training && observation.legalActions.size > 1) {
                traces += Trace(decision.copy(action = chosen), observation.player.teamIndex)
            }
            return chosen
        }

        var turns = 0
        while (!bidding.completed) {
            check(++turns <= 28) { "Auction did not terminate" }
            val player = bidding.activePlayer!!
            val hand = game.player.first { it.playerIndex == player }.cards.toList()
            val observation = BiddingObservation.auction(hand, player, bidding)
            val action = choose(observation) { BiddingAction.from(heuristic.decide(hand, player, bidding)) }
            if (action.counter != null) bidding.counter(player) else bidding.announce(player, action.bid)
        }
        startContractPlay(game, bidding)

        while (game.state == State.RUNNING) {
            val player = game.activePlayer
            // Same decision opportunity as the app's AI: immediately before its card.
            if (legalCounter(game, player.playerIndex) != null) {
                val observation = BiddingObservation.counter(game, player.playerIndex, bidding)
                val action = choose(observation) {
                    val counter = heuristic.counter(observation.hand, player.playerIndex, game.contract!!)
                    counter?.let { c -> BiddingAction.entries.first { it.counter == c } } ?: BiddingAction.PASS
                }
                action.counter?.let { announceCounter(game, player.playerIndex, it) }
            }
            val valid = player.cards.filter { isValidMove(game, it, player) }
            val type = if (game.gameType == GameType.PFLICHT_MUCK) GameType.MUCK else game.gameType
            val network = cardNetworks[type]
            val card = if (network == null) valid.random(cardRandom) else {
                val logits = network.forwardWithCache(FeatureEncoder.encode(Observation.fromGame(game, player))).z3
                valid.maxBy { logits[FeatureEncoder.cardToIndex(it)] }
            }
            step(game, StateTransfer.CardTransfer(player.playerIndex, listOf(card), TransferType.INPUT))
        }
        return Episode(settleContract(game), learnerTeam, traces, actions)
    }

    private fun summarize(episodes: List<Episode>) = Statistics(
        episodes.size,
        episodes.map { signedPoints(it.result, it.learnerTeam) }.average(),
        episodes.map {
            when (it.result.winningTeam) {
                it.learnerTeam -> 1.0
                null -> 0.5
                else -> 0.0
            }
        }.average(),
        episodes.flatMap { it.actions }.groupingBy { it }.eachCount()
    )

    companion object {
        fun signedPoints(result: ContractResult, team: TeamIndex): Double = when (result.winningTeam) {
            null -> 0.0
            team -> result.points.toDouble()
            else -> -result.points.toDouble()
        }

        private fun vectors(g: NeuralNetwork.Gradients): List<DoubleArray> =
            g.dWeights1.toList() + listOf(g.dBiases1) +
                g.dWeights2.toList() + listOf(g.dBiases2) +
                g.dWeights3.toList() + listOf(g.dBiases3)

        private fun add(target: NeuralNetwork.Gradients, source: NeuralNetwork.Gradients) {
            vectors(target).zip(vectors(source)).forEach { (a, b) ->
                a.indices.forEach { a[it] += b[it] }
            }
        }
    }
}
