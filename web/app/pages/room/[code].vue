<template>
  <div class="container">
    <div v-if="isReconnecting" class="reconnecting-banner">
      Verbindung unterbrochen — versuche erneut zu verbinden...
    </div>
    <!-- Lobby phase -->
    <div v-if="phase === 'lobby'" class="lobby">
      <h2>Raum</h2>
      <div class="room-code">{{ roomCode }}</div>
      <p style="opacity: 0.6;">Teile diesen Code mit deinen Mitspielern</p>

      <div class="seat-grid">
        <div
          v-for="seat in seats"
          :key="seat.index"
          class="seat-card"
          :class="{
            'is-occupied': seat.player,
            'is-me': seat.player && seat.player.index === myPlayerIndex,
            'is-clickable': !seat.player && seat.index !== myPlayerIndex
          }"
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
        </div>
      </div>

      <!-- Host settings -->
      <div v-if="isHost" class="host-settings">
        <div class="setting-row">
          <span>Tipps erlaubt:</span>
          <button
            class="btn btn-sm"
            :class="hintsAllowed ? 'btn-primary' : 'btn-secondary'"
            @click="setHintsAllowed(!hintsAllowed)"
          >{{ hintsAllowed ? 'Ja' : 'Nein' }}</button>
        </div>
        <div class="setting-row" v-for="seat in emptySeatIndices" :key="seat">
          <span>Platz {{ seat + 1 }} KI:</span>
          <button
            class="btn btn-sm"
            :class="seatAI[seat] ? 'btn-primary' : 'btn-secondary'"
            @click="setSeatAI(seat, !seatAI[seat])"
          >{{ seatAI[seat] ? 'Schlau' : 'Zufällig' }}</button>
        </div>
      </div>

      <button v-if="isHost" class="btn btn-primary" @click="startGame">
        Spiel starten
      </button>
      <p v-else class="waiting-text">Warte auf Host...</p>

      <p v-if="error" style="color: var(--danger);">{{ error }}</p>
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
        <button class="btn btn-secondary" @click="declareBid('MUCK')">Weiter</button>
        <button class="btn btn-primary" @click="declareBid('WENZ')">Wenz!</button>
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
        :class="isMyTurn ? 'your-turn' : 'waiting'"
      >
        {{ isMyTurn ? 'Du bist dran! Spiel eine Karte.' : `Warte auf ${activePlayerName}...` }}
      </div>

      <GameBoard :board="gameState.board" :my-player-index="myPlayerIndex ?? 0" />

      <div v-if="isMyTurn && hintsAllowed" style="text-align: center; margin-top: 0.5rem;">
        <button class="btn btn-secondary hint-btn" @click="requestHint">
          Tipp
        </button>
      </div>

      <CardHand
        :hand="gameState.hand"
        :valid-cards="validCards"
        :is-my-turn="isMyTurn"
        :hint-card="hintCard"
        @play-card="playCard"
      />

      <p v-if="error" style="color: var(--danger); text-align: center; margin-top: 0.5rem;">{{ error }}</p>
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
        <button v-if="isHost" class="btn btn-primary" style="margin-top: 1rem;" @click="startGame">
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
      <p>Verbindung wird hergestellt...</p>
    </div>
  </div>
</template>

<script setup lang="ts">
const {
  phase, roomCode, myPlayerIndex, isHost,
  lobbyPlayers, gameState, validCards, isMyTurn,
  gameOver, error, isReconnecting,
  biddingHand, isBiddingTurn, biddingHistory,
  seatAI, hintsAllowed, hintCard,
  startGame, playCard, switchSeat, declareBid,
  setSeatAI, setHintsAllowed, requestHint, disconnect
} = useGameSocket()

const router = useRouter()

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

// Guard: if no room, go home
onMounted(() => {
  if (!roomCode.value) {
    router.push('/')
  }
})
</script>
