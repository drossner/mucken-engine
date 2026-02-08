<template>
  <div class="container">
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

      <button v-if="isHost" class="btn btn-primary" @click="startGame">
        Spiel starten
      </button>
      <p v-else class="waiting-text">Warte auf Host...</p>

      <p v-if="error" style="color: var(--danger);">{{ error }}</p>
    </div>

    <!-- Playing phase -->
    <div v-else-if="phase === 'playing' && gameState">
      <ScoreBoard :scores="gameState.scores" />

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

      <GameBoard :board="gameState.board" />

      <CardHand
        :hand="gameState.hand"
        :valid-cards="validCards"
        :is-my-turn="isMyTurn"
        @play-card="playCard"
      />

      <p v-if="error" style="color: var(--danger); text-align: center; margin-top: 0.5rem;">{{ error }}</p>
    </div>

    <!-- Game over phase -->
    <div v-else-if="phase === 'finished' && gameOver" class="game-over">
      <h2>Spiel vorbei!</h2>
      <div class="result">
        <ScoreBoard :scores="gameOver.scores" />
        <p v-if="gameOver.winningTeam === 'draw'" style="margin-top: 1rem;">
          Unentschieden!
        </p>
        <p v-else style="margin-top: 1rem;">
          {{ winMessage }}
        </p>
      </div>

      <div style="display: flex; flex-direction: column; gap: 0.5rem; max-width: 350px; margin: 0 auto;">
        <div v-for="p in gameOver.players" :key="p.index" class="player-seat">
          <span>{{ p.name }}</span>
          <span v-if="p.isAI" style="font-size: 0.75rem; opacity: 0.6;">(KI)</span>
          <span style="margin-left: auto; font-size: 0.8rem;">Team {{ p.team }}</span>
        </div>
      </div>

      <button class="btn btn-primary" style="margin-top: 2rem;" @click="goHome">
        Neues Spiel
      </button>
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
  gameOver, error,
  startGame, playCard, switchSeat, disconnect
} = useGameSocket()

const router = useRouter()

const seats = computed(() => {
  return [0, 1, 2, 3].map(index => ({
    index,
    player: lobbyPlayers.value.find(p => p.index === index) || null
  }))
})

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
