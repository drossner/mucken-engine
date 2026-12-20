<template>
  <div class="container">
    <nav class="room-toolbar" aria-label="Raumaktionen">
      <span>Raum {{ roomCode || route.params.code }}</span>
      <button class="btn btn-secondary btn-sm" @click="shareRoom">Einladung kopieren</button>
      <button class="btn btn-secondary btn-sm" @click="goHome">Raum verlassen</button>
    </nav>
    <p v-if="shareMessage" role="status" class="help-text">{{ shareMessage }}</p>
    <label v-if="shareFallback" class="share-fallback">Einladungslink
      <input class="input" :value="shareFallback" readonly @focus="($event.target as HTMLInputElement).select()" />
    </label>
    <div v-if="isReconnecting" class="reconnecting-banner" role="status">
      Verbindung unterbrochen — versuche erneut zu verbinden...
    </div>
    <div v-if="error" role="alert" class="error-message">
      {{ error }}
      <button v-if="!connected && !isReconnecting && savedRoom()" class="btn btn-secondary btn-sm" @click="retryReconnect">
        Erneut verbinden
      </button>
    </div>
    <p v-if="remaining !== null" class="help-text">Zugzeit: {{ remaining }} s — danach übernimmt die KI diesen Zug.</p>
    <!-- Lobby phase -->
    <div v-if="phase === 'lobby'" class="lobby">
      <h2>Raum</h2>
      <div class="room-code">{{ roomCode }}</div>
      <p style="opacity: 0.6;">Teile diesen Code mit deinen Mitspielern</p>

      <div class="seat-grid">
        <button
          type="button"
          v-for="seat in seats"
          :key="seat.index"
          class="seat-card"
          :class="{
            'is-occupied': seat.player,
            'is-me': seat.player && seat.player.index === myPlayerIndex,
            'is-clickable': !seat.player && seat.index !== myPlayerIndex
          }"
          :disabled="!!seat.player || busy"
          :aria-label="`Platz ${seat.index + 1}, Team ${seat.index % 2 === 0 ? 'M' : 'D'}${seat.player ? `, ${seat.player.name}` : ', frei, hierhin wechseln'}`"
          @click="!seat.player && switchSeat(seat.index)"
        >
          <div class="seat-team-badge" :class="seat.index % 2 === 0 ? 'team-M' : 'team-D'">
            Team {{ seat.index % 2 === 0 ? 'M' : 'D' }}
          </div>
          <div class="seat-number">Platz {{ seat.index + 1 }}</div>
          <div v-if="seat.player" class="seat-player-name">
            {{ seat.player.name }}
            <span v-if="seat.player.isHost" class="seat-tag">Host</span>
            <span v-if="seat.player.index === myPlayerIndex" class="seat-tag">Du</span>
          </div>
          <div v-else class="seat-empty">
            Frei — klicken zum Wechseln
          </div>
        </button>
      </div>

      <!-- Host settings -->
      <div v-if="isHost" class="host-settings">
        <div class="setting-row">
          <span>Tipps erlaubt:</span>
          <button
            class="btn btn-sm"
            :disabled="busy"
            :class="hintsAllowed ? 'btn-primary' : 'btn-secondary'"
            @click="setHintsAllowed(!hintsAllowed)"
          >{{ hintsAllowed ? 'Ja' : 'Nein' }}</button>
        </div>
        <div class="setting-row" v-for="seat in emptySeatIndices" :key="seat">
          <span>Platz {{ seat + 1 }} KI:</span>
          <button
            class="btn btn-sm"
            :disabled="busy"
            :class="seatAI[seat] ? 'btn-primary' : 'btn-secondary'"
            @click="setSeatAI(seat, !seatAI[seat])"
          >{{ seatAI[seat] ? 'Schlau' : 'Zufällig' }}</button>
        </div>
        <label class="setting-row">Zugzeit
          <select class="input" :value="turnSeconds" :disabled="busy" @change="setRoomSettings(Number(($event.target as HTMLSelectElement).value), pace)">
            <option :value="0">Ohne Limit</option>
            <option :value="15">15 Sekunden</option>
            <option :value="30">30 Sekunden</option>
            <option :value="60">60 Sekunden</option>
          </select>
        </label>
        <label class="setting-row">Spieltempo
          <select class="input" :value="pace" :disabled="busy" @change="setRoomSettings(turnSeconds, ($event.target as HTMLSelectElement).value)">
            <option value="fast">Schnell</option>
            <option value="normal">Normal</option>
            <option value="relaxed">Gemütlich</option>
          </select>
        </label>
      </div>

      <button v-if="isHost" class="btn btn-primary" :disabled="busy" @click="startGame">
        Spiel starten
      </button>
      <p v-else class="waiting-text">Warte auf Host...</p>

    </div>

    <!-- Bidding phase -->
    <div v-else-if="phase === 'bidding'" class="bidding-phase">
      <h2>Spielansage</h2>
      <p style="opacity: 0.7;">Wer will Wenz spielen?</p>

      <!-- Bid history -->
      <div class="bid-log">
        <div v-for="b in biddingHistory" :key="b.playerIndex" class="bid-entry">
          <span class="bid-player">{{ playerNameByIndex(b.playerIndex) }}:</span>
          <span :class="b.declaredType === 'WENZ' ? 'bid-wenz' : 'bid-muck'">
            {{ b.declaredType === 'WENZ' ? 'Wenz!' : 'Weiter' }}
          </span>
        </div>
      </div>

      <!-- Human's turn -->
      <div v-if="isBiddingTurn" class="bid-buttons">
        <button class="btn btn-secondary" :disabled="busy" @click="declareBid('MUCK')">Weiter</button>
        <button class="btn btn-primary" :disabled="busy" @click="declareBid('WENZ')">Wenz!</button>
      </div>
      <p v-else style="opacity: 0.6; font-style: italic;">Warte auf Ansage...</p>

      <!-- Show hand (view only, no playing) -->
      <div class="hand">
        <PlayingCard v-for="card in biddingHand" :key="card.color + card.value" :card="card" />
      </div>
    </div>

    <!-- Playing phase -->
    <div v-else-if="phase === 'playing' && gameState">
      <ScoreBoard :scores="gameState.scores" :match-scores="gameState.matchScores" />
      <div style="text-align: center;">
        <span class="game-type-badge" :class="gameState.gameType === 'WENZ' ? 'game-type-wenz' : 'game-type-muck'">
          {{ gameState.gameType }}
        </span>
      </div>

      <PlayerSlots
        :players="gameState.players"
        :active-player-index="gameState.activePlayerIndex"
        :my-player-index="myPlayerIndex ?? -1"
      />

      <div
        class="status-banner"
        role="status"
        :class="isMyTurn ? 'your-turn' : 'waiting'"
      >
        {{ isMyTurn ? 'Du bist dran! Spiel eine Karte.' : `Warte auf ${activePlayerName}...` }}
      </div>

      <GameBoard :board="gameState.board" :my-player-index="myPlayerIndex ?? 0" />

      <div v-if="isMyTurn && hintsAllowed" style="text-align: center; margin-top: 0.5rem;">
        <button class="btn btn-secondary hint-btn" :disabled="busy || !aiAvailable" @click="requestHint">
          Tipp
        </button>
        <p v-if="!aiAvailable" class="help-text">Kein KI-Modell geladen — Tipps sind nicht verfügbar.</p>
      </div>
      <p v-if="hintExplanation && hintsAllowed" role="status" class="hint-explanation panel">{{ hintExplanation }}</p>

      <CardHand
        :hand="gameState.hand"
        :valid-cards="validCards"
        :is-my-turn="isMyTurn && !busy"
        :hint-card="hintsAllowed ? hintCard : null"
        :lead-card="gameState.board[0]?.card"
        :game-type="gameState.gameType"
        @play-card="playCard"
      />

    </div>

    <!-- Game over phase -->
    <div v-else-if="phase === 'finished' && gameOver" class="game-over">
      <h2>Spiel vorbei!</h2>
      <div class="result">
        <ScoreBoard :scores="gameOver.scores" :match-scores="gameOver.matchScores" />
        <p v-if="gameOver.winningTeam === 'draw'" style="margin-top: 1rem;">
          Unentschieden! ({{ gameOver.gamePoints }} Punkte)
        </p>
        <p v-else style="margin-top: 1rem;">
          {{ winMessage }} (+{{ gameOver.gamePoints }} Matchpunkte)
        </p>
      </div>

      <div style="display: flex; flex-direction: column; gap: 0.5rem; max-width: 350px; margin: 0 auto;">
        <div v-for="p in gameOver.players" :key="p.index" class="player-seat">
          <span>{{ p.name }}</span>
          <span v-if="p.isAI" style="font-size: 0.75rem; opacity: 0.6;">(KI)</span>
          <span style="margin-left: auto; font-size: 0.8rem;">Team {{ p.team }}</span>
        </div>
      </div>

      <!-- Match continues or match won -->
      <div v-if="!gameOver.matchWinner" style="margin-top: 2rem;">
        <div class="match-score">
          Match: M {{ gameOver.matchScores.M ?? 0 }} – D {{ gameOver.matchScores.D ?? 0 }} (Ziel: 21)
        </div>
        <button v-if="isHost" class="btn btn-primary" :disabled="busy" style="margin-top: 1rem;" @click="startGame">
          Nächstes Spiel
        </button>
        <p v-else class="waiting-text" style="margin-top: 1rem;">Warte auf Host...</p>
      </div>
      <div v-else style="margin-top: 2rem;">
        <h3>Team {{ gameOver.matchWinner }} gewinnt den Match!</h3>
        <button class="btn btn-primary" style="margin-top: 1rem;" @click="goHome">
          Neues Spiel
        </button>
      </div>
    </div>

    <!-- Loading -->
    <div v-else class="lobby" style="padding-top: 5rem;">
      <p>{{ error && !connected ? 'Die Verbindung ist nicht verfügbar.' : 'Verbindung wird hergestellt…' }}</p>
      <NuxtLink v-if="error && !savedRoom()" class="btn btn-primary" :to="`/?room=${route.params.code}`">Erneut beitreten</NuxtLink>
    </div>
    <details v-if="lastTrickWon" class="trick-review panel">
      <summary>Letzter Stich · {{ lastTrickWon.winnerName }} gewinnt</summary>
      <p>{{ lastTrickWon.explanation }}</p>
      <div class="review-cards">
        <PlayingCard v-for="card in lastTrickWon.cards" :key="card.color + card.value" :card="card" />
      </div>
    </details>
    <RulesGuide />
  </div>
