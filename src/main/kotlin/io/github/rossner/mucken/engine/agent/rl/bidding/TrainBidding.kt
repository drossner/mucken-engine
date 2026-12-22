package io.github.rossner.mucken.engine.agent.rl.bidding

import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import io.github.rossner.mucken.engine.model.GameType
import java.io.File
import kotlin.random.Random

/** Separate entry point: never replaces or writes to the original card-play models. */
fun main(args: Array<String>) {
    if ("--help" in args) {
        println("""
            ./gradlew trainBidding --args='--games 20000 --output models/bidding_v1.bin'
              --games N          additional RL games (default 20000; 0 evaluates only)
              --warmup N         heuristic imitation games (default 1000 fresh, 0 on resume)
              --batch-size N     Adam batch size (default 64)
              --eval-games N     paired held-out games vs heuristic (default 400; even)
              --checkpoint N     save/report interval in RL games (default 2000)
              --continue PATH    load a bidding checkpoint, including Adam state
              --output PATH      bidding checkpoint (default models/bidding_v1.bin)
              --muck PATH        frozen card model (default models/rl_muck_model.bin)
              --wenz PATH        frozen card model (default models/rl_wenz_model.bin)
              --random-cards     explicitly use random legal card play instead
              --learning-rate X  Adam rate (default 0.0005)
              --seed N           reproducible run seed (default 42)
        """.trimIndent())
        return
    }
    val options = mutableMapOf<String, String>()
    val flags = setOf("--random-cards")
    val names = setOf("--games", "--warmup", "--batch-size", "--eval-games", "--checkpoint",
        "--continue", "--output", "--muck", "--wenz", "--learning-rate", "--seed")
    var index = 0
    while (index < args.size) {
        val key = args[index++]
        require(key in flags || key in names) { "Unknown option: $key (see --help)" }
        require(key !in options) { "Duplicate option: $key" }
        options[key] = if (key in flags) "true" else {
            require(index < args.size) { "Missing value for $key" }
            args[index++]
        }
    }
    fun int(name: String, default: Int) = options[name]?.toInt() ?: default
    val games = int("--games", 20_000)
    val warmup = int("--warmup", if ("--continue" in options || games == 0) 0 else 1000)
    val batch = int("--batch-size", 64)
    val evaluation = int("--eval-games", 400)
    val checkpoint = int("--checkpoint", 2000)
    val seed = int("--seed", 42)
    require(games >= 0 && warmup >= 0 && batch > 0 && checkpoint > 0)
    require(games > 0 || warmup == 0) { "--games 0 is evaluation-only; do not specify a warm-up" }
    require(evaluation > 0 && evaluation % 2 == 0)
    val output = File(options["--output"] ?: "models/bidding_v1.bin").canonicalFile
    val paths = mapOf(
        GameType.MUCK to File(options["--muck"] ?: "models/rl_muck_model.bin").canonicalFile,
        GameType.WENZ to File(options["--wenz"] ?: "models/rl_wenz_model.bin").canonicalFile
    )
    require(output !in paths.values) { "Bidding output must not overwrite a card-play model" }
    if (output.exists() && (games > 0 || warmup > 0)) {
        // Refuse to overwrite an existing card checkpoint (or unrelated file),
        // even when it is not one of the selected frozen model paths.
        RLBiddingAgent.load(output.path)
    }
    val networks = if ("--random-cards" in options) {
        println("WARNING: using random card play. These bidding results do not represent trained card agents.")
        emptyMap()
    } else paths.mapValues { (_, file) ->
        require(file.isFile) { "Missing frozen card model: $file. Supply --muck/--wenz or explicitly use --random-cards." }
        NeuralNetwork().also { it.load(file.path) }
    }
    val agent = options["--continue"]?.let { RLBiddingAgent.load(it, Random(seed)) }
        ?: RLBiddingAgent(RLBiddingAgent.newNetwork(Random(seed)), Random(seed + 1))
    val trainer = BiddingTrainer(agent, networks,
        options["--learning-rate"]?.toDouble() ?: 0.0005, Random(seed + 2))
    println("Bidding v1: ${agent.network.parameterCount()} parameters. Card models remain frozen.")
    fun evaluate(label: String) {
        val stats = trainer.evaluate(evaluation, seed xor 0x5EED)
        println("$label vs heuristic: %.3f signed match points/game, %.1f%% wins (draws half)"
            .format(stats.meanMatchPointDifference, stats.winRate * 100))
        println("Actions: ${stats.actions}")
    }
    fun save() {
        output.parentFile.mkdirs()
        // Write completely before replacing the previous checkpoint.
        val temporary = File.createTempFile("bidding-", ".bin", output.parentFile)
        try {
            agent.save(temporary.path)
            java.nio.file.Files.move(temporary.toPath(), output.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
        println("Bidding checkpoint: $output")
    }
    evaluate("Before training")
    if (warmup > 0) {
        trainer.train(warmup, batch, imitate = true)
        save()
        evaluate("After $warmup imitation games")
    }
    var completed = 0
    while (completed < games) {
        val count = minOf(checkpoint, games - completed)
        val stats = trainer.train(count, batch)
        completed += count
        println("Trained $completed/$games RL games; Adam t=${agent.network.adamT}; actions=${stats.actions}")
        save()
        evaluate("After $completed RL games")
    }
}
