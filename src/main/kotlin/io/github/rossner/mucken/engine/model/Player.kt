package io.github.rossner.mucken.engine.model

data class Player(
    val playerIndex: PlayerIndex,
    val cards: List<Card>
) {
    val teamIndex: TeamIndex
        get() {
            return if(playerIndex.value / 2 == 0) TeamIndex.M else TeamIndex.D
        }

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
}

enum class PlayerIndex(val value: Int) {
    A(0), B(1), C(2), D(3)
}

enum class TeamIndex {
    M, D
}