</template>

<script setup lang="ts">
const {
  phase, roomCode, myPlayerIndex, isHost,
  lobbyPlayers, gameState, validCards, isMyTurn,
  gameOver, error, isReconnecting, connected, connecting, pendingAction,
  biddingHand, isBiddingTurn, biddingHistory,
  seatAI, hintsAllowed, hintCard, hintExplanation, lastTrickWon,
  turnSeconds, pace, turnDeadline, aiAvailable,
  startGame, playCard, switchSeat, declareBid,
  setSeatAI, setHintsAllowed, setRoomSettings, requestHint, disconnect,
  restoreSession, retryReconnect, savedRoom
} = useGameSocket()

const router = useRouter()
const route = useRoute()
const busy = computed(() => !connected.value || connecting.value || isReconnecting.value || !!pendingAction.value)
const shareMessage = ref('')
const shareFallback = ref('')
const now = ref(Date.now())
let clock: ReturnType<typeof setInterval> | undefined
const remaining = computed(() => turnDeadline.value ? Math.max(0, Math.ceil((turnDeadline.value - now.value) / 1000)) : null)

async function shareRoom() {
  const url = `${window.location.origin}/room/${roomCode.value || route.params.code}`
  try {
    await navigator.clipboard.writeText(url)
    shareMessage.value = 'Einladungslink kopiert!'
    shareFallback.value = ''
  } catch {
    shareMessage.value = 'Kopiere den Einladungslink aus dem Feld.'
    shareFallback.value = url
  }
}

