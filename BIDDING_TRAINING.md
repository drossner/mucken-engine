# Training the bidding agent

The original card-play trainer (`agent/rl/Trainer.kt`, `TrainAndEvaluate.kt`) and
its 243-feature, 24-card checkpoints are unchanged. There are now two entry points:

```bash
# Original card-play trainer: retains its original long-running defaults!
./gradlew trainCards --args='MUCK'

# Separate, much smaller bidding trainer
./gradlew trainBidding --args='--matches 2000 --output models/bidding_v2.bin'
```

Run from the repository root with JDK 21. No Python or external ML library is
needed. See all options with `./gradlew trainBidding --args='--help'`.

## What is learned

- **103 → 32 → 16 → 9**, 4,009 parameters.
- Actions: PASS, the six house-rule bids, KONTRA, RE. Invalid actions have exactly
  zero probability. During play PASS means declining the available counter.
- Inputs: own hand (24), current contract (7), caller (4), Vorhand (4), latest
  declaration per seat (28), counter announcements (8), first-trick board (24),
  phase/auction round (2), and **own/opponent match scores divided by 21 (2)**.
  That is 79 auction/match features plus 24 early-card features. No redundant
  play history, card-point scores, or legal-mask inputs. Masking happens only
  at the policy output. The policy never receives another player's hand.
- A fresh run first imitates the existing heuristic for **100 complete matches**,
  providing initial guidance, not a guarantee of sensible play. Set `--warmup 0`
  to disable this. The heuristic itself remains score-blind.
- Then PPO samples legal actions, mixing **50% self-play** and **50% matches
  against the unchanged heuristic**, rotating seats and the learned team.
- Every episode plays **complete deals until one team reaches at least 21**.
  Match scores carry across deals and Vorhand advances one clockwise seat each
  deal. Each deal still uses actual contract settlement: failed announcements,
  Pflichtmuck draws, bonuses, Kontra and Re.
- Reward is **+1 for winning the entire match, -1 for losing**, assigned to every
  recorded bidding decision of that team across all deals. There is no discount,
  per-deal point reward, or surplus-point bonus. Winning 21:20 and 48:0 give the
  same reward. Drawn deals award no points and the match continues.
- A separate small value network estimates the expected final match outcome
  from the player's visible state. PPO learns from **outcome minus that estimate**,
  rather than crediting every PASS with the same unadjusted match result.
- PPO uses clipped probability-ratio updates, four optimization epochs per
  rollout batch, decision minibatches, gradient clipping, and a KL early stop.
  Entropy regularization maintains exploration. A small **class-balanced
  heuristic anchor** discourages collapse without forbidding other actions.
- Imitation also uses class-balanced decision minibatches: frequent PASS labels
  no longer swamp the less frequent bids. The old implementation made just one
  update per match batch, often too little warm-up before RL.
- The task reward remains match win/loss; entropy and the heuristic anchor are
  explicit training regularizers, not extra points awarded for declarations.
  Tune them with `--entropy` and `--anchor` (defaults 0.02 each).
- Inference still uses only the 4,009-parameter actor. The training-only critic
  adds 3,873 parameters. Adam and the original network checkpoint format are
  reused; explicit logit backpropagation was added without changing the existing
  card-policy gradient behavior.

The existing Muck/Wenz **card-play networks stay frozen**, and are used by both
teams. Pflichtmuck uses the Muck network. Card choices are the highest-logit legal
card. The bidder therefore learns what those particular card agents can achieve,
not what perfect Schneider/Schwarz card play could achieve.

Counter decisions are offered during bidding and immediately before each AI's
own card, as in the app. It does not simulate arbitrary off-turn timing.

## Does it actually play the games?

Yes. The bidder chooses declarations, then frozen card agents play all **24
cards / six tricks** through the engine's `step` function. `settleContract` checks
the completed result. The winner receives match points; then the next deal is
played with the updated scoreboard. Only reaching 21 ends an episode.

