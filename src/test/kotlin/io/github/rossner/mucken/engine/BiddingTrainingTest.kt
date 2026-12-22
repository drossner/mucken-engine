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
        return BiddingObservation.auction(game.activePlayer.cards.toList(), PlayerIndex.A, Bidding(PlayerIndex.A))
    }

    @Test fun `bidding schema is separate and finite`() {
        val features = BiddingFeatureEncoder.encode(observation())
        assertEquals(236, features.size)
        assertEquals(6.0, features.take(24).sum())
        assertTrue(features.all { it.isFinite() })
        assertTrue(RLBiddingAgent.newNetwork(Random(1)).parameterCount() < 15_000)
    }

    @Test fun `legal masks cover overcalls partner counters and late counters`() {
        val hand = observation().hand
        val auction = Bidding(PlayerIndex.A)
        assertEquals(7, BiddingObservation.auction(hand, PlayerIndex.A, auction).legalActions.size)
        auction.announce(PlayerIndex.A, Bid.WENZ)
        val opponent = BiddingObservation.auction(hand, PlayerIndex.B, auction)
        assertFalse(BiddingAction.MUCK in opponent.legalActions)
        assertFalse(BiddingAction.WENZ in opponent.legalActions)
        assertTrue(BiddingAction.KONTRA in opponent.legalActions)
        assertFalse(BiddingAction.RE in opponent.legalActions)
        auction.announce(PlayerIndex.B, null)
        assertFalse(BiddingAction.KONTRA in BiddingObservation.auction(hand, PlayerIndex.C, auction).legalActions)
        auction.announce(PlayerIndex.C, null)
        auction.announce(PlayerIndex.D, null)
        val game = initGame(PlayerIndex.A, Random(1))
        step(game, StateTransfer.InitTransfer)
        startContractPlay(game, auction)
        assertEquals(listOf(BiddingAction.PASS, BiddingAction.KONTRA),
            BiddingObservation.counter(game, PlayerIndex.B, auction).legalActions)
        announceCounter(game, PlayerIndex.B, Counter.KONTRA)
        assertEquals(listOf(BiddingAction.PASS, BiddingAction.RE),
            BiddingObservation.counter(game, PlayerIndex.A, auction).legalActions)
        val player = game.activePlayer
        step(game, StateTransfer.CardTransfer(player.playerIndex, listOf(player.cards.first()), TransferType.INPUT))
        assertEquals(listOf(BiddingAction.PASS),
            BiddingObservation.counter(game, PlayerIndex.A, auction).legalActions)
        assertFailsWith<IllegalArgumentException> { BiddingObservation.auction(hand, PlayerIndex.A, auction) }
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
        val before = BiddingObservation.counter(game, PlayerIndex.B, auction)
        val a = game.player.first { it.playerIndex == PlayerIndex.A }
        val c = game.player.first { it.playerIndex == PlayerIndex.C }
        val swapped = a.cards.toList()
        a.cards.clear()
        a.cards.addAll(c.cards)
        c.cards.clear()
        c.cards.addAll(swapped)
        val after = BiddingObservation.counter(game, PlayerIndex.B, auction)
        assertContentEquals(BiddingFeatureEncoder.encode(before), BiddingFeatureEncoder.encode(after))
        val agent = RLBiddingAgent(RLBiddingAgent.newNetwork(Random(3)))
        assertEquals(agent.decide(before), agent.decide(after))
        announceCounter(game, PlayerIndex.B, Counter.KONTRA)
        assertFalse(BiddingFeatureEncoder.encode(before).contentEquals(
            BiddingFeatureEncoder.encode(BiddingObservation.counter(game, PlayerIndex.B, auction))))
    }

    @Test fun `relative-seat encoding does not depend on absolute seat or team names`() {
        val source = observation().copy(
            contract = GameContract(Bid.WENZ, PlayerIndex.B),
            history = listOf(BidAnnouncement(PlayerIndex.A, null, 1),
                BidAnnouncement(PlayerIndex.B, Bid.WENZ, 1))
        )
        val rotated = source.copy(
            player = PlayerIndex.B,
            forehand = PlayerIndex.B,
            contract = GameContract(Bid.WENZ, PlayerIndex.C),
            history = source.history.map { it.copy(playerIndex = it.playerIndex.nextClockwise()) }
        )
        assertContentEquals(BiddingFeatureEncoder.encode(source), BiddingFeatureEncoder.encode(rotated))
    }

    @Test fun `match-point reward penalizes a failed announcement despite more card points`() {
        val contract = GameContract(Bid.SCHNEIDER_MUCK, PlayerIndex.A).counter(PlayerIndex.B)
        val result = settleContract(contract, mapOf(TeamIndex.M to 80, TeamIndex.D to 40),
            mapOf(TeamIndex.M to 4, TeamIndex.D to 2))
        assertEquals(-8.0, BiddingTrainer.signedPoints(result, TeamIndex.M))
        assertEquals(8.0, BiddingTrainer.signedPoints(result, TeamIndex.D))
        val draw = settleContract(GameContract(), mapOf(TeamIndex.M to 60, TeamIndex.D to 60),
            mapOf(TeamIndex.M to 3, TeamIndex.D to 3))
        assertEquals(0.0, BiddingTrainer.signedPoints(draw, TeamIndex.M))
    }

    @Test fun `seeded dealing and bidding training are reproducible`() {
        fun hands() = initGame(PlayerIndex.C, Random(123)).player.map { it.cards.toList() }
        assertEquals(hands(), hands())
        fun run(): RLBiddingAgent {
            val agent = RLBiddingAgent(RLBiddingAgent.newNetwork(Random(7)), Random(8))
            val before = agent.network.weights1[0].copyOf()
            val stats = BiddingTrainer(agent, random = Random(9)).train(16, 8)
            assertEquals(16, stats.games)
            assertTrue(stats.actions.isNotEmpty())
            assertTrue(stats.meanMatchPointDifference.isFinite())
            assertFalse(before.contentEquals(agent.network.weights1[0]))
            assertEquals(2, agent.network.adamT)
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

    @Test fun `training CLI refuses ambiguous options and overwriting a selected card model`() {
        assertFailsWith<IllegalArgumentException> { main(arrayOf("--unknown", "1")) }
        assertFailsWith<IllegalArgumentException> { main(arrayOf("--games")) }
        assertFailsWith<IllegalArgumentException> { main(arrayOf("--games", "0", "--games", "1")) }
        assertFailsWith<IllegalArgumentException> { main(arrayOf("--games", "0", "--warmup", "1")) }
        assertFailsWith<IllegalArgumentException> {
            main(arrayOf("--random-cards", "--output", "models/rl_muck_model.bin"))
        }
    }
}
