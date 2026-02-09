# Continue Training Guide

## Overview

The enhanced training script now supports loading an existing model and continuing training from that checkpoint. This preserves the Adam optimizer state (momentum & velocity) for smooth continued learning.

## Command-Line Usage

### Fresh Training (as before)
```bash
./gradlew run --args="MUCK"
./gradlew run --args="WENZ"
```

### Continue Training from Saved Model
```bash
./gradlew run --args="MUCK --continue models/rl_muck_model.bin"
./gradlew run --args="WENZ --continue checkpoints/wenz/model_checkpoint_500.bin"
```

## What Happens When Continuing

1. **Loads the specified model** - weights, biases, and Adam state (m, v, t)
2. **Saves baseline copy** - original model saved to `models/rl_<type>_baseline.bin`
3. **Initial evaluation**:
   - vs Random: measures current skill level
   - vs Original: baseline comparison (should be ~50% initially)
4. **Training proceeds** with all optimizer state preserved
5. **Checkpoint evaluations** now include both:
   - Win rate vs random (absolute skill)
   - Win rate vs original (improvement metric)
6. **Final report** indicates if continued training improved the model

## Example Session

```bash
$ ./gradlew run --args="MUCK --continue models/rl_muck_model.bin"

=== Training game type: Muck ===
Checkpoints: checkpoints/muck
Final model: models/rl_muck_model.bin
Continuing from: models/rl_muck_model.bin

=== Loading existing model ===
Network loaded from models/rl_muck_model.bin (Adam t=125000)
Loaded model from models/rl_muck_model.bin
Saved baseline copy to models/rl_muck_baseline.bin

=== Baseline (current network vs random) ===
Current RL win rate vs random: 66.9%

=== Baseline (current network vs original) ===
Current network win rate vs original: 50.1%

=== Training (16 workers, 512 games/batch, 70% self-play, 30% vs random) ===
Games: 5000 | M wins: 67.2% | baseline: 0.42
  -> Eval vs random: 67.8% win rate
  -> Eval vs original: 51.2% win rate

[... training continues ...]

=== Final Evaluation (5000 games vs random) ===
Final RL win rate vs random: 69.5%

=== Final Evaluation (5000 games vs original) ===
Final win rate vs original: 54.8%

SUCCESS: Continued training improved the model!
```

## Use Cases

### 1. **Fine-tuning after plateau**
Your model reached 67% vs random and stopped improving. Continue training with different hyperparameters or more games.

### 2. **Resume interrupted training**
Training was stopped early. Resume from the last checkpoint.

### 3. **Incremental improvement**
Train in shorter sessions, evaluate progress, adjust strategy.

### 4. **A/B testing**
Try different training regimes (more self-play, different reward weights) starting from same baseline.

## Evaluation Metrics

### vs Random
- Measures absolute skill level
- Should be >55% for useful agent
- Current best: ~67% for MUCK

### vs Original (only when continuing)
- Measures improvement from continued training
- ~50% = no change
- >55% = significant improvement
- <45% = model got worse (consider reverting)

## Tips

1. **Save checkpoints frequently** - set `checkpoints` variable in code
2. **Monitor both metrics** - vs random for skill, vs original for improvement
3. **Compare training curves** - did win rate vs random increase?
4. **Revert if worse** - if final vs original <45%, use baseline instead
5. **Adjust hyperparameters** - try lower learning rate for fine-tuning

## Technical Details

### What Gets Saved/Loaded
- Weights (W1, W2, W3) and biases (b1, b2, b3)
- Adam first moment estimates (m)
- Adam second moment estimates (v)
- Adam timestep counter (t)

### Why This Matters
Adam's momentum helps training converge smoothly. Loading these states means continued training picks up exactly where it left off, without "forgetting" the optimization trajectory.

### Architecture Must Match
Can only load models with same architecture:
- Input: 243 features
- Hidden1: 128 neurons
- Hidden2: 64 neurons
- Output: 24 cards

Loading a model with different dimensions will fail with clear error message.
