package io.github.rossner.mucken.engine

import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import io.github.rossner.mucken.engine.agent.rl.bidding.*
import io.github.rossner.mucken.engine.functions.*
import io.github.rossner.mucken.engine.model.*
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.*

class BiddingTrainingTest {
    private fun observation(): BiddingObservation {
        val game = initGame(PlayerIndex.A, Random(1))
        return BiddingObservation.auction(game.activePlayer.cards.toList(), PlayerIndex.A, Bidding(PlayerIndex.A), MatchScore())
    }

    @Test fun `bidding schema is separate and finite`() {
        val features = BiddingFeatureEncoder.encode(observation())
        assertEquals(103, features.size)
        assertEquals(6.0, features.take(24).sum())
        assertTrue(features.all { it.isFinite() })
        assertEquals(4009, RLBiddingAgent.newNetwork(Random(1)).parameterCount())
    }

    @Test fun `legal masks cover overcalls partner counters and late counters`() {
        val hand = observation().hand
        val auction = Bidding(PlayerIndex.A)
        val score = MatchScore()
        assertEquals(7, BiddingObservation.auction(hand, PlayerIndex.A, auction, score).legalActions.size)
        auction.announce(PlayerIndex.A, Bid.WENZ)
        val opponent = BiddingObservation.auction(hand, PlayerIndex.B, auction, score)
        assertFalse(BiddingAction.MUCK in opponent.legalActions)
        assertFalse(BiddingAction.WENZ in opponent.legalActions)
        assertTrue(BiddingAction.KONTRA in opponent.legalActions)
        assertFalse(BiddingAction.RE in opponent.legalActions)
        auction.announce(PlayerIndex.B, null)
        assertFalse(BiddingAction.KONTRA in BiddingObservation.auction(hand, PlayerIndex.C, auction, score).legalActions)
        auction.announce(PlayerIndex.C, null)
        auction.announce(PlayerIndex.D, null)
        val game = initGame(PlayerIndex.A, Random(1))
        step(game, StateTransfer.InitTransfer)
        startContractPlay(game, auction)
        assertEquals(listOf(BiddingAction.PASS, BiddingAction.KONTRA),
            BiddingObservation.counter(game, PlayerIndex.B, auction, score).legalActions)
        announceCounter(game, PlayerIndex.B, Counter.KONTRA)
        assertEquals(listOf(BiddingAction.PASS, BiddingAction.RE),
            BiddingObservation.counter(game, PlayerIndex.A, auction, score).legalActions)
        val player = game.activePlayer
        step(game, StateTransfer.CardTransfer(player.playerIndex, listOf(player.cards.first()), TransferType.INPUT))
        assertEquals(listOf(BiddingAction.PASS),
            BiddingObservation.counter(game, PlayerIndex.A, auction, score).legalActions)
        assertFailsWith<IllegalArgumentException> { BiddingObservation.auction(hand, PlayerIndex.A, auction, score) }
    }

    @Test fun `policy cannot select masked actions even with overwhelming illegal logits`() {
        val network = RLBiddingAgent.newNetwork(Random(1))
        network.biases3[BiddingAction.SCHWARZ_WENZ.ordinal] = 10000.0
        val agent = RLBiddingAgent(network, Random(2))
        val observation = observation().copy(legalActions = listOf(BiddingAction.PASS, BiddingAction.KONTRA))
        repeat(100) {
            val decision = agent.sample(observation)
            assertTrue(decision.action in observation.legalActions)
            assertEquals(0.0, decision.probabilities[BiddingAction.SCHWARZ_WENZ.ordinal])
            assertEquals(1.0, decision.probabilities.sum(), 1e-12)
        }
        assertTrue(agent.decide(observation) in observation.legalActions)
    }

    @Test fun `changing unseen cards cannot change counter features or decisions`() {
        val game = initGame(PlayerIndex.A, Random(9))
        step(game, StateTransfer.InitTransfer)
        val auction = Bidding(PlayerIndex.A)
        auction.announce(PlayerIndex.A, Bid.MUCK)
        repeat(3) { auction.announce(auction.activePlayer!!, null) }
        startContractPlay(game, auction)
        val before = BiddingObservation.counter(game, PlayerIndex.B, auction, MatchScore(20, 10))
        val a = game.player.first { it.playerIndex == PlayerIndex.A }
        val c = game.player.first { it.playerIndex == PlayerIndex.C }
        val swapped = a.cards.toList()
        a.cards.clear()
        a.cards.addAll(c.cards)
        c.cards.clear()
        c.cards.addAll(swapped)
        val after = BiddingObservation.counter(game, PlayerIndex.B, auction, MatchScore(20, 10))
        assertContentEquals(BiddingFeatureEncoder.encode(before), BiddingFeatureEncoder.encode(after))
        val agent = RLBiddingAgent(RLBiddingAgent.newNetwork(Random(3)))
        assertEquals(agent.decide(before), agent.decide(after))
        announceCounter(game, PlayerIndex.B, Counter.KONTRA)
        assertFalse(BiddingFeatureEncoder.encode(before).contentEquals(
            BiddingFeatureEncoder.encode(BiddingObservation.counter(game, PlayerIndex.B, auction, MatchScore(20, 10)))))
    }

