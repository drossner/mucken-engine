package io.github.rossner.mucken.engine.visualization.agent.rl

import io.github.rossner.mucken.engine.agent.rl.FeatureEncoder
import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import java.io.File
import kotlin.math.abs

/**
 * Generates an HTML visualization of the neural network.
 * Shows input channels with labels, hidden layers, output labels,
 * and per-channel weight importance (average |weight|).
 */
object NetworkVisualizer {

    data class InputChannel(val name: String, val offset: Int, val size: Int)

    private val inputChannels = listOf(
        InputChannel("My Hand", 0, 24),
        InputChannel("First Card on Board", 24, 24),
        InputChannel("My Team Board", 48, 24),
        InputChannel("Opp Team Board", 72, 24),
        InputChannel("My Team Score Stack", 96, 24),
        InputChannel("Opp Team Score Stack", 120, 24),
        InputChannel("First Card Team Flag", 144, 1),
        InputChannel("My Played Cards", 145, 24),
        InputChannel("Partner Played Cards", 169, 24),
        InputChannel("Opp Next Played", 193, 24),
        InputChannel("Opp Prev Played", 217, 24),
        InputChannel("My Team Score", 241, 1),
        InputChannel("Opp Team Score", 242, 1),
    )

    private val outputLabels: List<String> = (0 until 24).map {
        val card = FeatureEncoder.indexToCard(it)
        "${card.color.commonName} ${card.value.commonName}"
    }

