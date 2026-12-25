<template>
  <div class="container room-page game-shell" :class="{ 'room-page-at-table': phase === 'bidding' || phase === 'playing' }">
    <nav class="room-toolbar" aria-label="Raumaktionen">
      <div class="room-identity">
        <span class="room-wordmark">Mucken<span>AM SPIELTISCH</span></span>
        <span class="room-code-badge">Raum {{ roomCode || route.params.code }}</span>
      </div>
      <button class="btn btn-secondary btn-sm" @click="rulesOpen = true">Regeln</button>
      <button class="btn btn-secondary btn-sm" @click="historyOpen = true">Verlauf</button>
      <button class="btn btn-secondary btn-sm" @click="menuOpen = true">Menü</button>
    </nav>
    <div class="room-notices">
    <div v-if="isReconnecting" class="reconnecting-banner" role="status">
      Verbindung unterbrochen — versuche erneut zu verbinden...
    </div>
    <div v-if="error" role="alert" class="error-message">
      {{ error }}
      <button v-if="!connected && !isReconnecting && savedRoom()" class="btn btn-secondary btn-sm" @click="retryReconnect">Erneut verbinden</button>
    </div>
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
          <span v-else class="seat-empty">{{ aiName(seat.index) }} · KI<br /><small>Frei — hier Platz nehmen</small></span>
        </button>
      </div>
      <button v-if="isHost" class="btn btn-secondary" @click="settingsOpen = true">Spieleinstellungen</button>
      <button v-if="isHost" class="btn btn-primary" :disabled="busy" @click="startGame">Spiel starten</button>
      <p v-else class="waiting-text">Warte auf Host...</p>
    </div>

    <Transition
      v-else-if="phase === 'bidding' || (phase === 'playing' && gameState) || (phase === 'finished' && gameOver)"
      name="round-finish"
      mode="out-in"
      @before-leave="element => element.setAttribute('inert', '')"
    >
    <section v-if="isAuction || (phase === 'playing' && gameState)" key="table" class="playing-layout" :aria-label="isAuction ? 'Ansagen am Spieltisch' : 'Laufendes Spiel'">
      <header class="table-game-header">
        <div>
          <span class="game-type-badge">{{ isAuction ? 'Ansage' : gameState?.gameType === 'WENZ' ? 'Wenz' : gameState?.gameType === 'PFLICHT_MUCK' ? 'Pflichtmuck' : 'Muck' }}</span>
          <span class="trick-number">{{ isAuction ? `Runde ${auctionRound}` : `Stich ${trickNumber}` }} <span v-if="!isAuction">/ 6</span></span>
        </div>
        <span class="compact-match-score" aria-label="Matchpunkte">Bis 21 <strong>Wir {{ tableMatchScores[myTeam || 'M'] ?? 0 }} <span>:</span> {{ tableMatchScores[myTeam === 'M' ? 'D' : 'M'] ?? 0 }} Gegner</strong></span>
      </header>
      <ContractInfo v-if="contract" :contract="contract" :player-names="playerNames" :legal-counters="legalCounters" :busy="busy" @counter="announceCounter" />

      <GameBoard
        :board="isAuction ? [] : gameState?.board || []"
        :players="tablePlayers"
        :scores="gameState?.scores || { M: 0, D: 0 }"
        :active-player-index="isAuction ? activeBidderIndex ?? -1 : gameState?.activePlayerIndex ?? -1"
        :my-player-index="myPlayerIndex ?? 0"
        :last-trick="lastTrickWon"
        :dealer-index="dealerIndex"
        :forehand-index="forehandIndex"
        :phase="isAuction ? 'bidding' : 'playing'"
        :history="biddingHistory"
        :auction-round="auctionRound"
        :next-bidder-index="nextBidderIndex"
        :opening-announcement="!isAuction && gameState?.round === 0 ? lastAnnouncement : ''"
      >
        <template v-if="isAuction" #center>
          <div class="auction-center">
            <h2>Spielansage</h2>
            <p class="auction-last" role="status" aria-live="polite" aria-atomic="true"><template v-if="lastAnnouncement"><span>Zuletzt</span><b>{{ lastAnnouncement }}</b></template></p>
            <strong role="status" aria-live="polite">{{ isBiddingTurn ? 'Du bist dran' : `${seatName(activeBidderIndex)} sagt an` }}</strong>
            <p v-if="nextBidderIndex !== null" class="auction-next">Danach: <b>{{ seatName(nextBidderIndex) }}</b><span v-if="nextBidderIndex === ((myPlayerIndex ?? 0) + 2) % 4">Dein Partner</span></p>
            <p v-else class="auction-next">Letzter Platz dieser Ansagerunde</p>
            <span v-if="remaining !== null" class="turn-clock" :class="{ 'clock-urgent': remaining <= 5 }">{{ remaining }} s</span>
          </div>
        </template>
      </GameBoard>

      <section v-if="!isAuction" class="turn-guide" :class="`guide-${guidance.kind}`" aria-label="Spielzug">
        <div class="guide-copy" role="status" aria-live="polite" aria-atomic="true">
          <h2 :title="guidance.title">{{ guidance.title }}</h2>
          <span>{{ guidance.kind === 'won' ? guidance.message.split('.')[0] : '' }}</span>
        </div>
        <span v-if="remaining !== null" class="turn-clock" :class="{ 'clock-urgent': remaining <= 5 }" aria-label="Verbleibende Zugzeit">{{ remaining }} s</span>
        <button v-if="hintsAllowed" class="btn btn-secondary hint-btn" :class="{ 'hint-btn-idle': !isMyTurn }" :disabled="busy || !aiAvailable || !isMyTurn" @click="showHint">Tipp</button>
      </section>

      <div class="player-area" :class="{ 'player-area-bidding': isAuction }">
      <div class="hand-dock">
        <div class="hand-dock-label"><span>DEIN BLATT <span>{{ tableHand.length }} KARTEN</span></span><span class="hand-team-label">TEAM {{ myTeam }}</span></div>
        <div v-if="isAuction" class="hand bidding-hand" aria-label="Deine Karten für die Ansage">
          <PlayingCard v-for="card in tableHand" :key="card.color + card.value" :card="card" />
        </div>
        <CardHand
          v-else
          :hand="tableHand"
          :valid-cards="validCards"
          :is-my-turn="isMyTurn && !busy"
          :hint-card="hintsAllowed ? hintCard : null"
          :lead-card="gameState?.board[0]?.card"
          :game-type="gameState?.gameType || 'MUCK'"
          @play-card="playCard"
          @explain="showCardFeedback"
        />
      </div>
      <BiddingPanel v-if="isAuction" :is-my-turn="isBiddingTurn" :valid-bids="biddingValidBids" :busy="busy" @bid="declareBid" />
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

    <div v-else class="lobby">
      <p>{{ error && !connected ? 'Die Verbindung ist nicht verfügbar.' : 'Verbindung wird hergestellt…' }}</p>
      <NuxtLink v-if="error && !savedRoom()" class="btn btn-primary" :to="`/?room=${route.params.code}`">Erneut beitreten</NuxtLink>
    </div>

    <GameDialog v-model:open="rulesOpen" title="Mucken · Regeln & Trumpfreihenfolge">
      <RulesGuide embedded />
    </GameDialog>
    <GameDialog v-model:open="historyOpen" title="Verlauf & Spielhilfe">
      <section class="play-help">
        <h3>Ansagen</h3>
        <ol v-if="biddingHistory.length" class="auction-log" aria-label="Bisherige Ansagen">
          <li v-for="(call, index) in biddingHistory" :key="index">R{{ call.round || 1 }} · {{ seatName(call.playerIndex) }}: <strong>{{ bidLabel(call.declaredType) }}</strong></li>
        </ol>
        <p v-else>Noch keine Ansagen.</p>
        <p>{{ guidance.message }}</p>
        <p v-if="hintsAllowed && !aiAvailable">Kein KI-Modell geladen — Tipps sind nicht verfügbar.</p>
      </section>
      <section v-if="lastTrickWon" class="trick-review">
        <h3>Letzter Stich · {{ lastTrickWon.winnerName }} gewinnt</h3>
        <p>{{ lastTrickWon.explanation }}</p>
        <div class="review-cards">
          <PlayingCard v-for="card in lastTrickWon.cards" :key="card.color + card.value" :card="card" />
        </div>
      </section>
    </GameDialog>
    <GameDialog v-model:open="menuOpen" title="Tischmenü">
      <div class="room-menu">
        <button class="btn btn-secondary" @click="shareRoom">Einladung kopieren</button>
        <button v-if="isHost" class="btn btn-secondary" :disabled="phase !== 'lobby' && phase !== 'finished'" @click="menuOpen = false; settingsOpen = true">Spieleinstellungen</button>
        <button class="btn btn-secondary" @click="goHome">Raum verlassen</button>
      </div>
      <p v-if="shareMessage" role="status" class="help-text">{{ shareMessage }}</p>
      <label v-if="shareFallback" class="share-fallback">Einladungslink
        <input class="input" :value="shareFallback" readonly @focus="($event.target as HTMLInputElement).select()" />
      </label>
    </GameDialog>
    <GameDialog v-model:open="settingsOpen" title="Spieleinstellungen">
      <div v-if="isHost" class="host-settings">
        <div class="setting-row">
          <span>Tipps erlaubt:</span>
          <button class="btn btn-sm" :disabled="busy || !canConfigure" :class="hintsAllowed ? 'btn-primary' : 'btn-secondary'" @click="setHintsAllowed(!hintsAllowed)">{{ hintsAllowed ? 'Ja' : 'Nein' }}</button>
        </div>
        <div v-for="seat in emptySeatIndices" :key="seat" class="setting-row">
          <span>{{ aiName(seat) }} · Platz {{ seat + 1 }}:</span>
          <button class="btn btn-sm" :disabled="busy || !canConfigure" :class="seatAI[seat] ? 'btn-primary' : 'btn-secondary'" @click="setSeatAI(seat, !seatAI[seat])">{{ seatAI[seat] ? 'Schlau' : 'Zufällig' }}</button>
        </div>
        <label class="setting-row">Zugzeit
          <select class="input" :value="turnSeconds" :disabled="busy || !canConfigure" @change="setRoomSettings(Number(($event.target as HTMLSelectElement).value), pace)">
            <option :value="0">Ohne Limit</option><option :value="15">15 Sekunden</option><option :value="30">30 Sekunden</option><option :value="60">60 Sekunden</option>
          </select>
        </label>
        <label class="setting-row">Spieltempo
          <select class="input" :value="pace" :disabled="busy || !canConfigure" @change="setRoomSettings(turnSeconds, ($event.target as HTMLSelectElement).value)">
            <option value="fast">Schnell</option><option value="normal">Normal</option><option value="relaxed">Gemütlich</option>
          </select>
        </label>
      </div>
    </GameDialog>
    <GameDialog v-model:open="feedbackOpen" title="Spielhinweis">
      <p class="action-feedback" role="status">{{ cardFeedback || hintExplanation }}</p>
    </GameDialog>
  </div>
