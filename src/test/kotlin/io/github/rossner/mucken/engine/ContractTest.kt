package io.github.rossner.mucken.engine

import io.github.rossner.mucken.engine.agent.BiddingAgent
import io.github.rossner.mucken.engine.agent.rl.FeatureEncoder
import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import io.github.rossner.mucken.engine.agent.rl.Observation
import io.github.rossner.mucken.engine.agent.rl.RLAgent
import io.github.rossner.mucken.engine.functions.*
import io.github.rossner.mucken.engine.model.*
import io.github.rossner.mucken.engine.util.isValidMove
import kotlin.test.*

class ContractTest {
    private fun contract(bid: Bid = Bid.MUCK, counters: Int = 0): GameContract {
        var contract = GameContract(bid, PlayerIndex.A)
        if (counters >= 1) contract = contract.counter(PlayerIndex.B)
        if (counters >= 2) contract = contract.counter(PlayerIndex.C)
        return contract
    }

    private fun result(contract: GameContract, m: Int, mTricks: Int = if (m == 0) 0 else if (m == 120) 6 else 3): ContractResult =
        settleContract(contract, mapOf(TeamIndex.M to m, TeamIndex.D to 120 - m),
            mapOf(TeamIndex.M to mTricks, TeamIndex.D to 6 - mTricks))

    @Test fun `house-rule bid order and points are explicit`() {
        assertEquals(listOf(2, 3, 4, 5, 7, 8), Bid.entries.map { it.points })
        assertEquals(listOf("MUCK", "WENZ", "SCHNEIDER_MUCK", "SCHNEIDER_WENZ", "SCHWARZ_MUCK", "SCHWARZ_WENZ"), Bid.entries.map { it.name })
    }

    @Test fun `all pass is Pflichtmuck and never has automatic bonuses or counters`() {
        val bidding = Bidding(PlayerIndex.C)
        listOf(PlayerIndex.C, PlayerIndex.D, PlayerIndex.A, PlayerIndex.B).forEach { bidding.announce(it, null) }
        assertTrue(bidding.completed)
        val contract = assertNotNull(bidding.contract)
        assertEquals(GameType.PFLICHT_MUCK, contract.gameType)
        assertEquals(1, result(contract, 120).points)
        assertNull(result(contract, 60).winningTeam)
        assertEquals(0, result(contract, 60).points)
        assertTrue(PlayerIndex.entries.all { contract.legalCounter(it, false) == null })
    }

    @Test fun `overcalls reopen a complete clockwise round including earlier passers`() {
        val auction = Bidding(PlayerIndex.A)
        auction.announce(PlayerIndex.A, null)
        auction.announce(PlayerIndex.B, Bid.MUCK)
        auction.announce(PlayerIndex.C, Bid.WENZ)
        assertFailsWith<IllegalArgumentException> { auction.announce(PlayerIndex.D, Bid.MUCK) }
        auction.announce(PlayerIndex.D, null)
        assertEquals(2, auction.round)
        assertEquals(PlayerIndex.A, auction.activePlayer)
        assertTrue(Bid.SCHNEIDER_MUCK in auction.legalBids(PlayerIndex.A))
        auction.announce(PlayerIndex.A, Bid.SCHNEIDER_MUCK)
        auction.announce(PlayerIndex.B, null)
        auction.announce(PlayerIndex.C, null)
        auction.announce(PlayerIndex.D, null)
        assertEquals(3, auction.round)
        repeat(4) { auction.announce(auction.activePlayer!!, null) }
        assertTrue(auction.completed)
        assertEquals(PlayerIndex.A, auction.contract!!.declarer)
        assertEquals(Bid.SCHNEIDER_MUCK, auction.contract!!.bid)
        assertEquals(12, auction.history.size)
        assertEquals(listOf(1, 2, 3), auction.history.map { it.round }.distinct())
    }

    @Test fun `out of turn bids self raises and post-Kontra announcements are rejected`() {
        val auction = Bidding(PlayerIndex.A)
        assertFailsWith<IllegalArgumentException> { auction.announce(PlayerIndex.B, Bid.MUCK) }
        auction.announce(PlayerIndex.A, Bid.WENZ)
        auction.counter(PlayerIndex.B)
        assertTrue(auction.completed)
        assertFailsWith<IllegalArgumentException> { auction.announce(PlayerIndex.C, Bid.SCHWARZ_WENZ) }
        assertEquals(Bid.WENZ, auction.contract!!.bid)
        assertEquals(2, auction.contract!!.multiplier)
    }

