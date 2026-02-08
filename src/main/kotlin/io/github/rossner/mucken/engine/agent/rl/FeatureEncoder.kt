package io.github.rossner.mucken.engine.agent.rl

import io.github.rossner.mucken.engine.model.Card
import io.github.rossner.mucken.engine.model.Color
import io.github.rossner.mucken.engine.model.PlayerIndex
import io.github.rossner.mucken.engine.model.Value

/**
 * Converts an Observation into a fixed-size feature vector for the neural network.
 *
 * Encoding (243 features total):
 * - 24 for "my hand" (1.0 if I have this card)
 * - 24 for "first card on board" (defines trumpf/color play rules)
 * - 24 for "my team's cards on board" (all cards played by me or teammate)
 * - 24 for "opponent's cards on board" (all cards played by opponents)
 * - 24 for "my team's score stack" (cards my team has won)
 * - 24 for "opponent's score stack" (cards opponent has won)
 * - 1  for "first card played by my team" (1.0=yes, 0.0=no, 0.5=board empty)
 * - 24 for "cards played by me" (all rounds)
 * - 24 for "cards played by my partner" (all rounds)
 * - 24 for "cards played by opponent next" (playerIndex+1 mod 4)
 * - 24 for "cards played by opponent prev" (playerIndex+3 mod 4)
 * - 1  for "my team score / 120" (normalized)
 * - 1  for "opponent team score / 120" (normalized)
 */
object FeatureEncoder {

    const val NUM_CARDS = 24  // 4 colors × 6 values
    const val FEATURE_SIZE = NUM_CARDS * 10 + 3  // 243 features

    /**
     * Convert a card to its unique index (0-23).
     * Index = color.ordinal * 6 + value.ordinal
     */
    fun cardToIndex(card: Card): Int {
        return card.color.ordinal * Value.entries.size + card.value.ordinal
    }

    /**
     * Convert an index back to a card (useful for debugging).
     */
    fun indexToCard(index: Int): Card {
        val colorIndex = index / Value.entries.size
        val valueIndex = index % Value.entries.size
        return Card(Color.entries[colorIndex], Value.entries[valueIndex])
    }