    @Test fun `relative-seat encoding does not depend on absolute seat or team names`() {
        val source = observation().copy(
            contract = GameContract(Bid.WENZ, PlayerIndex.B),
            matchScore = MatchScore(20, 3),
            history = listOf(BidAnnouncement(PlayerIndex.A, null, 1),
                BidAnnouncement(PlayerIndex.B, Bid.WENZ, 1))
        )
        val rotated = source.copy(
            player = PlayerIndex.B,
            forehand = PlayerIndex.B,
            contract = GameContract(Bid.WENZ, PlayerIndex.C),
            matchScore = MatchScore(3, 20),
            history = source.history.map { it.copy(playerIndex = it.playerIndex.nextClockwise()) }
        )
        assertContentEquals(BiddingFeatureEncoder.encode(source), BiddingFeatureEncoder.encode(rotated))
    }

    @Test fun `failed announcement can lose the match despite more card points`() {
        val contract = GameContract(Bid.SCHNEIDER_MUCK, PlayerIndex.A).counter(PlayerIndex.B)
        val result = settleContract(contract, mapOf(TeamIndex.M to 80, TeamIndex.D to 40),
            mapOf(TeamIndex.M to 4, TeamIndex.D to 2))
        val finalScore = MatchScore(20, 19).award(result.winningTeam, result.points)
        assertEquals(MatchScore(20, 27), finalScore)
        assertEquals(-1.0, BiddingTrainer.matchReward(finalScore, TeamIndex.M))
        assertEquals(1.0, BiddingTrainer.matchReward(finalScore, TeamIndex.D))
        val draw = settleContract(GameContract(), mapOf(TeamIndex.M to 60, TeamIndex.D to 60),
            mapOf(TeamIndex.M to 3, TeamIndex.D to 3))
        assertEquals(MatchScore(20, 20), MatchScore(20, 20).award(draw.winningTeam, draw.points))
        assertFailsWith<IllegalArgumentException> { BiddingTrainer.matchReward(MatchScore(20, 20), TeamIndex.M) }
    }

    @Test fun `seeded dealing and bidding training are reproducible`() {
        fun hands() = initGame(PlayerIndex.C, Random(123)).player.map { it.cards.toList() }
        assertEquals(hands(), hands())
        fun run(): RLBiddingAgent {
            val agent = RLBiddingAgent(RLBiddingAgent.newNetwork(Random(7)), Random(8))
            val before = agent.network.weights1[0].copyOf()
            val stats = BiddingTrainer(agent, random = Random(9)).train(16, 8)
            assertEquals(16, stats.matches)
            assertTrue(stats.deals >= stats.matches)
            assertTrue(stats.actions.isNotEmpty())
            assertTrue(stats.meanFinalPointDifference.isFinite())
            assertFalse(before.contentEquals(agent.network.weights1[0]))
            assertTrue(agent.network.adamT > 0)
            return agent
        }
        val first = run()
        val second = run()
        assertContentEquals(first.network.weights1[0], second.network.weights1[0])
        assertContentEquals(first.network.biases3, second.network.biases3)
    }

    @Test fun `imitation and evaluation run with frozen existing card networks`() {
        val cards = NeuralNetwork(random = Random(22))
        val before = cards.weights1[0].copyOf()
        val agent = RLBiddingAgent(RLBiddingAgent.newNetwork(Random(1)), Random(2))
        val trainer = BiddingTrainer(agent, mapOf(GameType.MUCK to cards, GameType.WENZ to cards), random = Random(3))
        trainer.train(8, 4, imitate = true)
        trainer.train(8, 4)
        val adamT = agent.network.adamT
        val policyBefore = agent.network.biases3.copyOf()
        val first = trainer.evaluate(8, seed = 99)
        assertEquals(first, trainer.evaluate(8, seed = 99))
        val sampled = trainer.evaluate(8, seed = 99, greedy = false)
        assertEquals(sampled, trainer.evaluate(8, seed = 99, greedy = false))
        assertTrue(sampled.meanEntropy.isFinite())
        assertTrue(sampled.meanPassProbability in 0.0..1.0)
        assertEquals(adamT, agent.network.adamT)
        assertContentEquals(policyBefore, agent.network.biases3)
        assertContentEquals(before, cards.weights1[0])
        assertEquals(0, cards.adamT)
        assertFailsWith<IllegalArgumentException> { trainer.evaluate(3) }
    }

