package io.github.rossner.mucken.engine.agent

import io.github.rossner.mucken.engine.model.*
import io.github.rossner.mucken.engine.util.isCardTrumpf

data class BiddingDecision(val bid: Bid? = null, val counter: Counter? = null)

/**
 * Conservative, model-free bidder. Its entire input is a private hand and public
 * declarations; it cannot inspect opponents or the partner's cards. Thresholds
 * are heuristics, not calibrated winning probabilities.
 */
class BiddingAgent {
    fun decide(hand: List<Card>, player: PlayerIndex, bidding: Bidding): BiddingDecision {
        require(hand.size == 6 && hand.toSet().size == 6)
        require(!bidding.completed && bidding.activePlayer == player)
        val contract = bidding.contract
        val bid = bidding.legalBids(player).lastOrNull {
            safe(hand, it) && (contract?.declaringTeam != player.teamIndex ||
                it.requirement.ordinal > contract.bid!!.requirement.ordinal)
        }
        if (bid != null) return BiddingDecision(bid = bid)
        return BiddingDecision(counter = contract?.let { counter(hand, player, it) })
    }

    fun counter(hand: List<Card>, player: PlayerIndex, contract: GameContract): Counter? {
        val allowed = contract.legalCounter(player, hand.size != 6) ?: return null
        val strength = strength(hand, contract.gameType)
        val threshold = when (contract.bid!!.requirement) {
            WinningRequirement.NORMAL -> if (allowed == Counter.RE) 3.8 else 4.0
            WinningRequirement.SCHNEIDER -> if (allowed == Counter.RE) 4.8 else 2.8
            WinningRequirement.SCHWARZ -> if (allowed == Counter.RE) Double.POSITIVE_INFINITY else 2.0
        }
        return allowed.takeIf { strength >= threshold || (allowed == Counter.RE && guaranteesSchwarz(hand, contract.gameType)) }
    }

    fun safe(hand: List<Card>, bid: Bid): Boolean = when (bid.requirement) {
        WinningRequirement.NORMAL -> strength(hand, bid.gameType) >= 2.5
        WinningRequirement.SCHNEIDER -> strength(hand, bid.gameType) >= 4.8 && topTrumps(hand, bid.gameType) >= 2
        WinningRequirement.SCHWARZ -> guaranteesSchwarz(hand, bid.gameType)
    }

    fun strength(hand: List<Card>, type: GameType): Double {
        val trumps = hand.count { isCardTrumpf(it, type) }
        val top = topTrumps(hand, type)
        val aces = hand.count { it.value == Value.ASS && !isCardTrumpf(it, type) }
        val guardedTens = hand.count { it.value == Value.ZEHN && !isCardTrumpf(it, type) && Card(it.color, Value.ASS) in hand }
        return top * 1.1 + (trumps - top) * .35 + aces * .7 + guardedTens * .2
    }

    private fun trumpOrder(type: GameType) = Color.entries.flatMap { c -> Value.entries.map { Card(c, it) } }
        .filter { isCardTrumpf(it, type) }
        .sortedWith(compareByDescending<Card> { it.value.trumpfStrength }.thenByDescending { it.color.stength })

    private fun topTrumps(hand: List<Card>, type: GameType) = trumpOrder(type).takeWhile { it in hand }.size

    private fun guaranteesSchwarz(hand: List<Card>, type: GameType): Boolean {
        if (topTrumps(hand, type) == 6) return true
        if (!hand.containsAll(trumpOrder(type))) return false
        // All trumps plus top, uninterrupted suit sequences (e.g. all four
        // Unter + two aces, or one ace/ten pair) can control all six tricks.
        return hand.filterNot { isCardTrumpf(it, type) }.all { card ->
            Value.entries.filter { it.stength > card.value.stength }
                .map { Card(card.color, it) }.filterNot { isCardTrumpf(it, type) }.all { it in hand }
        }
    }
}
