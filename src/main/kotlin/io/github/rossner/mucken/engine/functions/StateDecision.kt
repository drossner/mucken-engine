package io.github.rossner.mucken.engine.functions

import io.github.rossner.mucken.engine.exceptions.InvalidStateTransfer
import io.github.rossner.mucken.engine.model.*
import io.github.rossner.mucken.engine.util.isCardTrumpf
import io.github.rossner.mucken.engine.util.isValidMove

fun step(game: Game, stateTransfer: StateTransfer): Pair<Game, List<StateTransfer>> {
    if(stateTransfer.transferType != TransferType.INPUT) throw InvalidStateTransfer()

    return when(stateTransfer) {
        is StateTransfer.InitTransfer -> {
            if(game.state != State.INIT) throw InvalidStateTransfer()
            val outputTransfers = game.player.map { StateTransfer.CardTransfer(it.playerIndex, it.cards, TransferType.OUTPUT) }.toList()
            game.state = State.GAME_CALL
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
            game.playHistory[game.activePlayer.playerIndex]!!.add(stateTransfer.cards.first())                            //record in play history
            game.activePlayer.cards.remove(stateTransfer.cards.first())                                                   //remove card from player

            if(game.board.cards.size == game.player.size) {                                                               //all cards are on board
                // iterate the cards on board and track ownership, depending on game type
                val firstCard = game.board.cards.removeFirst()   // "remove" from board, as first card is special case in following loop
                var currentOwner = firstCard.second
                val playedColor = firstCard.first.color
                var highestValue = firstCard.first.value
                var currentColor = firstCard.first.color
                // tracks whether the *current winner's card* is trumpf (not whether the lead was trumpf)
                var currentWinnerIsTrumpf = isCardTrumpf(firstCard.first, game.gameType)

                game.board.cards.forEach { (card, currPlayer) ->
                    val cardIsTrumpf = isCardTrumpf(card, game.gameType)
                    when {
                        // Case 1: Current winner holds a trumpf, new card is also trumpf and stronger
                        currentWinnerIsTrumpf && cardIsTrumpf && (
                                card.value.trumpfStrength > highestValue.trumpfStrength ||
                                card.value.trumpfStrength == highestValue.trumpfStrength && card.color.stength > currentColor.stength
                                ) -> {
                            highestValue = card.value
                            currentColor = card.color
                            currentOwner = currPlayer
                        }
                        // Case 2: Color play — current winner holds non-trumpf, new card is trumpf
                        !currentWinnerIsTrumpf && cardIsTrumpf -> {
                            highestValue = card.value
                            currentColor = card.color
                            currentOwner = currPlayer
                            currentWinnerIsTrumpf = true
                        }
                        // Case 3: Color play — neither current winner nor new card is trumpf,
                        //         new card follows suit and is stronger
                        !currentWinnerIsTrumpf && !cardIsTrumpf && card.color == playedColor && card.value.stength > highestValue.stength -> {
                            highestValue = card.value
                            currentColor = card.color
                            currentOwner = currPlayer
                        }
                    }
                }
                // re-add first card to board, such that the following is concise
                game.board.cards.addFirst(firstCard)
                game.scoreStacks[currentOwner.teamIndex]!!.cards.addAll(game.board.cards.map { it.first })
                game.board.cards.clear()
                // Preserve the winner even on the final trick (for results and replays).
                game.activePlayer = currentOwner

                // check if game is over and make a state transition
                if(game.scoreStacks.values.sumOf { it.cards.size } >= Value.entries.size * Color.entries.size) {
                    game.state = State.COUNTING
                    return Pair(game, emptyList()) // TODO send state transfers
                }

                // owner of the board is the new active player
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