</template>

<script setup lang="ts">
import { cardPoints, playGuidance } from '~/utils/cards'
import { nextBidder } from '~/utils/bidding'
import { bidLabel } from '~/utils/contracts'
import { aiName } from '~/utils/players'

const {
  phase, roomCode, myPlayerIndex, isHost,
  lobbyPlayers, gameState, validCards, isMyTurn,
  gameOver, error, isReconnecting, connected, connecting, pendingAction,
  biddingHand, isBiddingTurn, biddingHistory, biddingValidBids,
  seatAI, hintsAllowed, hintCard, hintExplanation, lastTrickWon,
  turnSeconds, pace, turnDeadline, aiAvailable,
  dealerIndex, forehandIndex, activeBidderIndex,
  auctionRound, contract, legalCounters, announceCounter, matchScores,
  startGame, playCard, switchSeat, declareBid,
  setSeatAI, setHintsAllowed, setRoomSettings, requestHint, disconnect,
  restoreSession, retryReconnect, savedRoom
} = useGameSocket()

const router = useRouter()
const route = useRoute()
const busy = computed(() => !connected.value || connecting.value || isReconnecting.value || !!pendingAction.value)
const rulesOpen = ref(false)
const historyOpen = ref(false)
const menuOpen = ref(false)
const settingsOpen = ref(false)
const feedbackOpen = ref(false)
const canConfigure = computed(() => phase.value === 'lobby' || phase.value === 'finished')
const shareMessage = ref('')
const shareFallback = ref('')
const cardFeedback = ref('')
const now = ref(Date.now())
let clock: ReturnType<typeof setInterval> | undefined
const remaining = computed(() => turnDeadline.value ? Math.max(0, Math.ceil((turnDeadline.value - now.value) / 1000)) : null)
const myTeam = computed(() => myPlayerIndex.value === null ? null : myPlayerIndex.value % 2 === 0 ? 'M' : 'D')
const isAuction = computed(() => phase.value === 'bidding')
const tableHand = computed(() => isAuction.value ? biddingHand.value : gameState.value?.hand || [])
const tableMatchScores = computed(() => isAuction.value ? matchScores.value : gameState.value?.matchScores || matchScores.value)
const tablePlayers = computed(() => isAuction.value ? [0, 1, 2, 3].map(index => ({
  index, name: seatName(index), team: index % 2 === 0 ? 'M' : 'D',
  isAI: !lobbyPlayers.value.some(player => player.index === index), cardsRemaining: 6
})) : gameState.value?.players || [])
const nextBidderIndex = computed(() => isAuction.value ? nextBidder(biddingHistory.value, activeBidderIndex.value, forehandIndex.value, auctionRound.value) : null)
const lastAnnouncement = computed(() => {
  const counter = contract.value?.counters.at(-1)
  if (counter) return `${seatName(counter.playerIndex)} gibt ${counter.counter === 'RE' ? 'Re' : 'Kontra'}`
  const call = biddingHistory.value.at(-1)
  if (!call) return ''
  return call.declaredType === 'PASS' ? `${seatName(call.playerIndex)} passt` : `${seatName(call.playerIndex)} sagt ${bidLabel(call.declaredType)}`
})
const activePlayerName = computed(() => gameState.value?.players.find(player => player.index === gameState.value?.activePlayerIndex)?.name || 'Dein Mitspieler')
const playerNames = computed(() => Object.fromEntries([0, 1, 2, 3].map(index => [
  index, lobbyPlayers.value.find(player => player.index === index)?.name || aiName(index)
])))
function seatName(index: number | null) {
  if (index === null) return ''
  return gameState.value?.players.find(player => player.index === index)?.name || playerNames.value[index] || aiName(index)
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
watch(() => cardFeedback.value || (hintsAllowed.value ? hintExplanation.value : ''), message => {
  feedbackOpen.value = !!message
})
function showCardFeedback(message: string) {
  cardFeedback.value = message
  feedbackOpen.value = true
}
function showHint() {
  requestHint()
  if (hintExplanation.value) feedbackOpen.value = true
}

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
