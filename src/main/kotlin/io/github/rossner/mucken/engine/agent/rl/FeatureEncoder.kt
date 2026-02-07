package io.github.rossner.mucken.engine.agent.rl

import io.github.rossner.mucken.engine.model.Card
import io.github.rossner.mucken.engine.model.Color
import io.github.rossner.mucken.engine.model.Value

/**
 * Converts an Observation into a fixed-size feature vector for the neural network.
 *
 * Encoding (145 features total):
 * - 24 for "my hand" (1.0 if I have this card)
 * - 24 for "first card on board" (defines trumpf/color play rules)
 * - 24 for "my team's cards on board" (all cards played by me or teammate)
 * - 24 for "opponent's cards on board" (all cards played by opponents)
 * - 24 for "my team's score stack" (cards my team has won)
 * - 24 for "opponent's score stack" (cards opponent has won)
 * - 1  for "first card played by my team" (1.0=yes, 0.0=no, 0.5=board empty)
 */
object FeatureEncoder {

    const val NUM_CARDS = 24  // 4 colors × 6 values
    const val FEATURE_SIZE = NUM_CARDS * 6 + 1  // 145 features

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

        // Channel offsets
        val handOffset = 0
        val firstCardOffset = NUM_CARDS
        val myTeamBoardOffset = NUM_CARDS * 2
        val oppTeamBoardOffset = NUM_CARDS * 3
        val myScoreOffset = NUM_CARDS * 4
        val oppScoreOffset = NUM_CARDS * 5
        val firstCardTeamOffset = NUM_CARDS * 6  // single value at index 144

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
            "My Team Score",
            "Opp Team Score"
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

        return sb.toString()
    }
}
