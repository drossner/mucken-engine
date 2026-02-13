package io.github.rossner.mucken.engine.visualization.agent.rl

import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork

fun main() {
    val network = NeuralNetwork()
    NetworkVisualizer.saveToFile(network, "network_visualization.html")
}
