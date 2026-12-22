<template>
  <section class="game-table" :class="{ 'table-trick-complete': board.length === 4, 'table-bidding': phase === 'bidding' }" aria-label="Spieltisch">
    <div class="table-felt" aria-hidden="true">
      <div class="table-inlay"></div>
    </div>

    <article
      v-for="offset in [2, 1, 3, 0]"
      :key="offset"
      class="table-seat"
      :class="[
        `seat-${position(offset)}`,
        { 'seat-active': playerAt(offset)?.index === activePlayerIndex && board.length !== 4,
          'seat-self': offset === 0,
          'seat-partner': offset === 2,
          'seat-next': phase === 'bidding' && playerAt(offset)?.index === nextBidderIndex,
          'seat-trick-winner': board.length === 4 && lastTrick?.winnerIndex === playerAt(offset)?.index }
      ]"
      :aria-label="seatLabel(offset)"
    >
      <div class="seat-avatar" :class="`avatar-team-${playerAt(offset)?.team || 'M'}`" aria-hidden="true">
        {{ initials(playerAt(offset)?.name || 'KI') }}
        <span v-if="playerAt(offset)?.index === dealerIndex" class="seat-round-role" title="Geber">G</span>
        <span v-else-if="playerAt(offset)?.index === forehandIndex" class="seat-round-role" title="Vorhand">V</span>
        <span v-if="playerAt(offset)?.index === activePlayerIndex && board.length !== 4" class="seat-turn-dot"></span>
      </div>
      <strong class="table-player-name" :title="playerAt(offset)?.name">{{ playerAt(offset)?.name || 'KI' }}</strong>
      <span class="table-player-role">
        {{ offset === 0 ? 'Du' : offset === 2 ? 'Dein Partner' : 'Gegner' }}
        <span v-if="playerAt(offset)?.isAI"> · KI</span>
      </span>
      <template v-if="phase === 'bidding'">
        <span v-if="playerAt(offset)?.index === activePlayerIndex" class="seat-turn-label">Jetzt dran</span>
        <span v-else-if="playerAt(offset)?.index === nextBidderIndex" class="seat-next-label">Als Nächstes</span>
        <span v-else class="seat-turn-placeholder" aria-hidden="true">·</span>
        <ol v-if="seatBids(offset).length" class="seat-bids" :aria-label="`${playerAt(offset)?.name}: Ansagen`">
          <li v-for="(call, index) in seatBids(offset)" :key="index" :class="{ 'seat-bid-pass': call.declaredType === 'PASS', 'seat-bid-old': (call.round ?? 1) < auctionRound }">
            <small>R{{ call.round ?? 1 }}</small> {{ bidLabel(call.declaredType) }}
          </li>
        </ol>
        <span v-else class="seat-bid-open">Noch keine Ansage</span>
      </template>
      <span v-else class="seat-score" :class="`seat-score-${playerAt(offset)?.team || 'M'}`">
        {{ playerAt(offset)?.team }} · {{ scores[playerAt(offset)?.team || 'M'] ?? 0 }} <span>Augen</span>
      </span>
      <span v-if="offset !== 0 && phase !== 'bidding'" class="seat-card-count" :aria-label="`${playerAt(offset)?.cardsRemaining ?? 0} Karten`">
        <span class="mini-card-back" aria-hidden="true"></span>
        {{ playerAt(offset)?.cardsRemaining ?? 0 }}
      </span>
    </article>

    <div class="table-center">
      <slot name="center">
      <div v-if="board.length === 0 && openingAnnouncement" class="table-opening" role="status">
        <span>Letzte Ansage</span>
        <strong>{{ openingAnnouncement }}</strong>
      </div>
      <div v-else-if="board.length === 0" class="table-stamp" aria-hidden="true">
        <span class="table-stamp-diamond">◆</span>
        <span>MUCKEN</span>
        <small>GUT BLATT</small>
      </div>
      <TransitionGroup
        name="trick-card"
        tag="div"
        class="table-trick"
        role="list"
        :style="collectionStyle"
        aria-label="Aktueller Stich"
      >
        <div
          v-for="(played, order) in board"
          :key="`${played.playerIndex}-${played.card.color}-${played.card.value}`"
          class="table-played-card"
          role="listitem"
          :class="`card-from-${position(relativeIndex(played.playerIndex))}`"
          :style="{ zIndex: order + 1 }"
          :aria-label="`${played.playerName}: ${cardLabel(played.card)}`"
        >
          <PlayingCard :card="played.card" />
        </div>
      </TransitionGroup>
      </slot>
    </div>
  </section>
</template>

<script setup lang="ts">
import type { BoardCardDto, GamePlayerInfo, TrickWon } from '~/composables/useGameSocket'
import { cardLabel } from '~/utils/cards'
import { bidLabel } from '~/utils/contracts'
import type { PublicBid } from '~/utils/bidding'
import type { DeepReadonly } from 'vue'

const props = withDefaults(defineProps<{
  board: readonly BoardCardDto[]
  players: readonly GamePlayerInfo[]
  scores: Readonly<Record<string, number>>
  activePlayerIndex: number
  myPlayerIndex: number
  lastTrick: DeepReadonly<TrickWon> | null
  dealerIndex: number | null
  forehandIndex: number | null
  phase?: 'bidding' | 'playing'
  history?: readonly PublicBid[]
  auctionRound?: number
  nextBidderIndex?: number | null
  openingAnnouncement?: string
}>(), { phase: 'playing', history: () => [], auctionRound: 1, nextBidderIndex: null, openingAnnouncement: '' })

const positions = ['south', 'west', 'north', 'east'] as const
function position(offset: number) { return positions[offset] || 'south' }
function relativeIndex(index: number) { return (index - props.myPlayerIndex + 4) % 4 }
function playerAt(offset: number) {
  return props.players.find(p => p.index === (props.myPlayerIndex + offset) % 4)
}
function seatBids(offset: number) { return props.history.filter(call => call.playerIndex === playerAt(offset)?.index) }
function initials(name: string) {
  return name.trim().split(/\s+/).slice(0, 2).map(part => [...part][0] || '').join('').toUpperCase()
}
function seatLabel(offset: number) {
  const player = playerAt(offset)
  if (!player) return 'Freier Platz'
  const roundRole = player.index === props.dealerIndex ? ', Geber' : player.index === props.forehandIndex ? ', Vorhand' : ''
  const bids = props.phase === 'bidding' ? seatBids(offset).map(call => `Runde ${call.round ?? 1}: ${bidLabel(call.declaredType)}`).join(', ') : `${props.scores[player.team] ?? 0} Augen`
  return `${player.name}, ${offset === 0 ? 'du' : offset === 2 ? 'dein Partner' : 'Gegner'}, Team ${player.team}, ${bids}${roundRole}${player.index === props.activePlayerIndex && props.board.length !== 4 ? ', am Zug' : ''}${props.phase === 'bidding' && player.index === props.nextBidderIndex ? ', als Nächstes' : ''}`
}

// Vue keeps removed cards just long enough for the collection transition. No
// timers, delayed game state or replayed animations on refresh/reconnection.
const collectionStyle = computed(() => {
  const target = relativeIndex(props.lastTrick?.winnerIndex ?? props.myPlayerIndex)
  const vectors = [[0, 180], [-200, 0], [0, -180], [200, 0]]
  const [x, y] = vectors[target] || [0, 180]
  return { '--collect-x': `${x}px`, '--collect-y': `${y}px` }
})
</script>
