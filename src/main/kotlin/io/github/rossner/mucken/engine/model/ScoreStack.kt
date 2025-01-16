package io.github.rossner.mucken.engine.model

data class ScoreStack(
    val teamIndex: TeamIndex,
    val cards: MutableList<Card>
)