    @Test fun `bidding checkpoints round-trip and resume the full Adam state`() {
        val file = Files.createTempFile("mucken-bidding-test-", ".bin").toFile()
        try {
            val agent = RLBiddingAgent(RLBiddingAgent.newNetwork(Random(2)), Random(3))
            BiddingTrainer(agent, random = Random(4)).train(8, 4)
            agent.save(file.path)
            val restored = RLBiddingAgent.load(file.path, Random(5))
            assertEquals(agent.network.adamT, restored.network.adamT)
            val input = observation()
            assertContentEquals(agent.sample(input, greedy = true).probabilities,
                restored.sample(input, greedy = true).probabilities)
            // Same next gradient must produce identical updates, not just identical logits.
            for (policy in listOf(agent, restored)) {
                val decision = policy.sample(input, greedy = true)
                policy.network.applyGradients(policy.network.backward(decision.cached,
                    decision.action.ordinal, 0.5, decision.probabilities))
            }
            agent.save(file.path)
            val expected = file.readBytes()
            restored.save(file.path)
            assertContentEquals(expected, file.readBytes())
            assertFailsWith<IllegalArgumentException> { NeuralNetwork().load(file.path) }
            NeuralNetwork(random = Random(1)).save(file.path)
            assertFailsWith<IllegalArgumentException> { RLBiddingAgent.load(file.path) }
        } finally {
            file.delete()
        }
    }

    @Test fun `sampled evaluation does not alter the subsequent training random stream`() {
        fun run(evaluate: Boolean): ByteArray {
            val agent = RLBiddingAgent(RLBiddingAgent.newNetwork(Random(7)), Random(8))
            val trainer = BiddingTrainer(agent, random = Random(9))
            if (evaluate) trainer.evaluate(4, seed = 17, greedy = false)
            trainer.train(4, 4)
            val file = Files.createTempFile("mucken-evaluation-rng-", ".bin").toFile()
            return try {
                agent.save(file.path)
                file.readBytes()
            } finally {
                file.delete()
            }
        }
        assertContentEquals(run(false), run(true))
    }

    @Test fun `critic checkpoint resumes values and Adam updates`() {
        val network = BiddingOptimizer.newValueNetwork(Random(3))
        val cached = network.forwardWithCache(BiddingFeatureEncoder.encode(observation()))
        network.applyGradients(network.backwardLogits(cached, doubleArrayOf(-0.5)))
        val file = Files.createTempFile("mucken-bidding-value-", ".bin").toFile()
        try {
            network.save(file.path)
            val restored = BiddingOptimizer.newValueNetwork(Random(4)).also { it.load(file.path) }
            assertEquals(network.adamT, restored.adamT)
            for (critic in listOf(network, restored)) {
                val next = critic.forwardWithCache(cached.input)
                critic.applyGradients(critic.backwardLogits(next, doubleArrayOf(0.25)))
            }
            network.save(file.path)
            val expected = file.readBytes()
            restored.save(file.path)
            assertContentEquals(expected, file.readBytes())
        } finally {
            file.delete()
        }
    }

    @Test fun `training CLI refuses ambiguous options and overwriting a selected card model`() {
        assertFailsWith<IllegalArgumentException> { main(arrayOf("--unknown", "1")) }
        assertFailsWith<IllegalArgumentException> { main(arrayOf("--matches")) }
        assertFailsWith<IllegalArgumentException> { main(arrayOf("--matches", "0", "--matches", "1")) }
        assertFailsWith<IllegalArgumentException> { main(arrayOf("--matches", "0", "--warmup", "1")) }
        assertFailsWith<IllegalArgumentException> { main(arrayOf("--games", "1")) }
        assertFailsWith<IllegalArgumentException> { main(arrayOf("--eval-score", "21:0")) }
        assertFailsWith<IllegalArgumentException> {
            main(arrayOf("--random-cards", "--output", "models/rl_muck_model.bin"))
        }
    }

