package io.github.rossner.mucken.engine.functions

import io.github.rossner.mucken.engine.exceptions.InvalidStateTransfer
import io.github.rossner.mucken.engine.model.*

fun step(game: Game, stateTransfer: StateTransfer): Pair<Game, List<StateTransfer>> {
    if(stateTransfer.transferType != TransferType.INPUT) throw InvalidStateTransfer()

    return when(stateTransfer) {
        is StateTransfer.InitTransfer -> {
            if(game.state != State.INIT) throw InvalidStateTransfer()
            val outputTransfers = game.player.map { StateTransfer.CardTransfer(it.playerIndex, it.cards, TransferType.OUTPUT) }.toList()
            game.state = State.GAME_CALL;
            val promptTansfer = StateTransfer.PromptTransfer(game.activePlayer.playerIndex, game.state)
            Pair(game, outputTransfers + promptTansfer)
        }
        is StateTransfer.CardTransfer -> {
            if(
                game.state != State.RUNNING ||                                                                            //check game state
                stateTransfer.cards.size != 1 ||                                                                          //player can only transfer one card
                game.activePlayer.playerIndex != stateTransfer.playerIndex ||                                             //player needs to be active
                stateTransfer.cards.first() !in game.player.first { it.playerIndex == stateTransfer.playerIndex}.cards || //player must own the card
                !isValidMove(game, stateTransfer.cards.first(), game.activePlayer)                                        //must be valid move for player
                ) throw InvalidStateTransfer()
            // we are fine, this is a valid move!
            game.board.cards.add(Pair(stateTransfer.cards.first(), game.activePlayer))                                    //add card to board
            game.activePlayer.cards.remove(stateTransfer.cards.first())                                                                              //remove card from player

            if(game.board.cards.size == game.player.size) {                                                               //all cards are on board
                // iterate the cards on board an track ownership, depending on game type
                val firstCard = game.board.cards.removeFirst()   // "remove" from board, as first card is special case in following loop
                var currentOwner = firstCard.second
                val isTrumpfPlay = isCardTrumpf(firstCard.first, game.gameType)
                val playedColor = firstCard.first.color
                var highestValue = firstCard.first.value

                game.board.cards.forEach { (card, currPlayer) ->
                    when {
                        // Case 1: Board is trumpf play, card is a stronger trumpf
                        isTrumpfPlay && isCardTrumpf(card, game.gameType) && (
                                card.value.trumpfStrength > highestValue.trumpfStrength ||
                                card.value.trumpfStrength == highestValue.trumpfStrength && card.color.stength > highestValue.stength
                                ) -> {
                            highestValue = card.value
                            currentOwner = currPlayer
                        }
                        // Case 2: Board is color, but a trumpf is played
                        !isTrumpfPlay && isCardTrumpf(card, game.gameType) -> {
                            highestValue = card.value
                            currentOwner = currPlayer
                        }
                        // Case 3: Board is color, and a stronger card of the played color is played
                        !isTrumpfPlay && !isCardTrumpf(card, game.gameType) && card.color == playedColor && card.value.stength > highestValue.stength -> {
                            highestValue = card.value
                            currentOwner = currPlayer
                        }
                    }
                }
                // re-add first card to board, such that the following is concise
                game.board.cards.addFirst(firstCard)
                game.scoreStacks[currentOwner.teamIndex]!!.cards.addAll(game.board.cards.map { it.first })
                game.board.cards.clear()

                // check if game is over and make a state transition
                if(game.scoreStacks.values.sumOf { it.cards.size } >= Value.entries.size * Color.entries.size) {
                    game.state = State.COUNTING
                    println("######## GAME IS OVER #########") // TODO remove this debug dummy
                    println(game)
                    return Pair(game, emptyList()) // TODO send state transfers
                }

                // owner of the board is the new active player
                game.activePlayer = currentOwner
                return Pair(game, listOf(StateTransfer.PromptTransfer(game.activePlayer.playerIndex, game.state)))


            } else { // move state to the next player
                val nextPlayerIndex = (stateTransfer.playerIndex.value + 1) % PlayerIndex.entries.size
                game.activePlayer = game.player.first{ it.playerIndex.value == nextPlayerIndex }

                return Pair(game, listOf(StateTransfer.PromptTransfer(game.activePlayer.playerIndex, game.state)))
            }
        }
        is StateTransfer.CountTransfer -> {
            // TODO count and return result

            return Pair(game, emptyList())
        }
        is StateTransfer.GameTypeTransfer -> throw NotImplementedError()
        else ->throw NotImplementedError()
    }
}

fun isValidMove(game: Game, newCard: Card, player: Player, shallow: Boolean = false): Boolean {
    val gameType = game.gameType;
    if(game.board.cards.size == 0) return true // if the player owns the card is checked elsewhere
    val isPlayedCardTrumpf = isCardTrumpf(newCard, game.gameType)
    val isTrumpfPlayed = isCardTrumpf(game.board.cards.first().first, game.gameType)
    val colorPlayed = game.board.cards.first().first.color

    // any card is valid, if the player does not have any matching card at all!
    // step 1: check if card is valid on its own
    // step 2: check fallback
    // step 3: return false

    return (isPlayedCardTrumpf && isTrumpfPlayed) ||
            (!isTrumpfPlayed && colorPlayed == newCard.color) ||
            !shallow && player.cards.all { !isValidMove(game, it, player, true) }

}


fun isCardTrumpf (card: Card, gameType: GameType): Boolean = when(gameType) {
    GameType.MUCK, GameType.PFLICHT_MUCK -> card.color == Color.HERZ || card.value in listOf(Value.OBER, Value.UNTER)
    GameType.WENZ -> card.value == Value.UNTER
    GameType.GEIER -> card.value == Value.OBER
    GameType.OFFEN -> throw InvalidStateTransfer()
}

