package io.github.rossner.mucken.engine.agent.rl

import kotlin.math.exp
import kotlin.math.max
import kotlin.random.Random

/**
 * Simple matrix operations for neural network.
 * Matrices are stored as 2D arrays: Array<DoubleArray> where [row][col].
 * Vectors are 1D arrays: DoubleArray.
 */
object Matrix {

    /**
     * Create a matrix with random values for weight initialization.
     * Uses Xavier initialization: values in range [-sqrt(6/(in+out)), sqrt(6/(in+out))]
     */
    fun randomMatrix(rows: Int, cols: Int, random: Random = Random): Array<DoubleArray> {
        val limit = kotlin.math.sqrt(6.0 / (rows + cols))
        return Array(rows) { DoubleArray(cols) { random.nextDouble(-limit, limit) } }
    }

    /**
     * Create a zero vector (for biases, initially zero).
     */
    fun zeroVector(size: Int): DoubleArray = DoubleArray(size)

    /**
     * Matrix-vector multiplication: result = matrix × vector
     * matrix: [rows x cols], vector: [cols] -> result: [rows]
     */
    fun multiply(matrix: Array<DoubleArray>, vector: DoubleArray): DoubleArray {
        val rows = matrix.size
        val cols = matrix[0].size
        require(vector.size == cols) { "Vector size ${vector.size} doesn't match matrix cols $cols" }

        val result = DoubleArray(rows)
        for (i in 0 until rows) {
            var sum = 0.0
            for (j in 0 until cols) {
                sum += matrix[i][j] * vector[j]
            }
            result[i] = sum
        }
        return result
    }

    /**
     * Vector addition: result = a + b (element-wise)
     */
    fun add(a: DoubleArray, b: DoubleArray): DoubleArray {
        require(a.size == b.size) { "Vector sizes don't match: ${a.size} vs ${b.size}" }
        return DoubleArray(a.size) { i -> a[i] + b[i] }
    }

    /**
     * ReLU activation: max(0, x) for each element
     */
    fun relu(vector: DoubleArray): DoubleArray {
        return DoubleArray(vector.size) { i -> max(0.0, vector[i]) }
    }

    /**
     * ReLU derivative: 1 if x > 0, else 0
     * Used in backpropagation.
     */
    fun reluDerivative(vector: DoubleArray): DoubleArray {
        return DoubleArray(vector.size) { i -> if (vector[i] > 0) 1.0 else 0.0 }
    }

    /**
     * Softmax: convert scores to probabilities that sum to 1.
     * Uses numerical stability trick: subtract max before exp.
     */
    fun softmax(vector: DoubleArray): DoubleArray {
        val maxVal = vector.max()
        val exps = DoubleArray(vector.size) { i -> exp(vector[i] - maxVal) }
        val sumExps = exps.sum()
        return DoubleArray(vector.size) { i -> exps[i] / sumExps }
    }

    /**
     * Outer product: result[i][j] = a[i] * b[j]
     * Used in backpropagation to compute weight gradients.
     */
    fun outerProduct(a: DoubleArray, b: DoubleArray): Array<DoubleArray> {
        return Array(a.size) { i -> DoubleArray(b.size) { j -> a[i] * b[j] } }
    }

    /**
     * Element-wise multiplication: result[i] = a[i] * b[i]
     * Used in backpropagation.
     */
    fun elementwiseMultiply(a: DoubleArray, b: DoubleArray): DoubleArray {
        require(a.size == b.size) { "Vector sizes don't match: ${a.size} vs ${b.size}" }
        return DoubleArray(a.size) { i -> a[i] * b[i] }
    }

    /**
     * Transpose matrix and multiply by vector: result = matrix^T × vector
     * matrix: [rows x cols], vector: [rows] -> result: [cols]
     * Used in backpropagation.
     */
    fun multiplyTranspose(matrix: Array<DoubleArray>, vector: DoubleArray): DoubleArray {
        val rows = matrix.size
        val cols = matrix[0].size
        require(vector.size == rows) { "Vector size ${vector.size} doesn't match matrix rows $rows" }

        val result = DoubleArray(cols)
        for (j in 0 until cols) {
            var sum = 0.0
            for (i in 0 until rows) {
                sum += matrix[i][j] * vector[i]
            }
            result[j] = sum
        }
        return result
    }

    /**
     * Scale vector by a scalar: result[i] = scalar * vector[i]
     */
    fun scale(vector: DoubleArray, scalar: Double): DoubleArray {
        return DoubleArray(vector.size) { i -> scalar * vector[i] }
    }

    /**
     * Scale matrix by a scalar: result[i][j] = scalar * matrix[i][j]
     */
    fun scale(matrix: Array<DoubleArray>, scalar: Double): Array<DoubleArray> {
        return Array(matrix.size) { i -> DoubleArray(matrix[i].size) { j -> scalar * matrix[i][j] } }
    }
}
