package io.github.rossner.mucken.engine.util

import io.github.rossner.mucken.engine.exceptions.InvalidStateTransfer
import io.github.rossner.mucken.engine.model.*

fun isValidMove(game: Game, newCard: Card, player: Player, shallow: Boolean = false): Boolean {
    if(game.board.cards.size == 0) return true // if the player owns the card is checked elsewhere
    val isPlayedCardTrumpf = isCardTrumpf(newCard, game.gameType)
    val isTrumpfPlayed = isCardTrumpf(game.board.cards.first().first, game.gameType)
    val colorPlayed = game.board.cards.first().first.color

    // any card is valid, if the player does not have any matching card at all!
    // step 1: check if card is valid on its own
    // step 2: check fallback
    // step 3: return false

    return (isPlayedCardTrumpf && isTrumpfPlayed) ||
            (!isTrumpfPlayed && colorPlayed == newCard.color && !isPlayedCardTrumpf) ||
            !shallow && player.cards.all { !isValidMove(game, it, player, true) }

}


fun isCardTrumpf (card: Card, gameType: GameType): Boolean = when(gameType) {
    GameType.MUCK, GameType.PFLICHT_MUCK -> card.color == Color.HERZ || card.value in listOf(Value.OBER, Value.UNTER)
    GameType.WENZ -> card.value == Value.UNTER
    GameType.GEIER -> card.value == Value.OBER
    GameType.OFFEN -> throw InvalidStateTransfer()
}