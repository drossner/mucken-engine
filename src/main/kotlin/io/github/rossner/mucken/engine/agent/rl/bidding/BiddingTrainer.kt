package io.github.rossner.mucken.engine.agent.rl.bidding

import io.github.rossner.mucken.engine.agent.BiddingAgent
import io.github.rossner.mucken.engine.agent.rl.FeatureEncoder
import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import io.github.rossner.mucken.engine.agent.rl.Observation
import io.github.rossner.mucken.engine.functions.*
import io.github.rossner.mucken.engine.model.*
import io.github.rossner.mucken.engine.util.isValidMove
import kotlin.math.min
import kotlin.math.ln
import kotlin.random.Random

/**
 * First-to-21 actor-critic PPO. Half the matches are self-play, half play a team against
 * the fixed heuristic bidder. Both teams use the same frozen card policies.
 *
 * All bidding decisions across a match receive +1 for winning the match, -1
 * for losing. No reward for surplus points, individual deals, or quicker wins.
 * This undiscounted objective can learn different risk at 20:10 and 10:20.
 */
class BiddingTrainer(
    val agent: RLBiddingAgent,
    private val cardNetworks: Map<GameType, NeuralNetwork> = emptyMap(),
    private val learningRate: Double = 0.0005,
    private val random: Random = Random,
    val valueNetwork: NeuralNetwork = BiddingOptimizer.newValueNetwork(Random(0)),
    epochs: Int = 4,
    minibatchSize: Int = 128,
    entropyWeight: Double = 0.02,
    anchorWeight: Double = 0.02
) {
    init {
        require(learningRate.isFinite() && learningRate > 0)
    }

    data class Statistics(
        val matches: Int,
        val deals: Int,
        val matchWinRate: Double,
        val meanFinalPointDifference: Double,
        val actions: Map<BiddingAction, Int>,
        /** Own:opponent starting scores, so endgame tests separate leading and trailing. */
        val winRateByStartingScore: Map<String, Double>,
        val meanEntropy: Double,
        val meanPassProbability: Double
    )

    data class DealReport(
        val forehand: PlayerIndex,
        val before: MatchScore,
        val after: MatchScore,
        val contract: GameContract,
        val cardScores: Map<TeamIndex, Int>,
        val tricks: Map<TeamIndex, Int>,
        val settlement: ContractResult
    )

    data class MatchReport(
        val learnerTeam: TeamIndex,
        val winner: TeamIndex,
        val finalScore: MatchScore,
        val deals: List<DealReport>
    )

    private data class Trace(val sample: BiddingTrainingSample, val team: TeamIndex)
    private data class Episode(
        val report: MatchReport,
        val traces: List<Trace>,
        val actions: List<BiddingAction>,
        val entropySum: Double,
        val passProbabilitySum: Double,
        val opportunities: Int
    )

    private val heuristic = BiddingAgent()
    private var episodes = 0
    private val optimizer = BiddingOptimizer(agent.network, valueNetwork, learningRate,
        epochs, minibatchSize, entropyWeight, anchorWeight, Random(random.nextInt()))

    /**
     * Optional imitation warm-up learns sensible starting bids from the existing
     * heuristic. Subsequent on-policy training uses settlement rewards, not labels.
     * No held-out evaluation games are used for updates.
     */
    fun train(matches: Int, batchSize: Int = 16, imitate: Boolean = false): Statistics {
        require(matches > 0 && batchSize > 0)
        val results = mutableListOf<Episode>()
        var completed = 0
        while (completed < matches) {
            val count = min(batchSize, matches - completed)
            val samples = mutableListOf<BiddingTrainingSample>()
            repeat(count) {
                val index = episodes++
                val episode = play(
                    seed = random.nextInt(),
                    forehand = PlayerIndex.entries[index % 4],
                    learnerTeam = TeamIndex.entries[(index / 4) % 2],
                    selfPlay = index % 2 == 0,
                    training = true,
                    imitate = imitate,
                    initialScore = MatchScore()
                )
                for (trace in episode.traces) {
                    samples += trace.sample.copy(outcome = matchReward(episode.report.finalScore, trace.team))
                }
                // Do not retain forward caches for the entire training run.
                results += episode.copy(traces = emptyList())
            }
            optimizer.update(samples, imitate)
            completed += count
        }
        return summarize(results)
    }

    /** Paired match schedules, learned teams swapped; each finishes at >= 21. */
    fun evaluate(matches: Int, seed: Int = 2026, initialScore: MatchScore = MatchScore(), greedy: Boolean = true): Statistics {
        require(matches > 0 && matches % 2 == 0) { "Use a positive even match count for paired schedules" }
        val deals = Random(seed)
        val results = mutableListOf<Episode>()
        repeat(matches / 2) { pair ->
            val deal = deals.nextInt()
            for (team in TeamIndex.entries) {
                results += play(deal, PlayerIndex.entries[pair % 4], team,
                    selfPlay = false, training = false, imitate = false, initialScore = initialScore, greedy = greedy)
            }
        }
        return summarize(results)
    }

    /** Auditable full simulation: settlements, trick counts, score progression, and rotation. */
    fun simulateMatch(
        seed: Int,
        forehand: PlayerIndex = PlayerIndex.A,
        learnerTeam: TeamIndex = TeamIndex.M,
        initialScore: MatchScore = MatchScore()
    ): MatchReport = play(seed, forehand, learnerTeam, selfPlay = false,
        training = false, imitate = false, initialScore = initialScore).report

    private fun play(
        seed: Int,
        forehand: PlayerIndex,
        learnerTeam: TeamIndex,
        selfPlay: Boolean,
        training: Boolean,
        imitate: Boolean,
        initialScore: MatchScore,
        greedy: Boolean = true
    ): Episode {
        require(initialScore.winner == null)
        val schedule = Random(seed)
        var matchScore = initialScore
        var nextForehand = forehand
        val deals = mutableListOf<DealReport>()
        val traces = mutableListOf<Trace>()
        val actions = mutableListOf<BiddingAction>()
        val evaluationRandom = Random(seed xor 0x5EED)
        var entropySum = 0.0
        var passProbabilitySum = 0.0
        var opportunities = 0

        fun choose(observation: BiddingObservation, baseline: () -> BiddingAction): BiddingAction {
            val learner = selfPlay || observation.player.teamIndex == learnerTeam
            if (!learner) return baseline().also { check(it in observation.legalActions) }
            val decision = if (training) agent.sample(observation, greedy = imitate) else
                agent.sample(observation, greedy = greedy, random = evaluationRandom)
            val teacher = baseline()
            val chosen = if (imitate) teacher else decision.action
            check(chosen in observation.legalActions)
            actions += chosen
            if (observation.legalActions.size > 1) {
                opportunities++
                entropySum -= decision.probabilities.filter { it > 0 }.sumOf { it * ln(it) }
                passProbabilitySum += decision.probabilities[BiddingAction.PASS.ordinal]
                if (training) traces += Trace(BiddingTrainingSample(
                    decision.cached.input, observation.legalActions.toList(), chosen,
                    decision.probabilities[chosen.ordinal], optimizer.value(decision.cached.input), teacher
                ), observation.player.teamIndex)
            }
            return chosen
        }

        while (matchScore.winner == null) {
            // Draws have no points and can extend a match. Never invent a winner at a cutoff.
            check(deals.size < 1000) { "Match stalled for 1000 deals; no artificial training reward assigned" }
            // Independent deal seeds keep paired evaluations on the same deck schedule.
            val cardRandom = Random(schedule.nextInt())
            val game = initGame(nextForehand, cardRandom)
            step(game, StateTransfer.InitTransfer)
            val bidding = Bidding(nextForehand)
            var turns = 0
            while (!bidding.completed) {
                check(++turns <= 28) { "Auction did not terminate" }
                val player = bidding.activePlayer!!
                val hand = game.player.first { it.playerIndex == player }.cards.toList()
                val observation = BiddingObservation.auction(hand, player, bidding, matchScore)
                val action = choose(observation) { BiddingAction.from(heuristic.decide(hand, player, bidding)) }
                if (action.counter != null) bidding.counter(player) else bidding.announce(player, action.bid)
            }
            startContractPlay(game, bidding)

            while (game.state == State.RUNNING) {
                val player = game.activePlayer
                // Same decision opportunity as the app's AI: immediately before its card.
                if (legalCounter(game, player.playerIndex) != null) {
                    val observation = BiddingObservation.counter(game, player.playerIndex, bidding, matchScore)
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
            val result = settleContract(game)
            val after = matchScore.award(result.winningTeam, result.points)
            deals += DealReport(nextForehand, matchScore, after, game.contract!!,
                game.calculateScore(), game.calculateTricks(), result)
            matchScore = after
            nextForehand = nextForehand.nextClockwise()
        }
        return Episode(MatchReport(learnerTeam, matchScore.winner!!, matchScore, deals), traces, actions,
            entropySum, passProbabilitySum, opportunities)
    }

    private fun summarize(episodes: List<Episode>) = Statistics(
        episodes.size,
        episodes.sumOf { it.report.deals.size },
        episodes.map { if (it.report.winner == it.report.learnerTeam) 1.0 else 0.0 }.average(),
        episodes.map {
            (it.report.finalScore.points(it.report.learnerTeam) -
                it.report.finalScore.points(it.report.learnerTeam.opponent())).toDouble()
        }.average(),
        episodes.flatMap { it.actions }.groupingBy { it }.eachCount(),
        episodes.groupBy {
            val before = it.report.deals.first().before
            "${before.points(it.report.learnerTeam)}:${before.points(it.report.learnerTeam.opponent())}"
        }.mapValues { (_, results) ->
            results.map { if (it.report.winner == it.report.learnerTeam) 1.0 else 0.0 }.average()
        },
        episodes.sumOf { it.entropySum } / episodes.sumOf { it.opportunities }.coerceAtLeast(1),
        episodes.sumOf { it.passProbabilitySum } / episodes.sumOf { it.opportunities }.coerceAtLeast(1)
    )

    companion object {
        fun matchReward(finalScore: MatchScore, team: TeamIndex): Double {
            val winner = requireNotNull(finalScore.winner) { "No reward until a team reaches 21" }
            return if (winner == team) 1.0 else -1.0
        }

    }
}
