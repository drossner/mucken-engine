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
# Build frontend
cd web && npm install && npx nuxt generate && cd ..

# Copy frontend into backend resources
cp -r web/.output/public/ src/main/resources/static/

# Build and run
./gradlew shadowJar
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

- **Game engine**: Complete Mucken rules implementation (trick-taking, scoring, trump logic)
- **Neural network**: 243 → 128 → 64 → 24 architecture (~41k parameters), trained with REINFORCE + Adam optimizer
- **Web server**: Ktor 3.0.3 with WebSocket-based game sessions
- **Game rooms**: Create/join rooms with a 4-character code, empty seats are filled by AI

Key paths:
- `src/.../engine/` — game engine (model, rules, state machine)
- `src/.../agent/rl/` — neural network, RL agent, training pipeline
- `src/.../server/` — Ktor server, WebSocket protocol, game rooms

### Frontend (Nuxt 3 + Vue 3)

- SPA mode, built as static files and served by the backend
- WebSocket communication for real-time gameplay
- Bavarian-style card visuals with inline SVG suit icons
- Lobby with seat selection (pick your team before the game starts)

Key paths:
- `web/app/pages/` — landing page, game room page
- `web/app/components/` — PlayingCard, SuitIcon, GameBoard, CardHand, etc.
- `web/app/composables/useGameSocket.ts` — WebSocket state management

## Environment Variables

| Variable     | Default                      | Description                |
|-------------|------------------------------|----------------------------|
| `PORT`      | `8080`                       | HTTP server port           |
| `MODEL_PATH`| `models/rl_final_model.bin`  | Path to trained model file |

## Tech Stack

- **Language**: Kotlin 2.0, JVM 21
- **Backend**: Ktor 3.0.3, Netty, kotlinx.serialization
- **Frontend**: Nuxt 3, Vue 3, TypeScript
- **Build**: Gradle 8.10, Shadow JAR
- **Deploy**: Multi-stage Dockerfile, Fly.io
