package io.github.rossner.mucken.engine.model

data class Player(
    val playerIndex: PlayerIndex,
    val cards: MutableList<Card>
) {
    val teamIndex: TeamIndex
        get() = playerIndex.teamIndex

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as Player

        if (playerIndex != other.playerIndex) return false
        if (teamIndex != other.teamIndex) return false

        return true
    }

    override fun hashCode(): Int {
        var result = playerIndex.hashCode()
        result = 31 * result + teamIndex.hashCode()
        return result
    }

    fun consolePrint(): String {
        val sb = StringBuilder()
        sb.append("## Player: $playerIndex -- Team $teamIndex")
        sb.append(System.lineSeparator())
        sb.append(cards.joinToString { it.consolePrint() })
        return sb.toString()
    }

    fun normalizedHand() = cards.sorted()
}

enum class PlayerIndex(val value: Int) {
    A(0), B(1), C(2), D(3);

    fun nextClockwise(): PlayerIndex = entries[(value + 1) % entries.size]
    val teamIndex: TeamIndex get() = if (value % 2 == 0) TeamIndex.M else TeamIndex.D
}

enum class TeamIndex {
    M, D
}
