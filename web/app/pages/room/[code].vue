<template>
  <div class="container room-page">
    <nav class="room-toolbar" aria-label="Raumaktionen">
      <div class="room-identity">
        <span class="room-wordmark">Mucken<span>AM SPIELTISCH</span></span>
        <span class="room-code-badge">Raum {{ roomCode || route.params.code }}</span>
      </div>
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
      <button v-if="!connected && !isReconnecting && savedRoom()" class="btn btn-secondary btn-sm" @click="retryReconnect">Erneut verbinden</button>
    </div>

    <div v-if="phase === 'lobby'" class="lobby">
      <span class="section-eyebrow">Ein Tisch. Zwei Teams. Gute Karten.</span>
      <h2>Raum</h2>
      <div class="room-code">{{ roomCode }}</div>
      <p class="lobby-invitation">Hol deine Mitspieler an den Tisch.</p>
      <div class="seat-grid">
        <button
          v-for="seat in seats"
          :key="seat.index"
          type="button"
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
          <span class="seat-team-badge" :class="seat.index % 2 === 0 ? 'team-M' : 'team-D'">Team {{ seat.index % 2 === 0 ? 'M' : 'D' }}</span>
          <span class="lobby-seat-number">Platz {{ seat.index + 1 }}</span>
          <span v-if="seat.player" class="seat-player-name">
            {{ seat.player.name }}
            <span v-if="seat.player.isHost" class="seat-tag">Host</span>
            <span v-if="seat.player.index === myPlayerIndex" class="seat-tag">Du</span>
          </span>
          <span v-else class="seat-empty">Frei — hier Platz nehmen</span>
        </button>
      </div>
      <div v-if="isHost" class="host-settings">
        <div class="setting-row">
          <span>Tipps erlaubt:</span>
          <button class="btn btn-sm" :disabled="busy" :class="hintsAllowed ? 'btn-primary' : 'btn-secondary'" @click="setHintsAllowed(!hintsAllowed)">{{ hintsAllowed ? 'Ja' : 'Nein' }}</button>
        </div>
        <div v-for="seat in emptySeatIndices" :key="seat" class="setting-row">
          <span>Platz {{ seat + 1 }} KI:</span>
          <button class="btn btn-sm" :disabled="busy" :class="seatAI[seat] ? 'btn-primary' : 'btn-secondary'" @click="setSeatAI(seat, !seatAI[seat])">{{ seatAI[seat] ? 'Schlau' : 'Zufällig' }}</button>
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
      <button v-if="isHost" class="btn btn-primary" :disabled="busy" @click="startGame">Spiel starten</button>
      <p v-else class="waiting-text">Warte auf Host...</p>
    </div>

    <BiddingPanel
      v-else-if="phase === 'bidding'"
      :hand="biddingHand"
      :history="biddingHistory"
      :player-names="playerNames"
      :is-my-turn="isBiddingTurn"
      :valid-bids="biddingValidBids"
      :busy="busy"
      :remaining="remaining"
      :dealer-name="seatName(dealerIndex)"
      :forehand-name="seatName(forehandIndex)"
      :active-bidder-name="seatName(activeBidderIndex)"
      :auction-round="auctionRound"
      :contract="contract"
      :legal-counters="legalCounters"
      @bid="declareBid"
      @counter="announceCounter"
    />

    <Transition
      v-else-if="(phase === 'playing' && gameState) || (phase === 'finished' && gameOver)"
      name="round-finish"
      mode="out-in"
      @before-leave="element => element.setAttribute('inert', '')"
    >
    <section v-if="phase === 'playing' && gameState" class="playing-layout" aria-label="Laufendes Spiel">
      <header class="table-game-header">
        <div>
          <span class="game-type-badge" :class="gameState.gameType === 'WENZ' ? 'game-type-wenz' : 'game-type-muck'">{{ gameState.gameType === 'WENZ' ? 'Wenz' : gameState.gameType === 'PFLICHT_MUCK' ? 'Pflichtmuck' : 'Muck' }}</span>
          <span class="trick-number">Stich {{ trickNumber }} <span>/ 6</span></span>
        </div>
        <span class="compact-match-score" aria-label="Matchpunkte">Match <strong>M {{ gameState.matchScores.M ?? 0 }} <span>:</span> {{ gameState.matchScores.D ?? 0 }} D</strong></span>
      </header>
      <p v-if="dealerIndex !== null && forehandIndex !== null" class="round-order">Geber: <strong>{{ seatName(dealerIndex) }}</strong> · Vorhand: <strong>{{ seatName(forehandIndex) }}</strong></p>
      <ContractInfo v-if="contract" :contract="contract" :player-names="playerNames" :legal-counters="legalCounters" :busy="busy" @counter="announceCounter" />

      <GameBoard
        :board="gameState.board"
        :players="gameState.players"
        :scores="gameState.scores"
        :active-player-index="gameState.activePlayerIndex"
        :my-player-index="myPlayerIndex ?? 0"
        :last-trick="lastTrickWon"
        :dealer-index="dealerIndex"
        :forehand-index="forehandIndex"
      />

      <section class="turn-guide" :class="`guide-${guidance.kind}`" aria-label="Spielhinweis">
        <span class="guide-symbol" aria-hidden="true">{{ guidance.kind === 'won' ? '✦' : guidance.kind === 'your-turn' ? '→' : '· · ·' }}</span>
        <div class="guide-copy" role="status" aria-live="polite" aria-atomic="true">
          <h2>{{ guidance.title }}</h2>
          <p>{{ cardFeedback || guidance.message }}</p>
          <p v-if="isMyTurn && hintsAllowed && !aiAvailable" class="guide-model-note">Kein KI-Modell geladen — Tipps sind nicht verfügbar.</p>
          <p v-if="hintExplanation && hintsAllowed" class="guide-hint">{{ hintExplanation }}</p>
        </div>
        <span v-if="remaining !== null" class="turn-clock" :class="{ 'clock-urgent': remaining <= 5 }" aria-label="Verbleibende Zugzeit">{{ remaining }} s</span>
        <button v-if="isMyTurn && hintsAllowed" class="btn btn-secondary hint-btn" :disabled="busy || !aiAvailable" @click="requestHint">Tipp</button>
      </section>

      <div class="hand-dock">
        <div class="hand-dock-label"><span>DEIN BLATT <span>{{ gameState.hand.length }} KARTEN</span></span><span class="hand-team-label">TEAM {{ myTeam }}</span></div>
        <CardHand
          :hand="gameState.hand"
          :valid-cards="validCards"
          :is-my-turn="isMyTurn && !busy"
          :hint-card="hintsAllowed ? hintCard : null"
          :lead-card="gameState.board[0]?.card"
          :game-type="gameState.gameType"
          @play-card="playCard"
          @explain="cardFeedback = $event"
        />
      </div>
    </section>

    <MatchSummary
      v-else-if="gameOver"
      :result="gameOver"
      :my-team="myTeam"
      :is-host="isHost"
      :host-name="lobbyPlayers.find(player => player.isHost)?.name || ''"
      :busy="busy"
      :game-type="gameState?.gameType || 'MUCK'"
      @next-round="startGame"
      @new-match="goHome"
    />
    </Transition>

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
import { cardPoints, playGuidance } from '~/utils/cards'

