package io.github.rossner.mucken.engine.model

data class Card(
    val color: Color,
    val value: Value
) : Comparable<Card> {
    fun consolePrint(): String {
        return "${color.commonName} ${value.commonName}"
    }

    override fun compareTo(other: Card): Int {
        return compareBy<Card>({ it.value }, { it.color }).compare(this, other)
    }
}

enum class Color(val commonName: String, val stength: Int) {
    EICHEL("Eichel", 3),
    GRUEN("Grün", 2),
    HERZ("Herz", 1),
    SCHELLEN("Schellen", 0)
}

enum class Value(val commonName: String, val stength: Int, val trumpfStrength: Int, val points: Int) {
    NEUN("Neun", 0, 0, 0),
    ZEHN("Zehn", 4, 2, 10),
    UNTER("Unter", 1, 4, 2),
    OBER("Ober", 2, 5, 3),
    KOENIG("König", 3, 1, 4),
    ASS("Ass", 5, 3, 11)
}
