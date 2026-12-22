package io.github.rossner.mucken.engine

import io.github.rossner.mucken.engine.exceptions.InvalidStateTransfer
import io.github.rossner.mucken.engine.functions.initGame
import io.github.rossner.mucken.engine.functions.step
import io.github.rossner.mucken.engine.model.*
import io.github.rossner.mucken.engine.util.isCardTrumpf
import io.github.rossner.mucken.engine.util.isValidMove
import kotlin.test.*

class GameRulesTest {
    private fun card(color: Color, value: Value) = Card(color, value)
    private fun running(type: GameType = GameType.MUCK): Game = initGame().also {
        step(it, StateTransfer.InitTransfer)
        it.gameType = type
        it.state = State.RUNNING
    }

    @Test fun `deal has 24 unique cards and six per player`() {
        val game = initGame()
        assertEquals(24, game.player.flatMap { it.cards }.toSet().size)
        assertTrue(game.player.all { it.cards.size == 6 })
        assertEquals(120, game.player.flatMap { it.cards }.sumOf { it.value.points })
    }

    @Test fun `clockwise seats wrap and explicit forehand keeps the deal intact`() {
        assertEquals(listOf(PlayerIndex.B, PlayerIndex.C, PlayerIndex.D, PlayerIndex.A),
            PlayerIndex.entries.map { it.nextClockwise() })
        assertEquals(PlayerIndex.A, initGame().activePlayer.playerIndex)
        for (forehand in PlayerIndex.entries) {
            val game = initGame(startPlayer = forehand)
            assertEquals(forehand, game.activePlayer.playerIndex)
            assertEquals(24, game.player.flatMap { it.cards }.toSet().size)
            assertTrue(game.player.all { it.cards.size == 6 })
            step(game, StateTransfer.InitTransfer)
            assertEquals(forehand, game.activePlayer.playerIndex)
        }
    }

    @Test fun `trump definition differs between Muck and Wenz`() {
        for (color in Color.entries) for (value in Value.entries) {
            val c = card(color, value)
            assertEquals(value == Value.UNTER, isCardTrumpf(c, GameType.WENZ))
            assertEquals(color == Color.HERZ || value in listOf(Value.UNTER, Value.OBER), isCardTrumpf(c, GameType.MUCK))
        }
    }

    @Test fun `must follow non-trump suit and cannot substitute its Ober`() {
        val game = running()
        val lead = card(Color.EICHEL, Value.ASS)
        game.board.cards += lead to game.player.first()
        val player = game.player.last()
        val follow = card(Color.EICHEL, Value.NEUN)
        val trump = card(Color.EICHEL, Value.OBER)
        player.cards.clear()
        player.cards += listOf(follow, trump, card(Color.SCHELLEN, Value.ZEHN))
        assertTrue(isValidMove(game, follow, player))
        assertFalse(isValidMove(game, trump, player))
        player.cards.remove(follow)
        assertTrue(player.cards.all { isValidMove(game, it, player) })
    }

    @Test fun `must follow trump but need not overtrump`() {
        val game = running()
        game.board.cards += card(Color.EICHEL, Value.OBER) to game.player.first()
        val player = game.player.last()
        val lowTrump = card(Color.HERZ, Value.NEUN)
        val other = card(Color.EICHEL, Value.ASS)
        player.cards.clear()
        player.cards += listOf(lowTrump, other)
        assertTrue(isValidMove(game, lowTrump, player))
        assertFalse(isValidMove(game, other, player))
    }

    private fun playTrick(type: GameType, cards: List<Card>, final: Boolean = false): Game {
        val game = running(type)
        game.player.forEach { p -> p.cards.clear(); p.cards += cards[p.playerIndex.value] }
        if (final) {
            val others = Color.entries.flatMap { c -> Value.entries.map { Card(c, it) } }.filter { it !in cards }
            game.scoreStacks.getValue(TeamIndex.M).cards.addAll(others)
        }
        for ((i, c) in cards.withIndex()) step(game, StateTransfer.CardTransfer(PlayerIndex.entries[i], listOf(c), TransferType.INPUT))
        return game
    }

    @Test fun `higher trump beats lower trump and suit aces`() {
        val game = playTrick(GameType.MUCK, listOf(
            card(Color.SCHELLEN, Value.ASS), card(Color.HERZ, Value.ASS),
            card(Color.GRUEN, Value.OBER), card(Color.EICHEL, Value.OBER)
        ))
        assertEquals(PlayerIndex.D, game.activePlayer.playerIndex)
        assertEquals(28, game.calculateScore().getValue(TeamIndex.D))
    }

    @Test fun `off-suit ace cannot beat lead suit without trump`() {
        val game = playTrick(GameType.WENZ, listOf(
            card(Color.EICHEL, Value.NEUN), card(Color.GRUEN, Value.ASS),
            card(Color.EICHEL, Value.KOENIG), card(Color.SCHELLEN, Value.ASS)
        ))
        assertEquals(PlayerIndex.C, game.activePlayer.playerIndex)
    }

    @Test fun `Wenz Unter suit ranking and final trick winner are retained`() {
        val game = playTrick(GameType.WENZ, listOf(
            card(Color.HERZ, Value.UNTER), card(Color.EICHEL, Value.UNTER),
            card(Color.GRUEN, Value.UNTER), card(Color.SCHELLEN, Value.UNTER)
        ), final = true)
        assertEquals(State.COUNTING, game.state)
        assertEquals(PlayerIndex.B, game.activePlayer.playerIndex)
        assertEquals(120, game.calculateScore().values.sum())
    }

    @Test fun `engine rejects out of turn and unowned cards without mutation`() {
        val game = running()
        assertFailsWith<InvalidStateTransfer> {
            step(game, StateTransfer.CardTransfer(PlayerIndex.B, listOf(game.activePlayer.cards.first()), TransferType.INPUT))
        }
        assertEquals(24, game.player.sumOf { it.cards.size })
        assertTrue(game.board.cards.isEmpty())
    }

    @Test fun `random legal complete games preserve cards scores and turn ownership`() {
        repeat(100) {
            for (type in listOf(GameType.MUCK, GameType.WENZ)) {
                val game = running(type)
                repeat(24) {
                    val player = game.activePlayer
                    val legal = player.cards.filter { isValidMove(game, it, player) }
                    assertTrue(legal.isNotEmpty())
                    step(game, StateTransfer.CardTransfer(player.playerIndex, listOf(legal.random()), TransferType.INPUT))
                    val all = game.player.flatMap { it.cards } + game.board.cards.map { it.first } + game.scoreStacks.values.flatMap { it.cards }
                    assertEquals(24, all.size)
                    assertEquals(24, all.toSet().size)
                }
                assertEquals(State.COUNTING, game.state)
                assertEquals(120, game.calculateScore().values.sum())
                assertTrue(game.playHistory.values.all { it.size == 6 })
            }
        }
    }
}