const seats = computed(() => {
  return [0, 1, 2, 3].map(index => ({
    index,
    player: lobbyPlayers.value.find(p => p.index === index) || null
  }))
})

const emptySeatIndices = computed(() =>
  [0, 1, 2, 3].filter(i => !lobbyPlayers.value.find(p => p.index === i))
)

const activePlayerName = computed(() => {
  if (!gameState.value) return ''
  const active = gameState.value.players.find(p => p.index === gameState.value!.activePlayerIndex)
  return active?.name ?? '...'
})

const myTeam = computed(() => {
  if (myPlayerIndex.value === null) return null
  return myPlayerIndex.value % 2 === 0 ? 'M' : 'D'
})

const winMessage = computed(() => {
  if (!gameOver.value) return ''
  const won = gameOver.value.winningTeam === myTeam.value
  return won ? 'Dein Team hat gewonnen!' : 'Dein Team hat verloren.'
})

function playerNameByIndex(index: number): string {
  // Try from gameState players first, then biddingHistory context
  const gs = gameState.value
  if (gs) {
    const p = gs.players.find(p => p.index === index)
    if (p) return p.name
  }
  // Fallback: lobby or AI name
  const lp = lobbyPlayers.value.find(p => p.index === index)
  if (lp) return lp.name
  return `KI ${index}`
}

function goHome() {
  disconnect()
  router.push('/')
}

onMounted(() => {
  clock = setInterval(() => { now.value = Date.now() }, 500)
  if (!roomCode.value) {
    const code = String(route.params.code).toUpperCase()
    if (!restoreSession(code)) router.replace({ path: '/', query: { room: code } })
  }
})
onUnmounted(() => { if (clock) clearInterval(clock) })
</script>
