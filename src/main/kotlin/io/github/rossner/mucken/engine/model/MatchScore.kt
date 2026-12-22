package io.github.rossner.mucken.engine.model

/** Match points, not the 120 card points in a single deal. Overshooting 21 is allowed. */
data class MatchScore(val m: Int = 0, val d: Int = 0) {
    init {
        require(m >= 0 && d >= 0)
        require(m < TARGET || d < TARGET) { "Both teams cannot have won the match" }
    }

    fun points(team: TeamIndex): Int = if (team == TeamIndex.M) m else d

    val winner: TeamIndex?
        get() = when {
            m >= TARGET -> TeamIndex.M
            d >= TARGET -> TeamIndex.D
            else -> null
        }

    fun award(team: TeamIndex?, points: Int): MatchScore {
        require(winner == null) { "The match is already finished" }
        require(if (team == null) points == 0 else points > 0)
        return when (team) {
            TeamIndex.M -> copy(m = m + points)
            TeamIndex.D -> copy(d = d + points)
            null -> this
        }
    }

    companion object {
        const val TARGET = 21
    }
}