    @Test fun `counter permissions enforce teams sequence and own first card`() {
        val contract = contract()
        assertNull(contract.legalCounter(PlayerIndex.A, false))
        assertNull(contract.legalCounter(PlayerIndex.B, true))
        val kontra = contract.counter(PlayerIndex.D)
        assertNull(kontra.legalCounter(PlayerIndex.B, false))
        assertEquals(Counter.RE, kontra.legalCounter(PlayerIndex.C, false))
        val re = kontra.counter(PlayerIndex.C)
        assertEquals(4, re.multiplier)
        assertTrue(PlayerIndex.entries.all { re.legalCounter(it, false) == null })
        assertFailsWith<IllegalArgumentException> { contract.counter(PlayerIndex.B, true) }
    }

    @Test fun `normal ties lose for the obligated team and Kontra Re reverse that obligation`() {
        assertEquals(TeamIndex.D, result(contract(), 60).winningTeam)
        assertEquals(TeamIndex.M, result(contract(counters = 1), 60).winningTeam)
        assertEquals(TeamIndex.D, result(contract(counters = 2), 60).winningTeam)
        assertEquals(2, result(contract(), 60).points)
        assertEquals(4, result(contract(counters = 1), 60).points)
        assertEquals(8, result(contract(counters = 2), 60).points)
        assertEquals(TeamIndex.M, result(contract(), 61).winningTeam)
        assertEquals(TeamIndex.D, result(contract(counters = 1), 59).winningTeam)
    }

    @Test fun `announced Schneider remains the declaring team's goal after Kontra and Re`() {
        for (counters in 0..2) {
            val contract = contract(Bid.SCHNEIDER_MUCK, counters)
            assertEquals(TeamIndex.M, contract.targetTeam)
            assertEquals(TeamIndex.M, result(contract, 90).winningTeam)
            assertEquals(TeamIndex.D, result(contract, 89).winningTeam)
            assertEquals(TeamIndex.D, result(contract, 75).winningTeam)
            assertEquals(4 * (1 shl counters), result(contract, 75).points)
        }
    }

    @Test fun `Schwarz requires all tricks including a zero-point trick`() {
        for (counters in 0..2) {
            val contract = contract(Bid.SCHWARZ_MUCK, counters)
            assertEquals(TeamIndex.M, result(contract, 120, 6).winningTeam)
            val failed = result(contract, 120, 5)
            assertEquals(TeamIndex.D, failed.winningTeam)
            assertEquals(7 * (1 shl counters), failed.points)
        }
    }

    @Test fun `automatic bonuses are cumulative but announced goals are not counted twice`() {
        assertEquals(3, result(contract(), 90).points)
        assertEquals(2, result(contract(), 89).points)
        assertEquals(4, result(contract(), 120).points)
        assertEquals(3, result(contract(), 120, 5).points)
        assertEquals(5, result(contract(Bid.WENZ), 120).points)
        assertEquals(5, result(contract(Bid.SCHNEIDER_MUCK), 120).points)
        assertEquals(4, result(contract(Bid.SCHNEIDER_MUCK), 120, 5).points)
        assertEquals(6, result(contract(Bid.SCHNEIDER_WENZ), 120).points)
        assertEquals(7, result(contract(Bid.SCHWARZ_MUCK), 120).points)
        assertEquals(8, result(contract(Bid.SCHWARZ_WENZ), 120).points)
        assertEquals(8, result(contract(counters = 1), 120).points)
        assertEquals(16, result(contract(counters = 2), 120).points)
    }

    @Test fun `all point totals and counter levels settle without draws in announced games`() {
        for (bid in Bid.entries) for (counters in 0..2) for (points in 0..120) {
            val contract = contract(bid, counters)
            val result = result(contract, points)
            val expected = when (bid.requirement) {
                WinningRequirement.NORMAL -> if (contract.targetTeam == TeamIndex.M) {
                    if (points > 60) TeamIndex.M else TeamIndex.D
                } else if (points < 60) TeamIndex.D else TeamIndex.M
                WinningRequirement.SCHNEIDER -> if (points >= 90) TeamIndex.M else TeamIndex.D
                WinningRequirement.SCHWARZ -> if (points == 120) TeamIndex.M else TeamIndex.D
            }
            assertEquals(expected, result.winningTeam, "$bid, $counters counters, $points points")
            assertTrue(result.points > 0)
            assertEquals(0, result.points % contract.multiplier)
        }
    }