const {
  phase, roomCode, myPlayerIndex, isHost,
  lobbyPlayers, gameState, validCards, isMyTurn,
  gameOver, error, isReconnecting, connected, connecting, pendingAction,
  biddingHand, isBiddingTurn, biddingHistory, biddingValidBids,
  seatAI, hintsAllowed, hintCard, hintExplanation, lastTrickWon,
  turnSeconds, pace, turnDeadline, aiAvailable,
  dealerIndex, forehandIndex, activeBidderIndex,
  auctionRound, contract, legalCounters, announceCounter,
  startGame, playCard, switchSeat, declareBid,
  setSeatAI, setHintsAllowed, setRoomSettings, requestHint, disconnect,
  restoreSession, retryReconnect, savedRoom
} = useGameSocket()

const router = useRouter()
const route = useRoute()
const busy = computed(() => !connected.value || connecting.value || isReconnecting.value || !!pendingAction.value)
const shareMessage = ref('')
const shareFallback = ref('')
const cardFeedback = ref('')
const now = ref(Date.now())
let clock: ReturnType<typeof setInterval> | undefined
const remaining = computed(() => turnDeadline.value ? Math.max(0, Math.ceil((turnDeadline.value - now.value) / 1000)) : null)
const myTeam = computed(() => myPlayerIndex.value === null ? null : myPlayerIndex.value % 2 === 0 ? 'M' : 'D')
const activePlayerName = computed(() => gameState.value?.players.find(player => player.index === gameState.value?.activePlayerIndex)?.name || 'Dein Mitspieler')
const playerNames = computed(() => Object.fromEntries(lobbyPlayers.value.map(player => [player.index, player.name])))
function seatName(index: number | null) {
  if (index === null) return ''
  return gameState.value?.players.find(player => player.index === index)?.name || playerNames.value[index] || `KI ${index + 1}`
}
const seats = computed(() => [0, 1, 2, 3].map(index => ({ index, player: lobbyPlayers.value.find(player => player.index === index) || null })))
const emptySeatIndices = computed(() => [0, 1, 2, 3].filter(index => !lobbyPlayers.value.some(player => player.index === index)))
const trickNumber = computed(() => {
  const state = gameState.value
  return state ? Math.min(6, Math.max(1, state.round + (state.board.length === 4 ? 0 : 1))) : 1
})

const guidance = computed(() => {
  const state = gameState.value
  if (!state) return { kind: 'waiting', title: 'Einen Moment…', message: 'Der Spieltisch wird vorbereitet.' }
  if (!connected.value || isReconnecting.value) return { kind: 'waiting', title: 'Verbindung wird wiederhergestellt', message: 'Dein Platz bleibt für dich reserviert.' }
  if (state.board.length === 4 && lastTrickWon.value) {
    const trick = lastTrickWon.value
    const team = trick.winnerIndex % 2 === 0 ? 'M' : 'D'
    const points = trick.cards.reduce((sum, card) => sum + cardPoints(card), 0)
    return { kind: 'won', title: `${trick.winnerName} gewinnt den Stich`, message: `${points} Augen für ${team === myTeam.value ? 'euer Team' : `Team ${team}`}. ${trick.explanation.split('.')[0]}.` }
  }
  if (pendingAction.value === 'play_card') return { kind: 'waiting', title: 'Karte wird gespielt…', message: 'Wir warten auf die Bestätigung vom Tisch.' }
  if (isMyTurn.value) return { kind: 'your-turn', ...playGuidance(state.hand, state.board[0]?.card, state.gameType) }
  return { kind: 'waiting', title: `${activePlayerName.value} ist am Zug`, message: 'Lehn dich kurz zurück. Gleich geht’s weiter.' }
})
watch(() => [gameState.value?.board, gameState.value?.hand, isMyTurn.value, phase.value], () => { cardFeedback.value = '' })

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