The policy sees that scoreboard during bidding **and** counter decisions. This
makes score-dependent strategy learnable: at 20 points, a safe one-point win can
be enough; when trailing an opponent on 20, avoiding risk need not be best.
This is a training objective and capability, not a claim that a smoke-trained
network already plays such situations well.

## Run, resume, evaluate

Default frozen card checkpoints are `models/rl_muck_model.bin` and
`models/rl_wenz_model.bin`. Override them explicitly when needed:

```bash
./gradlew trainBidding --args='--matches 2000 --muck models/rl_muck_model.bin --wenz models/rl_wenz_model.bin'

# Continue for another 2,000 full matches; no automatic imitation on resume
./gradlew trainBidding --args='--continue models/bidding_v2.bin --matches 2000'

# Evaluation only, with a different deal seed; no weights or files are changed
./gradlew trainBidding --args='--continue models/bidding_v2.bin --matches 0 --eval-matches 400 --seed 123'

# Inspect a full match: each deal's card scores, tricks, settlement and match score
./gradlew trainBidding --args='--continue models/bidding_v2.bin --matches 0 --eval-matches 20 --show-match'

# Endgame evaluation: both teams need just one decisive deal
./gradlew trainBidding --args='--continue models/bidding_v2.bin --matches 0 --eval-matches 200 --eval-score 20:20'

# Leading and trailing scenarios, reported separately by own:opponent score
./gradlew trainBidding --args='--continue models/bidding_v2.bin --matches 0 --eval-matches 200 --eval-score 20:10'
```

Like the card-play trainer, numbered intermediate checkpoints go into
**`checkpoints/bidding/model_checkpoint_1.bin`**, `model_checkpoint_2.bin`, etc.
They include weights **and Adam moments/step**, and are saved after warm-up and
every 200 RL matches (change with `--checkpoint`). Numbering continues after any
existing files, rather than overwriting them.

The **final model** is saved separately to **`models/bidding_v2.bin`** only when
training finishes. `--output` changes that final path; **`--checkpoint-dir PATH`**
changes the intermediate checkpoint folder. After an interrupted run, resume
from one of the numbered checkpoint files:

```bash
./gradlew trainBidding --args='--continue checkpoints/bidding/model_checkpoint_10.bin --matches 2000'
```

Individual files are written completely to temporary files before moving them
into place. Existing card checkpoints cannot be used as bidding checkpoints.

The value network is saved beside the policy as **`<policy path>.value.bin`**,
including its own Adam state, and loaded automatically on continuation. Existing
v2 actor files are still compatible. If their critic file is absent, a neutral
critic is initialized; the actor is not reset. No new checkpoint directory is
necessary. Copy both files when moving a new checkpoint.

**v2 requires fresh bidding training.** The old score-blind v1 architecture and
objective are incompatible; v1 files are rejected, not modified or silently
reinterpreted. The new default output is `models/bidding_v2.bin`, so any existing
`models/bidding_v1.bin` is preserved. Original **card-play** checkpoints remain
compatible and are reused. Deal-count options `--games`/`--eval-games` have been
replaced by explicit `--matches`/`--eval-matches`.

`--seed` makes a run reproducible with the same arguments and card models.
Resuming restores the optimizer, but starts a new random stream and seat
schedule; it is **not** a bit-identical continuation of an interrupted run.

Defaults: batch size 16 matches, learning rate 0.0005, seed 42. A small end-to-end check:

```bash
./gradlew trainBidding --args='--matches 16 --warmup 8 --batch-size 4 --eval-matches 8 --checkpoint 8 --show-match --checkpoint-dir /tmp/bidding-match-checkpoints --output /tmp/bidding-match-smoke.bin'
```

Missing card models fail explicitly. `--random-cards` deliberately substitutes
random **legal** card play, useful for testing but not representative of the app.
It never silently substitutes random play for a missing checkpoint.

## Reading the evaluation

