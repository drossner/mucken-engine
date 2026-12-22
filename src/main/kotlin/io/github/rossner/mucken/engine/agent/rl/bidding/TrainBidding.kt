package io.github.rossner.mucken.engine.agent.rl.bidding

import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import io.github.rossner.mucken.engine.model.GameType
import io.github.rossner.mucken.engine.model.MatchScore
import java.io.File
import kotlin.random.Random

/** Separate entry point: never replaces or writes to the original card-play models. */
fun main(args: Array<String>) {
    if ("--help" in args) {
        println("""
            ./gradlew trainBidding --args='--matches 2000 --output models/bidding_v2.bin'
              --matches N        additional first-to-21 matches (default 2000; 0 evaluates only)
              --warmup N         heuristic imitation matches (default 100 fresh, 0 on resume)
              --batch-size N     Adam batch size in complete matches (default 16)
              --eval-matches N   paired matches vs heuristic (default 100; even)
              --eval-score M:D   initial evaluation score (default 0:0; try 20:20 or 20:10)
              --show-match       print one complete evaluation match, deal by deal
              --checkpoint N     save/report interval in RL matches (default 200)
              --checkpoint-dir P numbered checkpoints (default checkpoints/bidding)
              --continue PATH    load a bidding checkpoint, including Adam state
              --output PATH      final bidding model (default models/bidding_v2.bin)
              --muck PATH        frozen card model (default models/rl_muck_model.bin)
              --wenz PATH        frozen card model (default models/rl_wenz_model.bin)
              --random-cards     explicitly use random legal card play instead
              --learning-rate X  Adam rate (default 0.0005)
              --ppo-epochs N     repeated clipped updates per rollout batch (default 4)
              --minibatch N      decision minibatch size (default 128)
              --entropy X        exploration regularization (default 0.02)
              --anchor X         class-balanced heuristic regularization (default 0.02)
              --greedy-eval-only  skip additional sampled-policy evaluation
              --seed N           reproducible run seed (default 42)
        """.trimIndent())
        return
    }
    val options = mutableMapOf<String, String>()
    val flags = setOf("--random-cards", "--show-match", "--greedy-eval-only")
    val names = setOf("--matches", "--warmup", "--batch-size", "--eval-matches", "--eval-score", "--checkpoint",
        "--continue", "--output", "--muck", "--wenz", "--learning-rate", "--seed",
        "--ppo-epochs", "--minibatch", "--entropy", "--anchor", "--checkpoint-dir")
    var index = 0
    while (index < args.size) {
        val key = args[index++]
        require(key !in setOf("--games", "--eval-games")) {
            "Training now runs first-to-21 matches. Use --matches/--eval-matches instead of deal counts."
        }
        require(key in flags || key in names) { "Unknown option: $key (see --help)" }
        require(key !in options) { "Duplicate option: $key" }
        options[key] = if (key in flags) "true" else {
            require(index < args.size) { "Missing value for $key" }
            args[index++]
        }
    }
    fun int(name: String, default: Int) = options[name]?.toInt() ?: default
    val matches = int("--matches", 2000)
    val warmup = int("--warmup", if ("--continue" in options || matches == 0) 0 else 100)
    val batch = int("--batch-size", 16)
    val evaluation = int("--eval-matches", 100)
    val checkpoint = int("--checkpoint", 200)
    val seed = int("--seed", 42)
    require(matches >= 0 && warmup >= 0 && batch > 0 && checkpoint > 0)
    require(matches > 0 || warmup == 0) { "--matches 0 is evaluation-only; do not specify a warm-up" }
    require(evaluation > 0 && evaluation % 2 == 0)
    val scoreParts = (options["--eval-score"] ?: "0:0").split(':')
    require(scoreParts.size == 2) { "--eval-score must be M:D" }
    val evaluationScore = MatchScore(scoreParts[0].toInt(), scoreParts[1].toInt())
    require(evaluationScore.winner == null) { "Evaluation must start before either team reaches 21" }
    val output = File(options["--output"] ?: "models/bidding_v2.bin").canonicalFile
    val valueOutput = File("${output.path}.value.bin").canonicalFile
    val checkpointDirectory = File(options["--checkpoint-dir"] ?: "checkpoints/bidding").canonicalFile
    val paths = mapOf(
        GameType.MUCK to File(options["--muck"] ?: "models/rl_muck_model.bin").canonicalFile,
        GameType.WENZ to File(options["--wenz"] ?: "models/rl_wenz_model.bin").canonicalFile
    )
    require(output !in paths.values) { "Bidding output must not overwrite a card-play model" }
    require(valueOutput !in paths.values) { "Value output must not overwrite a card-play model" }
    if (output.exists() && (matches > 0 || warmup > 0)) {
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
    val valueNetwork = BiddingOptimizer.newValueNetwork(Random(seed + 3))
    if (valueOutput.exists() && matches > 0) {
        BiddingOptimizer.newValueNetwork(Random(0)).load(valueOutput.path)
    }
    options["--continue"]?.let { path ->
        val valueFile = File("$path.value.bin")
        if (valueFile.exists()) valueNetwork.load(valueFile.path)
        else println("No value baseline checkpoint; starting a new critic. The v2 policy remains compatible.")
    }
    val trainer = BiddingTrainer(agent, networks,
        options["--learning-rate"]?.toDouble() ?: 0.0005, Random(seed + 2), valueNetwork,
        epochs = int("--ppo-epochs", 4), minibatchSize = int("--minibatch", 128),
        entropyWeight = options["--entropy"]?.toDouble() ?: 0.02,
        anchorWeight = options["--anchor"]?.toDouble() ?: 0.02)
    println("Bidding v2: ${agent.network.parameterCount()} parameters, first to 21. Card models remain frozen.")
    println("Checkpoints: $checkpointDirectory")
    println("Final model: $output")
    fun evaluate(label: String) {
        for (greedy in if ("--greedy-eval-only" in options) listOf(true) else listOf(true, false)) {
            val stats = trainer.evaluate(evaluation, seed xor 0x5EED, evaluationScore, greedy = greedy)
            println("$label [${if (greedy) "greedy" else "sampled"}] vs heuristic, starting ${evaluationScore.m}:${evaluationScore.d}: %.1f%% match wins; %d matches, %d fully played deals"
                .format(stats.matchWinRate * 100, stats.matches, stats.deals))
            println("Actions: ${stats.actions}")
            println("Non-forced decisions: mean entropy=%.3f, mean P(PASS)=%.3f"
                .format(stats.meanEntropy, stats.meanPassProbability))
            println("Match win rates by own:opponent starting score: ${stats.winRateByStartingScore}")
            if (greedy && stats.actions.keys.none { it.bid != null }) {
                println("WARNING: greedy policy made no game declarations. More matches alone may not fix a collapsed policy.")
            }
        }
    }
    fun saveNetwork(network: NeuralNetwork, file: File) {
        file.parentFile.mkdirs()
        // Write completely before replacing the previous checkpoint.
        val temporary = File.createTempFile("bidding-", ".bin", file.parentFile)
        try {
            network.save(temporary.path)
            java.nio.file.Files.move(temporary.toPath(), file.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }
    fun saveCheckpoint() {
        val file = nextBiddingCheckpoint(checkpointDirectory, setOf(output, valueOutput))
        saveNetwork(valueNetwork, File("${file.path}.value.bin"))
        saveNetwork(agent.network, file)
        println("Bidding checkpoint: $file (value baseline: ${file.path}.value.bin)")
    }
    evaluate("Before training")
    if (warmup > 0) {
        trainer.train(warmup, batch, imitate = true)
        saveCheckpoint()
        evaluate("After $warmup imitation matches")
    }
    var completed = 0
    while (completed < matches) {
        val count = minOf(checkpoint, matches - completed)
        val stats = trainer.train(count, batch)
        completed += count
        println("Trained $completed/$matches RL matches (${stats.deals} deals this interval); actor Adam t=${agent.network.adamT}; sampled actions=${stats.actions}")
        saveCheckpoint()
        evaluate("After $completed RL matches")
    }
    if (matches > 0) {
        saveNetwork(valueNetwork, valueOutput)
        saveNetwork(agent.network, output)
        println("Final bidding model: $output (value baseline: $valueOutput)")
    }
    if ("--show-match" in options) {
        val report = trainer.simulateMatch(seed, initialScore = evaluationScore)
        report.deals.forEachIndexed { index, deal ->
            println("Deal ${index + 1}, Vorhand ${deal.forehand}: ${deal.contract.commonName} x${deal.contract.multiplier}; " +
                "cards ${deal.cardScores}; tricks ${deal.tricks}; winner ${deal.settlement.winningTeam ?: "draw"} " +
                "+${deal.settlement.points}; match ${deal.before.m}:${deal.before.d} -> ${deal.after.m}:${deal.after.d}")
        }
        println("Match winner: ${report.winner}, final ${report.finalScore.m}:${report.finalScore.d}")
    }
}

/** Continue numbering in an existing folder; never replace an earlier checkpoint. */
internal fun nextBiddingCheckpoint(
    directory: File = File("checkpoints/bidding"),
    reserved: Set<File> = emptySet()
): File {
    val pattern = Regex("""model_checkpoint_(\d+)\.bin(?:\.value\.bin)?""")
    var number = (directory.listFiles().orEmpty().mapNotNull {
        pattern.matchEntire(it.name)?.groupValues?.get(1)?.toLongOrNull()
    }.maxOrNull() ?: 0L) + 1
    val excluded = reserved.map { it.canonicalFile }.toSet()
    while (true) {
        val file = File(directory, "model_checkpoint_${number++}.bin").canonicalFile
        val value = File("${file.path}.value.bin")
        if (!file.exists() && !value.exists() && file !in excluded && value !in excluded) return file
    }
}