    @Test fun `match score respects exact threshold overshoots draws and finality`() {
        assertEquals(TeamIndex.M, MatchScore(20, 19).award(TeamIndex.M, 1).winner)
        assertEquals(TeamIndex.D, MatchScore(20, 19).award(TeamIndex.D, 32).winner)
        assertNull(MatchScore(20, 20).winner)
        assertEquals(1.0, BiddingTrainer.matchReward(MatchScore(21, 20), TeamIndex.M))
        assertEquals(1.0, BiddingTrainer.matchReward(MatchScore(52, 20), TeamIndex.M))
        assertFailsWith<IllegalArgumentException> { MatchScore(21, 20).award(TeamIndex.D, 1) }
        assertFailsWith<IllegalArgumentException> { MatchScore(21, 21) }
        assertFailsWith<IllegalArgumentException> { MatchScore(-1, 0) }
        assertFailsWith<IllegalArgumentException> { MatchScore().award(null, 1) }
        assertFailsWith<IllegalArgumentException> { observation().copy(matchScore = MatchScore(21, 0)) }
    }

    @Test fun `same hand can lead to different decisions at different match scores`() {
        val network = RLBiddingAgent.newNetwork(Random(1))
        for (matrix in listOf(network.weights1, network.weights2, network.weights3)) {
            matrix.forEach { it.fill(0.0) }
        }
        // A small explicit policy demonstrates that both score inputs reach the output.
        network.weights1[0][BiddingFeatureEncoder.FEATURE_SIZE - 2] = 1.0
        network.weights1[1][BiddingFeatureEncoder.FEATURE_SIZE - 1] = 1.0
        network.weights2[0][0] = 1.0
        network.weights2[1][1] = 1.0
        network.weights3[BiddingAction.PASS.ordinal][0] = 1.0
        network.weights3[BiddingAction.MUCK.ordinal][1] = 1.0
        val agent = RLBiddingAgent(network)
        val sameHand = observation()
        assertEquals(BiddingAction.PASS, agent.decide(sameHand.copy(matchScore = MatchScore(20, 10))))
        assertEquals(BiddingAction.MUCK, agent.decide(sameHand.copy(matchScore = MatchScore(10, 20))))
        // Masking is still applied, but no longer wastes input features.
        assertContentEquals(BiddingFeatureEncoder.encode(sameHand),
            BiddingFeatureEncoder.encode(sameHand.copy(legalActions = listOf(BiddingAction.PASS))))
    }

    @Test fun `complete match plays every trick carries scores rotates forehand and stops at 21`() {
        val agent = RLBiddingAgent(RLBiddingAgent.newNetwork(Random(1)))
        agent.network.biases3[BiddingAction.PASS.ordinal] = 1000.0
        val trainer = BiddingTrainer(agent)
        val report = trainer.simulateMatch(seed = 55, forehand = PlayerIndex.D)
        assertTrue(report.deals.size > 1)
        assertEquals(MatchScore(), report.deals.first().before)
        report.deals.forEachIndexed { index, deal ->
            assertEquals(PlayerIndex.entries[(3 + index) % 4], deal.forehand)
            assertEquals(120, deal.cardScores.values.sum())
            assertEquals(6, deal.tricks.values.sum())
            assertEquals(deal.before.award(deal.settlement.winningTeam, deal.settlement.points), deal.after)
            assertNull(deal.before.winner)
            if (index > 0) assertEquals(report.deals[index - 1].after, deal.before)
            if (index < report.deals.lastIndex) assertNull(deal.after.winner)
        }
        assertEquals(report.deals.last().after, report.finalScore)
        assertEquals(report.winner, report.finalScore.winner)
        assertTrue(report.finalScore.points(report.winner) >= 21)
        val endgame = trainer.simulateMatch(seed = 55, initialScore = MatchScore(20, 20))
        // At 20:20 any decisive deal must win the entire match, even Pflichtmuck.
        assertTrue(endgame.deals.dropLast(1).all { it.settlement.winningTeam == null })
        assertEquals(MatchScore(20, 20), endgame.deals.first().before)
        assertFailsWith<IllegalArgumentException> {
            trainer.simulateMatch(seed = 55, initialScore = MatchScore(21, 0))
        }
    }

    @Test fun `old score-blind bidding checkpoints are rejected without modifying them`() {
        val file = Files.createTempFile("mucken-bidding-v1-test-", ".bin").toFile()
        try {
            NeuralNetwork(inputSize = 236, hidden1Size = 48, hidden2Size = 24, outputSize = 9).save(file.path)
            val before = file.readBytes()
            assertFailsWith<IllegalArgumentException> { RLBiddingAgent.load(file.path) }
            assertContentEquals(before, file.readBytes())
        } finally {
            file.delete()
        }
    }
}
