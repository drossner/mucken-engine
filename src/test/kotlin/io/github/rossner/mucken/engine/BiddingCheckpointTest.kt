package io.github.rossner.mucken.engine

import io.github.rossner.mucken.engine.agent.rl.bidding.main
import io.github.rossner.mucken.engine.agent.rl.bidding.nextBiddingCheckpoint
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class BiddingCheckpointTest {
    @Test fun `default checkpoint folder matches the card trainer layout`() {
        assertEquals(File("checkpoints/bidding").canonicalFile, nextBiddingCheckpoint().parentFile)
    }

    @Test fun `existing checkpoints and orphaned critics are preserved`() {
        val directory = Files.createTempDirectory("mucken-checkpoint-numbering-").toFile()
        try {
            val old = File(directory, "model_checkpoint_1.bin").also { it.writeText("existing user checkpoint") }
            File(directory, "model_checkpoint_2.bin.value.bin").writeText("existing critic")
            val reserved = File(directory, "model_checkpoint_3.bin")
            assertEquals("model_checkpoint_4.bin", nextBiddingCheckpoint(directory, setOf(reserved)).name)
            assertEquals("existing user checkpoint", old.readText())
        } finally {
            directory.listFiles().orEmpty().forEach { it.delete() }
            directory.delete()
        }
    }

    @Test fun `training writes numbered policy critic pairs and a separate final model`() {
        val directory = Files.createTempDirectory("mucken-checkpoint-cli-").toFile()
        val checkpoints = File(directory, "checkpoints/bidding")
        val output = File(directory, "models/bidding_v2.bin")
        try {
            val args = arrayOf("--random-cards", "--matches", "2", "--warmup", "0",
                "--batch-size", "1", "--checkpoint", "1", "--eval-matches", "2",
                "--ppo-epochs", "1", "--greedy-eval-only",
                "--checkpoint-dir", checkpoints.path, "--output", output.path)
            main(args)
            for (index in 1..2) {
                assertTrue(File(checkpoints, "model_checkpoint_$index.bin").isFile)
                assertTrue(File(checkpoints, "model_checkpoint_$index.bin.value.bin").isFile)
            }
            assertTrue(output.isFile)
            assertTrue(File("${output.path}.value.bin").isFile)
            assertContentEquals(File(checkpoints, "model_checkpoint_2.bin").readBytes(), output.readBytes())
            val before = File(checkpoints, "model_checkpoint_1.bin").readBytes()
            main(args)
            assertTrue(File(checkpoints, "model_checkpoint_4.bin").isFile)
            assertContentEquals(before, File(checkpoints, "model_checkpoint_1.bin").readBytes())
            main(arrayOf("--random-cards", "--matches", "0", "--eval-matches", "2",
                "--greedy-eval-only", "--checkpoint-dir", File(directory, "evaluation-only").path,
                "--output", File(directory, "unused.bin").path))
            assertFalse(File(directory, "evaluation-only").exists())
            assertFalse(File(directory, "unused.bin").exists())
        } finally {
            // Only temporary files created by this test are removed.
            directory.walkBottomUp().forEach { it.delete() }
        }
    }
}
