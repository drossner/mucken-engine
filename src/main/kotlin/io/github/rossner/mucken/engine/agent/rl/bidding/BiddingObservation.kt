package io.github.rossner.mucken.engine.agent.rl.bidding

import io.github.rossner.mucken.engine.agent.BiddingDecision
import io.github.rossner.mucken.engine.agent.rl.FeatureEncoder
import io.github.rossner.mucken.engine.functions.legalCounter
import io.github.rossner.mucken.engine.model.*

/** Stable action order. PASS also means declining a counter. */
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
    val board: List<Card>,
    val matchScore: MatchScore,
    val legalActions: List<BiddingAction>
) {
    init {
        require(hand.size <= 6 && hand.distinct().size == hand.size)
        require(legalActions.isNotEmpty() && BiddingAction.PASS in legalActions)
        require(legalActions.distinct().size == legalActions.size)
        require(matchScore.winner == null) { "Do not bid after the match is won" }
    }

    companion object {
        fun auction(hand: List<Card>, player: PlayerIndex, bidding: Bidding, matchScore: MatchScore): BiddingObservation {
            require(!bidding.completed && bidding.activePlayer == player)
            require(hand.size == 6)
            val actions = listOf(BiddingAction.PASS) +
                bidding.legalBids(player).map { bid -> BiddingAction.entries.first { it.bid == bid } } +
                listOfNotNull(bidding.contract?.legalCounter(player, false)?.let { counter ->
                    BiddingAction.entries.first { it.counter == counter }
                })
            return BiddingObservation(hand.toList(), player, bidding.forehand, bidding.contract,
                bidding.history, bidding.round, false, emptyList(), matchScore, actions)
        }

        /** Extract only this player's hand and public state; other hands are never read. */
        fun counter(game: Game, player: PlayerIndex, bidding: Bidding, matchScore: MatchScore): BiddingObservation {
            require(game.state == State.RUNNING && bidding.completed)
            val hand = game.player.first { it.playerIndex == player }.cards.toList()
            val actions = listOf(BiddingAction.PASS) + listOfNotNull(legalCounter(game, player)?.let { counter ->
                BiddingAction.entries.first { it.counter == counter }
            })
            return BiddingObservation(hand, player, bidding.forehand, game.contract, bidding.history,
                bidding.round, true, game.board.cards.map { it.first }, matchScore, actions)
        }
    }
}

/**
 * Bidding schema v2: 79 auction/match features + 24 first-trick card indicators.
 * No card-score inputs, duplicate play history, or legal-mask inputs.
 */
object BiddingFeatureEncoder {
    const val FEATURE_SIZE = 103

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
        // Latest declaration (including PASS) by each seat; uncalled seats stay zero.
        observation.history.groupBy { it.playerIndex }.forEach { (player, calls) ->
            features[offset + seat(player) * 7 + (calls.last().bid?.ordinal?.plus(1) ?: 0)] = 1.0
        }
        offset += 28
        observation.contract?.counters?.forEach {
            features[offset + it.counter.ordinal * 4 + seat(it.playerIndex)] = 1.0
        }
        offset += 8
        cards(observation.board, offset)
        offset += 24
        features[offset++] = if (observation.duringPlay) 1.0 else 0.0
        features[offset++] = observation.round / 8.0
        features[offset++] = observation.matchScore.points(observation.player.teamIndex) / MatchScore.TARGET.toDouble()
        features[offset++] = observation.matchScore.points(observation.player.teamIndex.opponent()) / MatchScore.TARGET.toDouble()
        check(offset == FEATURE_SIZE)
        return features
    }
}
