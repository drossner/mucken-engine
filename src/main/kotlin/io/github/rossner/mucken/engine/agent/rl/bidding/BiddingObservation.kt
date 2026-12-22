package io.github.rossner.mucken.engine.agent.rl.bidding

import io.github.rossner.mucken.engine.agent.BiddingDecision
import io.github.rossner.mucken.engine.agent.rl.FeatureEncoder
import io.github.rossner.mucken.engine.functions.legalCounter
import io.github.rossner.mucken.engine.model.*

/** Stable action order for bidding checkpoint schema v1. PASS also means declining a counter. */
enum class BiddingAction(val bid: Bid? = null, val counter: Counter? = null) {
    PASS,
    MUCK(Bid.MUCK),
    WENZ(Bid.WENZ),
    SCHNEIDER_MUCK(Bid.SCHNEIDER_MUCK),
    SCHNEIDER_WENZ(Bid.SCHNEIDER_WENZ),
    SCHWARZ_MUCK(Bid.SCHWARZ_MUCK),
    SCHWARZ_WENZ(Bid.SCHWARZ_WENZ),
    KONTRA(counter = Counter.KONTRA),
    RE(counter = Counter.RE);

    fun decision() = BiddingDecision(bid, counter)

    companion object {
        fun from(decision: BiddingDecision): BiddingAction {
            require(decision.bid == null || decision.counter == null)
            return entries.first { it.bid == decision.bid && it.counter == decision.counter }
        }
    }
}

/**
 * Private hand and public information only. No Game/Player reference reaches the policy.
 * Seat features are relative: self, next opponent, partner, previous opponent.
 */
data class BiddingObservation(
    val hand: List<Card>,
    val player: PlayerIndex,
    val forehand: PlayerIndex,
    val contract: GameContract?,
    val history: List<BidAnnouncement>,
    val round: Int,
    val duringPlay: Boolean,
    val playedCards: Map<PlayerIndex, List<Card>>,
    val board: List<Card>,
    val scores: Map<TeamIndex, Int>,
    val legalActions: List<BiddingAction>
) {
    init {
        require(hand.size <= 6 && hand.distinct().size == hand.size)
        require(legalActions.isNotEmpty() && BiddingAction.PASS in legalActions)
        require(legalActions.distinct().size == legalActions.size)
    }

    companion object {
        fun auction(hand: List<Card>, player: PlayerIndex, bidding: Bidding): BiddingObservation {
            require(!bidding.completed && bidding.activePlayer == player)
            require(hand.size == 6)
            val actions = listOf(BiddingAction.PASS) +
                bidding.legalBids(player).map { bid -> BiddingAction.entries.first { it.bid == bid } } +
                listOfNotNull(bidding.contract?.legalCounter(player, false)?.let { counter ->
                    BiddingAction.entries.first { it.counter == counter }
                })
            return BiddingObservation(hand.toList(), player, bidding.forehand, bidding.contract,
                bidding.history, bidding.round, false, emptyMap(), emptyList(), emptyMap(), actions)
        }

        /** Extract only this player's hand and public state; other hands are never read. */
        fun counter(game: Game, player: PlayerIndex, bidding: Bidding): BiddingObservation {
            require(game.state == State.RUNNING && bidding.completed)
            val hand = game.player.first { it.playerIndex == player }.cards.toList()
            val actions = listOf(BiddingAction.PASS) + listOfNotNull(legalCounter(game, player)?.let { counter ->
                BiddingAction.entries.first { it.counter == counter }
            })
            return BiddingObservation(hand, player, bidding.forehand, game.contract, bidding.history,
                bidding.round, true, game.playHistory.mapValues { it.value.toList() },
                game.board.cards.map { it.first }, game.calculateScore(), actions)
        }
    }
}

/** Bidding schema v1: 236 features, independent of the existing 243 card-play features. */
object BiddingFeatureEncoder {
    const val FEATURE_SIZE = 236

    fun encode(observation: BiddingObservation): DoubleArray {
        val features = DoubleArray(FEATURE_SIZE)
        var offset = 0
        fun seat(player: PlayerIndex) = (player.value - observation.player.value + 4) % 4
        fun cards(cards: List<Card>, start: Int) {
            cards.forEach { features[start + FeatureEncoder.cardToIndex(it)] = 1.0 }
        }

        cards(observation.hand, offset)
        offset += 24
        features[offset + (observation.contract?.bid?.ordinal?.plus(1) ?: 0)] = 1.0
        offset += 7
        observation.contract?.declarer?.let { features[offset + seat(it)] = 1.0 }
        offset += 4
        features[offset + seat(observation.forehand)] = 1.0
        offset += 4
        // Latest declaration (including PASS) by each seat, plus all bids ever made.
        observation.history.groupBy { it.playerIndex }.forEach { (player, calls) ->
            features[offset + seat(player) * 7 + (calls.last().bid?.ordinal?.plus(1) ?: 0)] = 1.0
        }
        offset += 28
        observation.history.forEach { call ->
            call.bid?.let { features[offset + seat(call.playerIndex) * 6 + it.ordinal] = 1.0 }
        }
        offset += 24
        observation.history.filter { it.bid == null }.forEach { features[offset + seat(it.playerIndex)] = 1.0 }
        offset += 4
        observation.contract?.counters?.forEach {
            features[offset + it.counter.ordinal * 4 + seat(it.playerIndex)] = 1.0
        }
        offset += 8
        observation.playedCards.forEach { (player, played) -> cards(played, offset + seat(player) * 24) }
        offset += 96
        cards(observation.board, offset)
        offset += 24
        features[offset++] = (observation.scores[observation.player.teamIndex] ?: 0) / 120.0
        features[offset++] = (observation.scores[observation.player.teamIndex.opponent()] ?: 0) / 120.0
        features[offset++] = if (observation.duringPlay) 1.0 else 0.0
        features[offset++] = observation.round / 8.0
        observation.legalActions.forEach { features[offset + it.ordinal] = 1.0 }
        offset += BiddingAction.entries.size
        check(offset == FEATURE_SIZE)
        return features
    }
}
