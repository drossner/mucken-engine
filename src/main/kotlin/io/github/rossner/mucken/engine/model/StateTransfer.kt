package io.github.rossner.mucken.engine.model

import java.util.*

sealed class StateTransfer(
    open val transferType: TransferType,
    val uuid: String = UUID.randomUUID().toString()
) {
    data object InitTransfer : StateTransfer(TransferType.INPUT)
    data object CountTransfer: StateTransfer(TransferType.INPUT)
    data class PromptTransfer(val playerindex: PlayerIndex, val gameState: State) : StateTransfer(TransferType.PROMPT)
    data class CardTransfer(val playerIndex: PlayerIndex, val cards: List<Card>, override val transferType: TransferType) : StateTransfer(transferType)
    data class GameTypeTransfer(val playerindex: PlayerIndex, val gameType: GameType, override val transferType: TransferType) : StateTransfer(transferType)
}

enum class TransferType {
    INPUT, OUTPUT, PROMPT
}