Evaluation is greedy versus the heuristic, using the same **deck schedule** twice
with the learned team swapped, and rotating Vorhand. Match lengths may differ.
`--eval-score` affects evaluation only; training always starts matches at 0:0.
Reports include:

- **match win percentage** (primary measure);
- wins broken down by own:opponent starting scores for endgame evaluations;
- complete match/deal counts and final point difference (diagnostic only);
- action counts, useful for detecting collapse to always passing or overbidding.
- both **greedy** and **sampled-policy** match wins (sampling is used in training);
- mean entropy and mean P(PASS), excluding states where PASS is forced.

Use `--greedy-eval-only` to skip the second evaluation when speed matters.

The same evaluation seed is reused for progress reports; those games never
contribute gradients. Use separate seeds and substantially more evaluation matches
before deciding whether a model is stronger. A short smoke run demonstrates
functionality, **not** a reliably strong trained bidder. The defaults are starting
settings, not a validated training budget.

## If a run collapses to PASS

The old plain-REINFORCE trainer could settle at approximately 10–11% wins against
the heuristic while almost never declaring a game. **That is a training failure,
not evidence that it needs a fresh checkpoint folder or simply more matches.**
The sparse reward was noisy, there was no learned value baseline or entropy
term, and frequent PASS examples dominated the weak imitation warm-up.

Stop the old training process before continuing with the corrected trainer.
An existing v2 policy can be repaired in the same directory; use a different
filename if you want to retain the original:

```bash
./gradlew trainBidding --args='--continue models/bidding_v2.bin --warmup 200 --matches 2000 --output models/bidding_v2_repaired.bin'
```

Inspect greedy **and** sampled wins, declarations, entropy, and P(PASS), then
evaluate on separate seeds. The heuristic anchor is a safety regularizer, not
proof that the learned bidder is stronger; do not conclude that from a tiny
validation set or from imitation alone.

## Use outside the app

```kotlin
import io.github.rossner.mucken.engine.agent.rl.bidding.*
import io.github.rossner.mucken.engine.functions.announceCounter

import io.github.rossner.mucken.engine.model.MatchScore

val bidder = RLBiddingAgent.load("models/bidding_v2.bin")
val scoreboard = MatchScore(m = 20, d = 10) // actual persistent application scores
// hand is only this player's six cards; auction is the engine's Bidding instance.
val action = bidder.decide(BiddingObservation.auction(hand, seat, auction, scoreboard))
if (action.counter != null) auction.counter(seat)
else auction.announce(seat, action.bid) // PASS has bid == null

// Before a player's card, while State.RUNNING:
val reply = bidder.decide(BiddingObservation.counter(game, seat, auction, scoreboard))
reply.counter?.let { announceCounter(game, seat, it) }
```

For an auditable full simulation:

```kotlin
val report = BiddingTrainer(bidder, frozenCardNetworks).simulateMatch(seed = 42)
println(report.finalScore)
report.deals.forEach { println("${it.before} -> ${it.after}: ${it.settlement}") }
```

`BiddingObservation` requires the match scoreboard explicitly, so applications
cannot silently default to a score-blind bidder. `MatchScore.award` applies a
settled deal and rejects additional awards once the match is won.

`decide` is greedy by default; `sample` is used during training. The app loads
`models/bidding_v2.bin` at startup (override with `MODEL_PATH_BIDDING`) and uses
greedy bids/counters for smart AI seats, including the actual persistent match
score. Only the actor file is needed; the value sidecar is training-only.

The app also chooses the highest-logit legal card for smart seats, matching
the frozen card policies used during bidding training/evaluation. Random AI
seats still pass during bidding, do not counter, and play random legal cards.
A missing bidding file falls back to the heuristic; incompatible files fail
startup explicitly rather than silently selecting the wrong model.

Restart the server to load a newly trained file. Training itself never mutates
the running server's in-memory weights or the card-play checkpoints.
