# Mucken

A Bavarian card game ("Mucken") you can play in your browser against AI opponents.

The AI is powered by a hand-written neural network trained with REINFORCE (policy gradient), without any external ML libraries. The entire engine, training pipeline, and neural network are implemented in Kotlin.

## How to Play

Mucken is a 4-player team trick-taking card game played with a 24-card Bavarian deck (6 values across 4 suits: Eichel, Gruen, Herz, Schellen). Players sit in fixed seats and are divided into two teams:

- **Team M** (seats 1 & 3)
- **Team D** (seats 2 & 4)

Each player is dealt 6 cards. Players take turns playing one card per trick (4 cards per trick, 6 tricks per game). The team that collects more points from tricks wins.

## Quick Start

### Run locally

```bash
# Build frontend (Node.js 24 LTS)
cd web && npm ci && npm run generate && cd ..

# Package the generated frontend, test, build and run (JDK 21)
./gradlew -PfrontendDist=web/.output/public build shadowJar
java -jar build/libs/engine-*-all.jar
```

Open http://localhost:8080 in your browser.

### Run with Docker

```bash
docker build -t mucken .
docker run -p 8080:8080 mucken
```

### Deploy to Fly.io

```bash
fly launch
fly deploy
```

## Architecture

### Backend (Kotlin + Ktor)

- **Game engine**: Mucken trick-taking plus the agreed house-rule bidding, contract goals, and scoring
- **Bidding AI**: Trained 4k-parameter, first-to-21 policy; private-hand heuristic fallback
- **Neural network**: 243 → 128 → 64 → 24 architecture (~41k parameters), trained with REINFORCE + Adam optimizer
- **Web server**: Ktor 3.6.3 with WebSocket-based game sessions
- **Game rooms**: Create/join rooms with a 4-character code, empty seats are filled by AI

Key paths:
- `src/.../engine/` — game engine (model, rules, state machine)
- `src/.../agent/rl/` — neural network, RL agent, training pipeline
- `src/.../agent/rl/bidding/` — independent bidding policy, training and evaluation
- `src/.../server/` — Ktor server, WebSocket protocol, game rooms

### Training agents

The original card-play trainer and models are preserved. For a separate bidding
policy trained using frozen card agents and complete first-to-21 matches:

```bash
./gradlew trainBidding --args='--matches 2000 --output models/bidding_v2.bin'
./gradlew trainBidding --args='--continue models/bidding_v2.bin --matches 2000'
```

See [BIDDING_TRAINING.md](BIDDING_TRAINING.md) for warm-up, evaluation, checkpoint
behavior, and standalone use. The app loads `models/bidding_v2.bin` at startup,
or the file set by `MODEL_PATH_BIDDING`. Restart the server after training to
load updated weights. The original trainer is available via `./gradlew trainCards`.
The bidder sees both match scores and learns from match wins, not surplus points
per deal. v2 uses a compact new input format and needs fresh bidding training;
existing v1 bidding files and all card-play checkpoints are preserved.
The corrected trainer uses PPO, a value baseline, balanced imitation and
exploration regularization to avoid the earlier PASS collapse. Existing v2
policies remain compatible; the training-only critic is saved in a `.value.bin`
sidecar.
As with card-play training, numbered intermediate models go to
`checkpoints/bidding/model_checkpoint_N.bin`; the final model goes to
`models/bidding_v2.bin`. Override these separately with `--checkpoint-dir` and
`--output`.

### Frontend (Nuxt 4 + Vue 3)

- SPA mode, built as static files and served by the backend
- WebSocket communication for real-time gameplay
- Bavarian-style card visuals with inline SVG suit icons
- Lobby with seat selection (pick your team before the game starts)
- Shareable invitations, refresh/reconnect recovery, and remembered player names
- Keyboard-accessible cards, rules and trump reference, move explanations, and last-trick review
- Host-configurable pace, optional 15/30/60-second turn limits, and teaching hints
- A four-seat felt table with your partner opposite, seat-local scores, and card/trick animations
- An original inline-SVG illustrated deck and a shared bidding/play table, with declarations at each seat and clear current/next bidder markers
- Compact bidding controls, with explanations and rules collapsed by default
- Larger, fluid desktop tables and cards, with bidding actions beside the hand on wide screens
- Separate AI auction pacing (normal 1.8 s, fast 1.08 s, relaxed 2.7 s) and a readable latest-announcement display; card-play speed is unchanged
- Round summaries with explicit point awards and progress toward 21 match points
- Real Muck/Wenz declarations, Schneider/Schwarz overcalls, Pflichtmuck, and Kontra/Re with server-validated actions

Animations follow server snapshots rather than delaying gameplay, and respect
the browser's reduced-motion preference. The deck needs no image downloads or external fonts.

Key paths:
- `web/app/pages/` — landing page, game room page
- `web/app/components/` — PlayingCard, SuitIcon, GameBoard, CardHand, etc.
- `web/app/composables/useGameSocket.ts` — WebSocket state management

## Environment Variables

