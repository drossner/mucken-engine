# Bidding and scoring: this table's house rules

These are explicit house rules, not a claim that every Mucken table plays alike.
The authoritative implementation lives in `model/Contract.kt` and
`functions/ContractFunctions.kt`, without Ktor or frontend dependencies.

## Dealer and bidding

- Choose the first dealer once. Advance one fixed seat clockwise on the next game.
- Vorhand is left of the dealer: Vorhand bids first, dealer last. Vorhand also
  leads the first trick, regardless of who wins the bidding. Afterwards the
  winner of each trick leads. Players and teams do not change seats.
- `PASS` ("Weiter") is distinct from a Muck declaration.

| Increasing rank | Base value |
|---|---:|
| Muck | 2 |
| Wenz | 3 |
| Schneider Muck | 4 |
| Schneider Wenz | 5 |
| Schwarz Muck | 7 |
| Schwarz Wenz | 8 |

Only a higher-ranked bid may overcall the current contract. The current highest
caller cannot overcall their own declaration.

Everyone gets a turn in the first clockwise round. If a contract was overcalled,
another **complete round from Vorhand** follows, including earlier passers and
overcalled players. Repeat until a round has no overcall. The increasing finite
ranking prevents endless escalation. All pass without any declaration produces
Pflichtmuck.

Game declarations take place in these ordered bidding rounds, before card play.
Once play begins the contract's trump rules cannot change mid-trick.
Geier, Sup, and Hirsch are not part of this agreed six-bid variant.

## Kontra and Re

- Kontra may be declared by either player of the opposing team.
- Re is the original declaring team's answer to Kontra.
- Each announcer must still have all six cards and must not have played their
  own first card. Other players may already have played.
- Kontra can close an ongoing bidding round immediately. No higher game
  declaration is accepted after that. Re can still answer it.
- Kontra doubles, Re doubles again: multipliers 2 and 4.
- No Kontra or Re in Pflichtmuck.

For **normal Muck/Wenz**, the obligated team needs **61** points. Initially that
is the declaring team; Kontra transfers the obligation to the opponents, Re
transfers it back. The obligated team loses a 60:60 result.

For **announced Schneider/Schwarz**, the requirement stays with the **original
declaring team**, regardless of Kontra/Re:

- Schneider: opponents receive **at most 30** points (90:30 succeeds).
- Schwarz: opponents win **no tricks**. A trick of four nines still defeats a
  Schwarz declaration even though it scores zero points.

For example, after Team M announces Schneider Muck and Team D gives Kontra,
75:45 means Team M failed its declaration. Team D wins the doubled value despite
having fewer card points.

## Settlement

- Pflichtmuck is always worth **1** point, even when won Schneider/Schwarz.
  At 60:60 neither team receives points.
- An achieved, **unannounced** Schneider adds **1**.
- Achieved, **unannounced** Schwarz adds a further **1**.
- Already-announced goals are included in the base value, not added twice.
- Apply Kontra/Re **after** adding the automatic bonuses.
- The winning team gains the resulting match points; first to at least 21 wins.

| Result | Match points before counters |
|---|---:|
| Normal Muck, opponents have 31 points | 2 |
| Normal Muck, opponents have 30 points | 3 |
| Normal Muck, all six tricks won | 4 |
| Normal Wenz, all six tricks won | 5 |
| Announced Schneider Muck, all six tricks won | 5 |
| Announced Schneider Wenz, all six tricks won | 6 |
| Announced Schwarz Muck succeeds | 7 |
| Announced Schwarz Wenz succeeds | 8 |

Failure of an announced goal awards the contract value to the opponents. They
do not have to have the larger card-point score. Automatic bonuses are based on
what the winning team actually achieved.

## Use outside the app

The existing `initGame()`, `initGame(randStart = true)`, `step`, `Observation`,
243-feature encoder and trained model format remain available. Card-play-only
training games can leave `game.contract` null and continue using `calculateScore()`.

Contract-aware simulations can opt in:

```kotlin
import io.github.rossner.mucken.engine.agent.BiddingAgent
import io.github.rossner.mucken.engine.functions.*
import io.github.rossner.mucken.engine.model.*
import io.github.rossner.mucken.engine.util.isValidMove

val forehand = PlayerIndex.B
val game = initGame(startPlayer = forehand)
step(game, StateTransfer.InitTransfer)
val auction = Bidding(forehand)
val bidder = BiddingAgent()

while (!auction.completed) {
    val seat = auction.activePlayer!!
    val hand = game.player.first { it.playerIndex == seat }.cards.toList()
    val decision = bidder.decide(hand, seat, auction)
    if (decision.counter != null) auction.counter(seat)
    else auction.announce(seat, decision.bid) // null means PASS
}
startContractPlay(game, auction)

while (game.state == State.RUNNING) {
    val player = game.activePlayer
    // In a real simulator this is where a card-play agent chooses a legal move.
    val counter = bidder.counter(player.cards.toList(), player.playerIndex, game.contract!!)
    if (counter != null && counter == legalCounter(game, player.playerIndex)) {
        announceCounter(game, player.playerIndex, counter)
    }
    val card = player.cards.first { isValidMove(game, it, player) }
    step(game, StateTransfer.CardTransfer(player.playerIndex, listOf(card), TransferType.INPUT))
}
val result = settleContract(game)
```

`settleContract(contract, scores, tricks)` is also available for batch evaluation
of already-completed results. It requires a complete 120-point, six-trick result.

## Bidding AI and limitations

`agent/BiddingAgent.kt` is a small, deterministic, model-free heuristic. It weighs
top-trump control, trump length, aces, and guarded tens. It avoids needless
same-level overcalls of its partner and only declares Schwarz when its own hand
controls all six tricks. Other strength thresholds are conservative heuristics,
**not calibrated probabilities**.

It receives only its own hand and public declarations, never opponents' or its
partner's hands. Seats set to random AI pass and do not give counters.

The existing Muck/Wenz card-play networks are reused; Pflichtmuck uses the Muck
network. The networks are **not retrained or claimed to understand announced
goals**. A separate trainable bidding policy plays complete first-to-21 matches,
using contract settlement and both teams' match scores while keeping these card
networks frozen; see [BIDDING_TRAINING.md](BIDDING_TRAINING.md).
The app now loads `models/bidding_v2.bin` (or `MODEL_PATH_BIDDING`) for greedy,
match-aware bidding and counters. The heuristic is the fallback when the file
is missing. Inference uses only the player's own hand and public declarations,
first-trick cards, and match scores; the training-only critic is not loaded.

## References consulted

- https://de.wikipedia.org/wiki/Mucken_(Kartenspiel)
- https://muckturnier.org/ju-leupoldsgruen/regeln_ju_leupoldsgruen.pdf

These document regional differences. The owner's specified ranking, 7/8-point
Schwarz values, and unchanged Schneider/Schwarz obligation after Kontra take
precedence over differing variants in those sources.
