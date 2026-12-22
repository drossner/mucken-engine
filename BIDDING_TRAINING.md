# Training the bidding agent

The original card-play trainer (`agent/rl/Trainer.kt`, `TrainAndEvaluate.kt`) and
its 243-feature, 24-card checkpoints are unchanged. There are now two entry points:

```bash
# Original card-play trainer: retains its original long-running defaults!
./gradlew trainCards --args='MUCK'

# Separate, much smaller bidding trainer
./gradlew trainBidding --args='--games 20000 --output models/bidding_v1.bin'
```

Run from the repository root with JDK 21. No Python or external ML library is
needed. See all options with `./gradlew trainBidding --args='--help'`.

## What is learned

- **236 → 48 → 24 → 9**, 12,777 parameters.
- Actions: PASS, the six house-rule bids, KONTRA, RE. Invalid actions have exactly
  zero probability. During play PASS means declining the available counter.
- Inputs: own hand, relative seating/Vorhand, public bid history, current
  contract/counters, publicly played cards, board, scores, phase and legal mask.
  The policy never receives another player's hand.
- A fresh run first imitates the existing heuristic for **1,000 games**, giving
  a sensible starting policy. Set `--warmup 0` to disable this.
- Then REINFORCE samples legal actions, mixing **50% self-play** and **50% games
  against the unchanged heuristic**, rotating seats and the learned team.
- Reward is the team's **signed settled match points**, divided by 32. Failed
  announcements, Pflichtmuck draws, bonuses, Kontra and Re all use the engine's
  actual settlement. Raw card points and win rate are not the training reward.
- Batched Adam updates use bounded rewards and gradient clipping. The original
  `NeuralNetwork` optimizer is reused without changing its code or file format.

The existing Muck/Wenz **card-play networks stay frozen**, and are used by both
teams. Pflichtmuck uses the Muck network. Card choices are the highest-logit legal
card. The bidder therefore learns what those particular card agents can achieve,
not what perfect Schneider/Schwarz card play could achieve.

Counter decisions are offered during bidding and immediately before each AI's
own card, as in the app. It does not simulate arbitrary off-turn timing.

## Run, resume, evaluate

Default frozen card checkpoints are `models/rl_muck_model.bin` and
`models/rl_wenz_model.bin`. Override them explicitly when needed:

```bash
./gradlew trainBidding --args='--games 20000 --muck models/rl_muck_model.bin --wenz models/rl_wenz_model.bin'

# Continue for another 20,000 games; no automatic imitation on resume
./gradlew trainBidding --args='--continue models/bidding_v1.bin --games 20000'

# Evaluation only, with a different deal seed; no weights or files are changed
./gradlew trainBidding --args='--continue models/bidding_v1.bin --games 0 --eval-games 2000 --seed 123'
```

Checkpoints include weights **and Adam moments/step**. They are saved after
warm-up and every 2,000 RL games (change with `--checkpoint`). A temporary file
is written completely before replacing the output. Existing card checkpoints
cannot be used as bidding checkpoints. Keep the v1 feature/action ordering when
loading v1 files.

`--seed` makes a run reproducible with the same arguments and card models.
Resuming restores the optimizer, but starts a new random stream and seat
schedule; it is **not** a bit-identical continuation of an interrupted run.

Defaults: batch size 64, learning rate 0.0005, seed 42. A small end-to-end check:

```bash
./gradlew trainBidding --args='--games 128 --warmup 64 --batch-size 16 --eval-games 40 --checkpoint 64 --output /tmp/bidding-smoke.bin'
```

Missing card models fail explicitly. `--random-cards` deliberately substitutes
random **legal** card play, useful for testing but not representative of the app.
It never silently substitutes random play for a missing checkpoint.

## Reading the evaluation

Evaluation is greedy versus the heuristic, using the same deal twice with the
learned team swapped, and rotating Vorhand. It reports:

- **signed match-point difference per game** (primary measure; positive is better);
- win percentage, draws counting half;
- action counts, useful for detecting collapse to always passing or overbidding.

The same evaluation seed is reused for progress reports; those games never
contribute gradients. Use separate seeds and substantially more evaluation games
before deciding whether a model is stronger. A short smoke run demonstrates
functionality, **not** a reliably strong trained bidder. The defaults are starting
settings, not a validated training budget.

## Use outside the app

```kotlin
import io.github.rossner.mucken.engine.agent.rl.bidding.*
import io.github.rossner.mucken.engine.functions.announceCounter

val bidder = RLBiddingAgent.load("models/bidding_v1.bin")
// hand is only this player's six cards; auction is the engine's Bidding instance.
val action = bidder.decide(BiddingObservation.auction(hand, seat, auction))
if (action.counter != null) auction.counter(seat)
else auction.announce(seat, action.bid) // PASS has bid == null

// Before a player's card, while State.RUNNING:
val reply = bidder.decide(BiddingObservation.counter(game, seat, auction))
reply.counter?.let { announceCounter(game, seat, it) }
```

`decide` is greedy by default; `sample` is used during training. The server still
uses the original heuristic bidder. Training does **not** automatically replace
the app's bidding policy or overwrite its card models; evaluate the new bidding
checkpoint before opting into it in an application.