    @Test fun `contract games run entirely in the engine and reject late counters`() {
        val game = initGame(startPlayer = PlayerIndex.A)
        step(game, StateTransfer.InitTransfer)
        val auction = Bidding(PlayerIndex.A)
        auction.announce(PlayerIndex.A, Bid.MUCK)
        repeat(3) { auction.announce(auction.activePlayer!!, null) }
        startContractPlay(game, auction)
        val a = game.activePlayer
        step(game, StateTransfer.CardTransfer(a.playerIndex, listOf(a.cards.first()), TransferType.INPUT))
        assertEquals(Counter.KONTRA, legalCounter(game, PlayerIndex.B))
        announceCounter(game, PlayerIndex.B, Counter.KONTRA)
        assertNull(legalCounter(game, PlayerIndex.A))
        assertEquals(Counter.RE, legalCounter(game, PlayerIndex.C))
        assertFailsWith<IllegalArgumentException> { announceCounter(game, PlayerIndex.A, Counter.RE) }
        announceCounter(game, PlayerIndex.C, Counter.RE)
        assertFailsWith<IllegalArgumentException> { settleContract(game) }
        while (game.state == State.RUNNING) {
            val player = game.activePlayer
            val card = player.cards.first { isValidMove(game, it, player) }
            step(game, StateTransfer.CardTransfer(player.playerIndex, listOf(card), TransferType.INPUT))
        }
        assertEquals(6, game.calculateTricks().values.sum())
        assertTrue(settleContract(game).points in listOf(8, 12, 16))
        assertEquals(120, game.calculateScore().values.sum())
    }

    @Test fun `bidder passes weak hands and recognises genuine Schwarz control`() {
        val agent = BiddingAgent()
        val weak = Color.entries.map { Card(it, Value.NEUN) } + listOf(Card(Color.GRUEN, Value.KOENIG), Card(Color.SCHELLEN, Value.KOENIG))
        assertEquals(null, agent.decide(weak, PlayerIndex.A, Bidding(PlayerIndex.A)).bid)
        val wenz = Color.entries.map { Card(it, Value.UNTER) } + listOf(Card(Color.EICHEL, Value.ASS), Card(Color.GRUEN, Value.ASS))
        assertEquals(Bid.SCHWARZ_WENZ, agent.decide(wenz, PlayerIndex.A, Bidding(PlayerIndex.A)).bid)
        val muck = Color.entries.map { Card(it, Value.OBER) } + listOf(Card(Color.EICHEL, Value.UNTER), Card(Color.GRUEN, Value.UNTER))
        assertEquals(Bid.SCHWARZ_MUCK, agent.decide(muck, PlayerIndex.A, Bidding(PlayerIndex.A)).bid)
        repeat(100) {
            val hand = initGame().activePlayer.cards.toList()
            val auction = Bidding(PlayerIndex.A)
            val decision = agent.decide(hand, PlayerIndex.A, auction)
            assertTrue(decision.bid == null || decision.bid in auction.legalBids(PlayerIndex.A))
            assertEquals(6, hand.toSet().size)
            assertTrue(auction.history.isEmpty())
        }
    }

    @Test fun `existing card-play agents and feature format work with announced goals`() {
        val network = NeuralNetwork(random = kotlin.random.Random(1))
        for (bid in listOf(Bid.SCHNEIDER_MUCK, Bid.SCHWARZ_WENZ)) {
            val game = initGame()
            step(game, StateTransfer.InitTransfer)
            val auction = Bidding(PlayerIndex.C)
            auction.announce(PlayerIndex.C, bid)
            repeat(3) { auction.announce(auction.activePlayer!!, null) }
            startContractPlay(game, auction)
            assertEquals(PlayerIndex.C, game.activePlayer.playerIndex)
            assertEquals(game.contract, game.copy().contract)
            while (game.state == State.RUNNING) {
                val player = game.activePlayer
                assertEquals(243, FeatureEncoder.encode(Observation.fromGame(game, player)).size)
                step(game, RLAgent(player, game, network).doMove())
            }
            assertEquals(120, game.calculateScore().values.sum())
            assertTrue(settleContract(game).points > 0)
        }
    }

    @Test fun `autonomous bidders and standalone card play complete without illegal actions`() {
        val bidder = BiddingAgent()
        repeat(50) {
            val forehand = PlayerIndex.entries[it % 4]
            val game = initGame(startPlayer = forehand)
            step(game, StateTransfer.InitTransfer)
            val auction = Bidding(forehand)
            var declarations = 0
            while (!auction.completed) {
                val index = auction.activePlayer!!
                val hand = game.player.first { it.playerIndex == index }.cards.toList()
                val decision = bidder.decide(hand, index, auction)
                if (decision.counter != null) auction.counter(index)
                else auction.announce(index, decision.bid)
                assertTrue(++declarations <= 28)
            }
            startContractPlay(game, auction)
            while (game.state == State.RUNNING) {
                val player = game.activePlayer
                val counter = bidder.counter(player.cards.toList(), player.playerIndex, game.contract!!)
                if (counter != null && counter == legalCounter(game, player.playerIndex)) {
                    announceCounter(game, player.playerIndex, counter)
                }
                val card = player.cards.first { isValidMove(game, it, player) }
                step(game, StateTransfer.CardTransfer(player.playerIndex, listOf(card), TransferType.INPUT))
            }
            assertTrue(settleContract(game).points >= 0)
            assertEquals(6, game.calculateTricks().values.sum())
        }
    }
}
