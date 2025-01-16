package io.github.rossner.mucken.engine.model

data class Card(
    val color: Color,
    val value: Value
)

enum class Color(val commonName: String) {
    EICHEL("Eichel"),
    HERZ("Herz"),
    GRUEN("Grün"),
    SCHELLEN("Schellen")
}

enum class Value(val commonName: String) {
    NEUN("Neun"),
    ZEHN("Zehn"),
    UNTER("Unter"),
    OBER("Ober"),
    KOENIG("König"),
    ASS("Ass")
}