    fun generateHtml(network: NeuralNetwork): String {
        // Compute per-channel importance: average |weight| in first layer
        val channelImportance = inputChannels.map { ch ->
            val totalWeight = (0 until network.weights1.size).sumOf { neuron ->
                (ch.offset until ch.offset + ch.size).sumOf { input ->
                    abs(network.weights1[neuron][input])
                }
            }
            totalWeight / (network.weights1.size * ch.size)
        }
        val maxImportance = channelImportance.max()

        // Compute per-output bias (indicator of card preference)
        val outputBiases = network.biases3.toList()
        val maxAbsBias = outputBiases.maxOf { abs(it) }.coerceAtLeast(0.01)

        return buildString {
            appendLine("<!DOCTYPE html>")
            appendLine("<html><head><meta charset='utf-8'><title>Mucken RL Network</title>")
            appendLine("<style>")
            appendLine("""
                body { font-family: 'Segoe UI', system-ui, sans-serif; background: #1a1a2e; color: #eee; margin: 40px; }
                h1 { color: #e94560; margin-bottom: 5px; }
                .subtitle { color: #888; margin-bottom: 30px; }
                .network { display: flex; align-items: flex-start; gap: 40px; }
                .layer { display: flex; flex-direction: column; gap: 4px; }
                .layer-title { font-weight: bold; color: #e94560; margin-bottom: 8px; text-align: center; font-size: 14px; }
                .channel {
                    display: flex; align-items: center; gap: 10px;
                    padding: 8px 14px; border-radius: 6px; font-size: 13px;
                    border: 1px solid #333; position: relative;
                }
                .channel .bar {
                    position: absolute; left: 0; top: 0; bottom: 0; border-radius: 6px;
                    opacity: 0.2; z-index: 0;
                }
                .channel .label { z-index: 1; flex: 1; }
                .channel .size { z-index: 1; color: #888; font-size: 11px; white-space: nowrap; }
                .channel .importance { z-index: 1; color: #0f3460; font-weight: bold; font-size: 12px; min-width: 45px; text-align: right; }
                .hidden-layer {
                    display: flex; flex-direction: column; align-items: center; justify-content: center;
                    background: #16213e; border: 2px solid #0f3460; border-radius: 12px;
                    padding: 20px 30px; min-height: 200px;
                }
                .hidden-size { font-size: 32px; font-weight: bold; color: #e94560; }
                .hidden-label { font-size: 13px; color: #888; margin-top: 4px; }
                .output-card {
                    padding: 5px 12px; border-radius: 4px; font-size: 12px;
                    border: 1px solid #333; display: flex; align-items: center; gap: 8px;
                }
                .output-card .bias-bar {
                    width: 40px; height: 10px; border-radius: 3px; display: inline-block;
                }
                .arrow { display: flex; align-items: center; color: #333; font-size: 24px; padding-top: 80px; }
                .legend { margin-top: 30px; padding: 15px; background: #16213e; border-radius: 8px; display: inline-block; }
                .legend-item { display: flex; align-items: center; gap: 8px; margin: 4px 0; font-size: 13px; }
                .legend-color { width: 20px; height: 12px; border-radius: 3px; }
            """.trimIndent())
            appendLine("</style></head><body>")
            appendLine("<h1>Mucken RL Neural Network</h1>")
            appendLine("<div class='subtitle'>${FeatureEncoder.FEATURE_SIZE} inputs → 128 → 64 → ${FeatureEncoder.NUM_CARDS} outputs | ${network.parameterCount()} parameters</div>")
            appendLine("<div class='network'>")

            // Input layer
            appendLine("<div class='layer'>")
            appendLine("<div class='layer-title'>Input Channels (${FeatureEncoder.FEATURE_SIZE})</div>")
            for ((i, ch) in inputChannels.withIndex()) {
                val imp = channelImportance[i]
                val pct = (imp / maxImportance * 100).toInt()
                val hue = (imp / maxImportance * 120).toInt() // 0=red, 120=green
                val color = "hsl($hue, 70%, 50%)"
                appendLine("""<div class='channel'>
                    <div class='bar' style='width: ${pct}%; background: $color;'></div>
                    <span class='label'>${ch.name}</span>
                    <span class='size'>${ch.size}f</span>
                    <span class='importance' style='color: $color;'>${String.format("%.3f", imp)}</span>
                </div>""")
            }
            appendLine("</div>")

            appendLine("<div class='arrow'>→</div>")

            // Hidden layers
            appendLine("<div style='display: flex; flex-direction: column; gap: 20px; padding-top: 60px;'>")
            appendLine("""<div class='hidden-layer'>
                <div class='hidden-size'>128</div>
                <div class='hidden-label'>Hidden 1 (ReLU)</div>
            </div>""")
            appendLine("<div style='text-align: center; color: #333; font-size: 20px;'>↓</div>")
            appendLine("""<div class='hidden-layer'>
                <div class='hidden-size'>64</div>
                <div class='hidden-label'>Hidden 2 (ReLU)</div>
            </div>""")
            appendLine("</div>")

            appendLine("<div class='arrow'>→</div>")

            // Output layer
            appendLine("<div class='layer'>")
            appendLine("<div class='layer-title'>Output Cards (24)</div>")
            for (i in 0 until 24) {
                val bias = outputBiases[i]
                val normalized = bias / maxAbsBias
                val color = if (bias >= 0) "rgba(0,200,100,${abs(normalized) * 0.8})" else "rgba(200,50,50,${abs(normalized) * 0.8})"
                appendLine("""<div class='output-card'>
                    <span>${outputLabels[i]}</span>
                    <span class='bias-bar' style='background: $color;' title='bias: ${String.format("%.3f", bias)}'></span>
                </div>""")
            }
            appendLine("</div>")

            appendLine("</div>") // network

            // Legend
            appendLine("""<div class='legend'>
                <div class='legend-item'><b>Input bars:</b> avg |weight| into first hidden layer (channel importance)</div>
                <div class='legend-item'><b>Output bars:</b> output layer bias (green = positive, red = negative)</div>
            </div>""")

            appendLine("</body></html>")
        }
    }

    fun saveToFile(network: NeuralNetwork, path: String = "network_visualization.html") {
        File(path).writeText(generateHtml(network))
        println("Visualization saved to $path")
    }
}