    /**
     * Encode an observation into a feature vector.
     */
    fun encode(observation: Observation): DoubleArray {
        val features = DoubleArray(FEATURE_SIZE)

        // Channel offsets (existing)
        val handOffset = 0
        val firstCardOffset = NUM_CARDS
        val myTeamBoardOffset = NUM_CARDS * 2
        val oppTeamBoardOffset = NUM_CARDS * 3
        val myScoreOffset = NUM_CARDS * 4
        val oppScoreOffset = NUM_CARDS * 5
        val firstCardTeamOffset = NUM_CARDS * 6  // single value at index 144

        // Channel offsets (new)
        val myPlayedOffset = NUM_CARDS * 6 + 1       // 145
        val partnerPlayedOffset = NUM_CARDS * 7 + 1  // 169
        val oppNextPlayedOffset = NUM_CARDS * 8 + 1  // 193
        val oppPrevPlayedOffset = NUM_CARDS * 9 + 1  // 217
        val myTeamScoreOffset = NUM_CARDS * 10 + 1   // 241
        val oppTeamScoreOffset = NUM_CARDS * 10 + 2  // 242

        // 1. Encode my hand
        for (card in observation.myHand) {
            features[handOffset + cardToIndex(card)] = 1.0
        }

        // 2. Encode first card on board (if any)
        if (observation.board.isNotEmpty()) {
            val (firstCard, firstPlayerIndex) = observation.board.first()
            features[firstCardOffset + cardToIndex(firstCard)] = 1.0

            // 7. First card team flag
            val firstPlayerTeam = if (firstPlayerIndex.value % 2 == 0)
                io.github.rossner.mucken.engine.model.TeamIndex.M
            else
                io.github.rossner.mucken.engine.model.TeamIndex.D
            features[firstCardTeamOffset] = if (firstPlayerTeam == observation.myTeam) 1.0 else 0.0
        } else {
            // Board is empty
            features[firstCardTeamOffset] = 0.5
        }

        // 3 & 4. Encode all board cards by team
        for ((card, playerIndex) in observation.board) {
            val cardPlayerTeam = if (playerIndex.value % 2 == 0)
                io.github.rossner.mucken.engine.model.TeamIndex.M
            else
                io.github.rossner.mucken.engine.model.TeamIndex.D

            if (cardPlayerTeam == observation.myTeam) {
                features[myTeamBoardOffset + cardToIndex(card)] = 1.0
            } else {
                features[oppTeamBoardOffset + cardToIndex(card)] = 1.0
            }
        }

        // 5. Encode my team's score stack
        for (card in observation.myScoreStack) {
            features[myScoreOffset + cardToIndex(card)] = 1.0
        }

        // 6. Encode opponent's score stack
        for (card in observation.opponentScoreStack) {
            features[oppScoreOffset + cardToIndex(card)] = 1.0
        }

        // 8-11. Encode per-player play history (relative positions)
        val myIndex = observation.myPlayerIndex.value
        val partnerIndex = (myIndex + 2) % 4
        val oppNextIndex = (myIndex + 1) % 4
        val oppPrevIndex = (myIndex + 3) % 4

        val offsets = mapOf(
            PlayerIndex.entries[myIndex] to myPlayedOffset,
            PlayerIndex.entries[partnerIndex] to partnerPlayedOffset,
            PlayerIndex.entries[oppNextIndex] to oppNextPlayedOffset,
            PlayerIndex.entries[oppPrevIndex] to oppPrevPlayedOffset
        )

        for ((playerIndex, offset) in offsets) {
            val cards = observation.playedCardsByPlayer[playerIndex] ?: emptyList()
            for (card in cards) {
                features[offset + cardToIndex(card)] = 1.0
            }
        }

        // 12-13. Encode team scores (normalized by total points = 120)
        features[myTeamScoreOffset] = observation.myTeamScore / 120.0
        features[oppTeamScoreOffset] = observation.opponentTeamScore / 120.0

        return features
    }

    /**
     * Pretty-print feature vector for debugging.
     */
    fun prettyPrint(features: DoubleArray): String {
        val sb = StringBuilder()
        sb.appendLine("Feature vector (${features.size} values):")

        val channelNames = listOf(
            "My Hand",
            "First Card",
            "My Team Board",
            "Opp Team Board",
            "My Team Score Stack",
            "Opp Team Score Stack"
        )

        for (channel in 0 until 6) {
            val offset = channel * NUM_CARDS
            val activeCards = (0 until NUM_CARDS)
                .filter { features[offset + it] == 1.0 }
                .map { indexToCard(it) }
                .joinToString { "${it.color.commonName} ${it.value.commonName}" }

            sb.appendLine("  ${channelNames[channel]}: ${activeCards.ifEmpty { "(none)" }}")
        }

        val firstCardTeamFlag = features[NUM_CARDS * 6]
        val firstCardTeamStr = when (firstCardTeamFlag) {
            1.0 -> "my team"
            0.0 -> "opponent"
            else -> "board empty"
        }
        sb.appendLine("  First card played by: $firstCardTeamStr")

        val playedChannelNames = listOf("My Played", "Partner Played", "Opp Next Played", "Opp Prev Played")
        for (channel in 0 until 4) {
            val offset = NUM_CARDS * (6 + channel) + 1
            val activeCards = (0 until NUM_CARDS)
                .filter { features[offset + it] == 1.0 }
                .map { indexToCard(it) }
                .joinToString { "${it.color.commonName} ${it.value.commonName}" }

            sb.appendLine("  ${playedChannelNames[channel]}: ${activeCards.ifEmpty { "(none)" }}")
        }

        sb.appendLine("  My Team Score: ${String.format("%.0f", features[NUM_CARDS * 10 + 1] * 120)}/120")
        sb.appendLine("  Opp Team Score: ${String.format("%.0f", features[NUM_CARDS * 10 + 2] * 120)}/120")

        return sb.toString()
    }
}
