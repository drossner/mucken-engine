package io.github.rossner.mucken.engine.agent.rl

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.random.Random

/**
 * Simple 2-hidden-layer neural network for policy learning.
 *
 * Architecture:
 *   Input (243) → Hidden1 (192) → ReLU → Hidden2 (96) → ReLU → Output (24)
 *
 * The output layer produces raw scores (logits) for each of the 24 possible cards.
 * These are converted to probabilities via softmax when selecting an action.
 */
class NeuralNetwork(
    private val inputSize: Int = FeatureEncoder.FEATURE_SIZE,  // 243
    private val hidden1Size: Int = 128, // 128
    private val hidden2Size: Int = 64, // 64
    private val outputSize: Int = FeatureEncoder.NUM_CARDS,    // 24
    random: Random = Random
) {
    // Layer 1: input → hidden1
    var weights1: Array<DoubleArray> = Matrix.randomMatrix(hidden1Size, inputSize, random)
    var biases1: DoubleArray = Matrix.zeroVector(hidden1Size)

    // Layer 2: hidden1 → hidden2
    var weights2: Array<DoubleArray> = Matrix.randomMatrix(hidden2Size, hidden1Size, random)
    var biases2: DoubleArray = Matrix.zeroVector(hidden2Size)

    // Layer 3: hidden2 → output
    var weights3: Array<DoubleArray> = Matrix.randomMatrix(outputSize, hidden2Size, random)
    var biases3: DoubleArray = Matrix.zeroVector(outputSize)

    // Adam state: first moment (m) and second moment (v) for each parameter
    private val mW1 = Array(hidden1Size) { DoubleArray(inputSize) }
    private val vW1 = Array(hidden1Size) { DoubleArray(inputSize) }
    private val mB1 = DoubleArray(hidden1Size)
    private val vB1 = DoubleArray(hidden1Size)
    private val mW2 = Array(hidden2Size) { DoubleArray(hidden1Size) }
    private val vW2 = Array(hidden2Size) { DoubleArray(hidden1Size) }
    private val mB2 = DoubleArray(hidden2Size)
    private val vB2 = DoubleArray(hidden2Size)
    private val mW3 = Array(outputSize) { DoubleArray(hidden2Size) }
    private val vW3 = Array(outputSize) { DoubleArray(hidden2Size) }
    private val mB3 = DoubleArray(outputSize)
    private val vB3 = DoubleArray(outputSize)
    var adamT = 0
        private set  // timestep counter

    /**
     * Forward pass: compute output scores for given input features.
     * Returns the raw logits (before softmax).
     */
    fun forward(input: DoubleArray): DoubleArray {
        // Layer 1
        val z1 = Matrix.add(Matrix.multiply(weights1, input), biases1)
        val a1 = Matrix.relu(z1)

        // Layer 2
        val z2 = Matrix.add(Matrix.multiply(weights2, a1), biases2)
        val a2 = Matrix.relu(z2)

        // Layer 3 (output) - no activation, raw logits
        val z3 = Matrix.add(Matrix.multiply(weights3, a2), biases3)

        return z3
    }

    /**
     * Forward pass with intermediate values stored (needed for backpropagation).
     * Returns a ForwardResult containing all intermediate computations.
     */
    fun forwardWithCache(input: DoubleArray): ForwardResult {
        // Layer 1
        val z1 = Matrix.add(Matrix.multiply(weights1, input), biases1)
        val a1 = Matrix.relu(z1)

        // Layer 2
        val z2 = Matrix.add(Matrix.multiply(weights2, a1), biases2)
        val a2 = Matrix.relu(z2)

        // Layer 3 (output)
        val z3 = Matrix.add(Matrix.multiply(weights3, a2), biases3)

        return ForwardResult(
            input = input,
            z1 = z1, a1 = a1,
            z2 = z2, a2 = a2,
            z3 = z3
        )
    }

    /**
     * Get action probabilities from input features.
     * Applies softmax to the output logits.
     */
    fun getActionProbabilities(input: DoubleArray): DoubleArray {
        val logits = forward(input)
        return Matrix.softmax(logits)
    }

    /**
     * Get action probabilities, but mask out invalid actions first.
     * Invalid actions get probability 0.
     *
     * @param input Feature vector
     * @param validActionMask Boolean array where true = valid action
     */
    fun getActionProbabilities(input: DoubleArray, validActionMask: BooleanArray): DoubleArray {
        val logits = forward(input)

        // Set invalid actions to very negative (will become ~0 after softmax)
        for (i in logits.indices) {
            if (!validActionMask[i]) {
                logits[i] = -1e9
            }
        }

        return Matrix.softmax(logits)
    }

    /**
     * Intermediate values from forward pass, needed for backpropagation.
     */
    data class ForwardResult(
        val input: DoubleArray,
        val z1: DoubleArray,  // pre-activation layer 1
        val a1: DoubleArray,  // post-activation layer 1 (ReLU output)
        val z2: DoubleArray,  // pre-activation layer 2
        val a2: DoubleArray,  // post-activation layer 2 (ReLU output)
        val z3: DoubleArray   // output logits (no activation)
    )

    /**
     * Gradients for all weights and biases.
     */
    data class Gradients(
        val dWeights1: Array<DoubleArray>,
        val dBiases1: DoubleArray,
        val dWeights2: Array<DoubleArray>,
        val dBiases2: DoubleArray,
        val dWeights3: Array<DoubleArray>,
        val dBiases3: DoubleArray
    )

    /**
     * Compute gradients for policy gradient loss.
     *
     * The policy gradient loss for a single action is:
     *   loss = -log(probability of chosen action) * reward
     *
     * We compute d(loss)/d(weights) for all weights.
     *
     * @param cached Forward pass result with intermediate values
     * @param actionIndex Which action was taken (0-23)
     * @param reward The reward signal (+1 for win, -1 for loss)
     * @param maskedProbs The actual probabilities used during action selection (with invalid actions masked out).
     *                    Must be provided to match the softmax that was applied to masked logits.
     */
    fun backward(cached: ForwardResult, actionIndex: Int, reward: Double, maskedProbs: DoubleArray): Gradients {
        // Use the actual masked probabilities from action selection
        val probs = maskedProbs

        // Gradient of loss w.r.t. output logits (z3)
        // For policy gradient with cross-entropy-like loss:
        // d(loss)/d(z3_i) = (prob_i - 1) * reward  if i == action
        // d(loss)/d(z3_i) = prob_i * reward        if i != action
        // Simplified: dz3 = (probs - one_hot(action)) * reward
        val dz3 = DoubleArray(probs.size) { i ->
            if (i == actionIndex) {
                (probs[i] - 1.0) * reward
            } else {
                probs[i] * reward
            }
        }
        return backwardLogits(cached, dz3)
    }

    /** Backpropagate an explicit loss derivative at the output (e.g. value loss or PPO). */
    fun backwardLogits(cached: ForwardResult, dz3: DoubleArray): Gradients {
        require(dz3.size == outputSize)
        // Gradients for layer 3 (output layer)
        val dWeights3 = Matrix.outerProduct(dz3, cached.a2)
        val dBiases3 = dz3.copyOf()

        // Backprop through layer 3 to get gradient at a2
        val da2 = Matrix.multiplyTranspose(weights3, dz3)

        // Backprop through ReLU at layer 2
        val dz2 = Matrix.elementwiseMultiply(da2, Matrix.reluDerivative(cached.z2))

        // Gradients for layer 2
        val dWeights2 = Matrix.outerProduct(dz2, cached.a1)
        val dBiases2 = dz2.copyOf()

        // Backprop through layer 2 to get gradient at a1
        val da1 = Matrix.multiplyTranspose(weights2, dz2)

        // Backprop through ReLU at layer 1
        val dz1 = Matrix.elementwiseMultiply(da1, Matrix.reluDerivative(cached.z1))

        // Gradients for layer 1
        val dWeights1 = Matrix.outerProduct(dz1, cached.input)
        val dBiases1 = dz1.copyOf()

        return Gradients(dWeights1, dBiases1, dWeights2, dBiases2, dWeights3, dBiases3)
    }

    /**
     * Apply gradients using Adam optimizer.
     *
     * Adam tracks per-weight running averages:
     *   m = average gradient direction (momentum)
     *   v = average gradient magnitude squared
     * Then computes an adaptive step size for each weight.
     *
     * @param gradients The computed gradients
     * @param learningRate Step size (default 0.001 works well for Adam)
     * @param weightDecay L2 regularization to prevent weight growth
     * @param beta1 Momentum decay rate (0.9 = remember last ~10 gradients)
     * @param beta2 Magnitude decay rate (0.999 = remember last ~1000 gradients)
     * @param epsilon Small constant to prevent division by zero
     */
    fun applyGradients(
        gradients: Gradients,
        learningRate: Double = 0.001,
        weightDecay: Double = 0.0001,
        beta1: Double = 0.9,
        beta2: Double = 0.999,
        epsilon: Double = 1e-8
    ) {
        adamT++

        // Bias correction factors (important in early steps when m and v are near zero)
        val bc1 = 1.0 - Math.pow(beta1, adamT.toDouble())
        val bc2 = 1.0 - Math.pow(beta2, adamT.toDouble())

        // Update layer 1
        adamUpdateMatrix(weights1, gradients.dWeights1, mW1, vW1, learningRate, weightDecay, beta1, beta2, epsilon, bc1, bc2)
        adamUpdateVector(biases1, gradients.dBiases1, mB1, vB1, learningRate, 0.0, beta1, beta2, epsilon, bc1, bc2)

        // Update layer 2
        adamUpdateMatrix(weights2, gradients.dWeights2, mW2, vW2, learningRate, weightDecay, beta1, beta2, epsilon, bc1, bc2)
        adamUpdateVector(biases2, gradients.dBiases2, mB2, vB2, learningRate, 0.0, beta1, beta2, epsilon, bc1, bc2)

        // Update layer 3
        adamUpdateMatrix(weights3, gradients.dWeights3, mW3, vW3, learningRate, weightDecay, beta1, beta2, epsilon, bc1, bc2)
        adamUpdateVector(biases3, gradients.dBiases3, mB3, vB3, learningRate, 0.0, beta1, beta2, epsilon, bc1, bc2)
    }

    private fun adamUpdateMatrix(
        w: Array<DoubleArray>, g: Array<DoubleArray>,
        m: Array<DoubleArray>, v: Array<DoubleArray>,
        lr: Double, wd: Double,
        beta1: Double, beta2: Double, eps: Double,
        bc1: Double, bc2: Double
    ) {
        for (i in w.indices) {
            for (j in w[i].indices) {
                val grad = g[i][j]
                m[i][j] = beta1 * m[i][j] + (1 - beta1) * grad       // update momentum
                v[i][j] = beta2 * v[i][j] + (1 - beta2) * grad * grad // update magnitude
                val mHat = m[i][j] / bc1   // bias-corrected momentum
                val vHat = v[i][j] / bc2   // bias-corrected magnitude
                w[i][j] = w[i][j] * (1 - wd) - lr * mHat / (Math.sqrt(vHat) + eps)
            }
        }
    }

    private fun adamUpdateVector(
        w: DoubleArray, g: DoubleArray,
        m: DoubleArray, v: DoubleArray,
        lr: Double, wd: Double,
        beta1: Double, beta2: Double, eps: Double,
        bc1: Double, bc2: Double
    ) {
        for (i in w.indices) {
            val grad = g[i]
            m[i] = beta1 * m[i] + (1 - beta1) * grad
            v[i] = beta2 * v[i] + (1 - beta2) * grad * grad
            val mHat = m[i] / bc1
            val vHat = v[i] / bc2
            w[i] = w[i] * (1 - wd) - lr * mHat / (Math.sqrt(vHat) + eps)
        }
    }

    /**
     * Build a serializable DTO containing all weights for visualization.
     */
    fun buildDto(type: String): io.github.rossner.mucken.engine.server.NetworkDto =
        io.github.rossner.mucken.engine.server.NetworkDto(
            type = type,
            available = true,
            inputSize = inputSize,
            hidden1Size = hidden1Size,
            hidden2Size = hidden2Size,
            outputSize = outputSize,
            adamT = adamT,
            paramCount = parameterCount(),
            layers = listOf(
                io.github.rossner.mucken.engine.server.NetworkLayerDto(hidden1Size, inputSize, weights1.flatMap { it.toList() }, biases1.toList()),
                io.github.rossner.mucken.engine.server.NetworkLayerDto(hidden2Size, hidden1Size, weights2.flatMap { it.toList() }, biases2.toList()),
                io.github.rossner.mucken.engine.server.NetworkLayerDto(outputSize, hidden2Size, weights3.flatMap { it.toList() }, biases3.toList())
            )
        )

    /**
     * Get total number of parameters in the network.
     */
    fun parameterCount(): Int {
        return weights1.size * weights1[0].size + biases1.size +
               weights2.size * weights2[0].size + biases2.size +
               weights3.size * weights3[0].size + biases3.size
    }

    /**
     * Compact diagnostics string: weight/bias stats per layer + gradient stats if provided.
     */
    fun diagnostics(gradients: Gradients? = null): String {
        val sb = StringBuilder()
        sb.appendLine("--- Network Diagnostics ---")
        sb.appendLine("Weights:  ${layerStats("W1", weights1)} | ${layerStats("W2", weights2)} | ${layerStats("W3", weights3)}")
        sb.appendLine("Biases:   ${vecStats("B1", biases1)} | ${vecStats("B2", biases2)} | ${vecStats("B3", biases3)}")
        if (gradients != null) {
            sb.appendLine("Grad W:   ${layerStats("gW1", gradients.dWeights1)} | ${layerStats("gW2", gradients.dWeights2)} | ${layerStats("gW3", gradients.dWeights3)}")
            sb.appendLine("Grad B:   ${vecStats("gB1", gradients.dBiases1)} | ${vecStats("gB2", gradients.dBiases2)} | ${vecStats("gB3", gradients.dBiases3)}")
        }
        sb.appendLine("Adam t=$adamT")
        return sb.toString()
    }

    private fun layerStats(name: String, m: Array<DoubleArray>): String {
        val all = m.flatMap { it.toList() }
        return "$name[${fmt(all.min())},${fmt(all.average())},${fmt(all.max())}]"
    }

    private fun vecStats(name: String, v: DoubleArray): String {
        return "$name[${fmt(v.min())},${fmt(v.average())},${fmt(v.max())}]"
    }

    private fun fmt(d: Double): String = String.format("%.4f", d)

    /**
     * Save network weights, biases, and Adam optimizer state to a binary file.
     * Format: architecture sizes → weights/biases → Adam m/v/t
     */
    fun save(path: String) {
        DataOutputStream(File(path).outputStream().buffered()).use { out ->
            // Architecture (for validation on load)
            out.writeInt(inputSize)
            out.writeInt(hidden1Size)
            out.writeInt(hidden2Size)
            out.writeInt(outputSize)

            // Weights and biases
            writeMatrix(out, weights1)
            writeVector(out, biases1)
            writeMatrix(out, weights2)
            writeVector(out, biases2)
            writeMatrix(out, weights3)
            writeVector(out, biases3)

            // Adam state
            writeMatrix(out, mW1); writeMatrix(out, vW1)
            writeVector(out, mB1); writeVector(out, vB1)
            writeMatrix(out, mW2); writeMatrix(out, vW2)
            writeVector(out, mB2); writeVector(out, vB2)
            writeMatrix(out, mW3); writeMatrix(out, vW3)
            writeVector(out, mB3); writeVector(out, vB3)
            out.writeInt(adamT)
        }
        println("Network saved to $path (${File(path).length() / 1024} KB)")
    }

    /**
     * Load network weights, biases, and Adam optimizer state from a binary file.
     * Architecture must match.
     */
    fun load(path: String) {
        DataInputStream(File(path).inputStream().buffered()).use { inp ->
            val loadedInput = inp.readInt()
            val loadedH1 = inp.readInt()
            val loadedH2 = inp.readInt()
            val loadedOutput = inp.readInt()

            require(loadedInput == inputSize && loadedH1 == hidden1Size &&
                    loadedH2 == hidden2Size && loadedOutput == outputSize) {
                "Architecture mismatch: file has ($loadedInput→$loadedH1→$loadedH2→$loadedOutput), " +
                        "expected ($inputSize→$hidden1Size→$hidden2Size→$outputSize)"
            }

            readMatrix(inp, weights1)
            readVector(inp, biases1)
            readMatrix(inp, weights2)
            readVector(inp, biases2)
            readMatrix(inp, weights3)
            readVector(inp, biases3)

            readMatrix(inp, mW1); readMatrix(inp, vW1)
            readVector(inp, mB1); readVector(inp, vB1)
            readMatrix(inp, mW2); readMatrix(inp, vW2)
            readVector(inp, mB2); readVector(inp, vB2)
            readMatrix(inp, mW3); readMatrix(inp, vW3)
            readVector(inp, mB3); readVector(inp, vB3)
            adamT = inp.readInt()
        }
        println("Network loaded from $path (Adam t=$adamT)")
    }

    private fun writeMatrix(out: DataOutputStream, m: Array<DoubleArray>) {
        for (row in m) for (v in row) out.writeDouble(v)
    }

    private fun writeVector(out: DataOutputStream, v: DoubleArray) {
        for (d in v) out.writeDouble(d)
    }

    private fun readMatrix(inp: DataInputStream, m: Array<DoubleArray>) {
        for (row in m) for (j in row.indices) row[j] = inp.readDouble()
    }

    private fun readVector(inp: DataInputStream, v: DoubleArray) {
        for (i in v.indices) v[i] = inp.readDouble()
    }
}