| Variable     | Default                      | Description                |
|-------------|------------------------------|----------------------------|
| `PORT`      | `8080`                       | HTTP server port           |
| `MODEL_PATH_MUCK` | `models/rl_muck_model.bin` | Muck model file |
| `MODEL_PATH_WENZ` | `models/rl_wenz_model.bin` | Wenz model file |
| `MODEL_PATH_BIDDING` | `models/bidding_v2.bin` | Trained bidder; missing file uses the heuristic |
| `ALLOWED_ORIGINS` | Same-origin only | Optional comma-separated browser origins for WebSocket connections |

Missing models fall back to random legal AI moves; hints are explicitly unavailable.
The development frontend on localhost is also accepted when the backend host is localhost.

## Development and tests

Use JDK 21 and Node.js 24 LTS (Nuxt also supports Node 22.22.3+).
Start the backend with `./gradlew run`, then run `npm ci` and `npm run dev`
inside `web/`. Open http://localhost:3000. The Nuxt dev server proxies `/api`
to the backend on port 8080.

```bash
# From the repository root: engine rules and real WebSocket integration tests
./gradlew test

# From web/: frontend type checking and unit tests
npm run typecheck
npm test

# One-time browser/system dependency setup, then desktop + mobile browser tests
npx playwright install --with-deps chromium
npm run test:e2e
```

Also test the production asset-serving path (the Nuxt dev server cannot catch
Ktor routing or JAR-packaging regressions):

```bash
# In web/
npm run generate
# From the repository root
./gradlew -PfrontendDist=web/.output/public shadowJar
# In web/ (uses port 18090)
npm run test:production
```

Browser tests start their own backend and Nuxt server on ports 18081 and 13000,
so a running app on 8080 is left alone. Override them with `MUCKEN_TEST_BACKEND_PORT`
and `MUCKEN_TEST_FRONTEND_PORT` if needed. Tests cover invitations, keyboard controls, refreshes during bidding
and play, and a complete four-player game. Backend tests also cover private
rejoin tokens, concurrent joins, host migration, idle expiry, and game invariants.
CI runs the same checks.

The UI suite also covers 320px layouts, reduced motion, seat positioning, bidding
descriptions, and win/loss/draw/match summaries. A custom frontend WebSocket
endpoint can be set with `NUXT_PUBLIC_GAME_SOCKET_URL` when building the frontend;
otherwise production uses the page's own origin. For local API proxying,
`MUCKEN_DEV_BACKEND_URL` defaults to `http://localhost:8080`.

## Multiplayer lifecycle and deployment

- Each guest seat gets a private reconnect token. It is stored in **sessionStorage**
  (per browser tab), never in invitation URLs. Names are not credentials.
  Refreshing in the same tab restores the full phase, hand, legal actions, and result.
  Names alone are remembered in localStorage. If browser storage is disabled,
  live play works but refresh recovery is unavailable.
- A transient disconnect reserves the seat. The KI takes over the current action
  after a 10-second grace period (or the remaining configured turn time, if shorter).
  Rejoining restores human control; refreshing does not extend an existing turn timer.
  Explicitly leaving invalidates the token and frees the seat. New players can
  only join in the lobby; active-game vacancies are played by AI.
- The host role transfers to a connected player on departure, including mid-game.
  All room changes and timed transitions are serialized. Room jobs are cancelled
  on expiry or application shutdown. Rooms expire after 30 minutes without client
  activity, with cleanup running every minute.
- WebSocket messages are limited to 4 KiB and 30 messages per 10 seconds per
  connection. The server caps rooms at 1,000, concurrent sockets at 1,000,
  and sockets per transport address at 64 (120 new connections/minute).
  These are basic abuse controls, not DDoS protection. Behind a shared proxy,
  transport-address limits aggregate clients; add appropriately configured edge
  limits for production. The app deliberately does not trust arbitrary forwarded IP headers.
- `/health` is a lightweight health endpoint.
- **Rooms remain in memory.** Run one backend instance: restarts/deployments lose
  active games. Multi-instance hosting needs shared room state or routing affinity.
  Ship the frontend and backend together: the token/snapshot protocol replaces
  the old name-based reconnect protocol; old clients must reload.

The in-app guide and [BIDDING_RULES.md](BIDDING_RULES.md) document the precise
house rules, boundaries, bonus arithmetic, and standalone engine API. Declared
games do not draw; only Pflichtmuck at 60:60 scores no match points.
The first team to reach 21 wins. Regional variants may differ.

The dealer is selected once, then rotates one seat clockwise on each next game.
Vorhand bids and leads first; the dealer bids last. Host migration and reconnects
do not alter these roles. Overcalls open another full clockwise bidding round.

Game declarations now send `PASS` separately from `MUCK`. Ship frontend and
backend together; old clients using `MUCK` to mean "Weiter" are incompatible.

## Tech Stack

- **Language**: Kotlin 2.5, JVM 21
- **Backend**: Ktor 3.6.3, Netty, kotlinx.serialization
- **Frontend**: Nuxt 4, Vue 3, TypeScript, Vue Router 5
- **Build**: Gradle 9.8.1, Shadow JAR
- **Deploy**: Multi-stage Dockerfile, Fly.io
