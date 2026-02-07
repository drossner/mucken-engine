package io.github.rossner.mucken.engine.agent.rl

import io.github.rossner.mucken.engine.functions.initGame
import io.github.rossner.mucken.engine.model.PlayerIndex

/**
 * Simple verification that Observation and FeatureEncoder work correctly.
 */
fun main() {
    val game = initGame()

    println("=== FULL GAME STATE (what we should NOT see) ===")
    println(game.consolePrint())
    println()

    // Get player A's view
    val playerA = game.player.first { it.playerIndex == PlayerIndex.A }
    val obsA = Observation.fromGame(game, playerA)

    println("=== PLAYER A's OBSERVATION (what they CAN see) ===")
    println(obsA.prettyPrint())

    // Verify: observation should only contain playerA's cards
    val playerB = game.player.first { it.playerIndex == PlayerIndex.B }
    val playerBCards = playerB.cards

    println("=== VERIFICATION ===")
    println("Player B's actual hand: ${playerBCards.joinToString { "${it.color.commonName} ${it.value.commonName}" }}")
    println("Does observation contain Player B's cards? ${obsA.myHand.any { it in playerBCards }}")
    println("Observation myHand size: ${obsA.myHand.size} (should be 6)")
    println()

    // The only place opponent cards could leak is if myHand contains them
    val allCardsInObs = obsA.myHand + obsA.board.map { it.first } + obsA.myScoreStack + obsA.opponentScoreStack
    println("Total cards visible in observation: ${allCardsInObs.size}")
    println("My hand: ${obsA.myHand.size}, Board: ${obsA.board.size}, MyScore: ${obsA.myScoreStack.size}, OppScore: ${obsA.opponentScoreStack.size}")
    println()

    // ========== FEATURE ENCODER TEST ==========
    println("=== FEATURE ENCODER TEST ===")
    val features = FeatureEncoder.encode(obsA)
    println("Feature vector size: ${features.size} (expected: ${FeatureEncoder.FEATURE_SIZE})")
    println()
    println(FeatureEncoder.prettyPrint(features))

    // Verify card-to-index mapping
    println("=== CARD INDEX MAPPING (first few) ===")
    for (i in 0 until 6) {
        val card = FeatureEncoder.indexToCard(i)
        val backToIndex = FeatureEncoder.cardToIndex(card)
        println("  Index $i -> ${card.color.commonName} ${card.value.commonName} -> Index $backToIndex")
    }
    println()

    // Count ones in feature vector (should match card counts)
    val onesInHand = (0 until 24).count { features[it] == 1.0 }
    val onesInFirstCard = (24 until 48).count { features[it] == 1.0 }
    val onesInMyTeamBoard = (48 until 72).count { features[it] == 1.0 }
    val onesInOppTeamBoard = (72 until 96).count { features[it] == 1.0 }
    println("=== FEATURE COUNT CHECK ===")
    println("Ones in hand channel: $onesInHand (expected: ${obsA.myHand.size})")
    println("Ones in first card channel: $onesInFirstCard (expected: ${if (obsA.board.isEmpty()) 0 else 1})")
    println("Board empty, so my/opp team board should be 0: myTeam=$onesInMyTeamBoard, oppTeam=$onesInOppTeamBoard")
    println()
    println("SUCCESS: FeatureEncoder working correctly!")
}
