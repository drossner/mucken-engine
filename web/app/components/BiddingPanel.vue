<template>
  <section class="bidding-layout" aria-labelledby="bidding-title">
    <header class="bidding-heading">
      <span class="section-eyebrow">Die Karten sind verteilt · Ansagerunde {{ auctionRound }}</span>
      <h2 id="bidding-title">Spielansage</h2>
      <p>Weiter, Muck oder Wenz? Eine höhere Ansage nimmt das Spiel ab.</p>
      <p v-if="dealerName && forehandName" class="bidding-order">Geber: <strong>{{ dealerName }}</strong> · Vorhand: <strong>{{ forehandName }}</strong></p>
      <p v-if="forehandName" class="bidding-order-note">Vorhand beginnt. Nach einer Überbietung folgt eine neue Runde im Uhrzeigersinn.</p>
    </header>
    <ContractInfo v-if="contract" :contract="contract" :player-names="playerNames" :legal-counters="legalCounters" :busy="busy" @counter="$emit('counter', $event)" />
    <div class="bidding-hand-label">DEIN BLATT <span>{{ hand.length }} KARTEN</span></div>
    <div class="hand bidding-hand" aria-label="Deine Karten für die Ansage">
      <PlayingCard v-for="card in hand" :key="card.color + card.value" :card="card" />
    </div>
    <ol class="bidding-history" aria-label="Bisherige Ansagen">
      <li v-for="(bid, index) in history" :key="index">
        <small>R{{ bid.round || 1 }}</small>
        <span>{{ playerNames[bid.playerIndex] || `KI ${bid.playerIndex + 1}` }}</span>
        <strong :class="{ 'bid-wenz': bid.declaredType !== 'PASS' }">{{ bidLabel(bid.declaredType) }}</strong>
      </li>
      <li v-if="!history.length" class="bid-history-empty">Noch keine Ansage</li>
    </ol>
    <section class="bid-sheet" :class="{ 'bid-sheet-active': isMyTurn }" aria-labelledby="bid-choice-title">
      <span class="sheet-handle" aria-hidden="true"></span>
      <div class="bid-sheet-heading">
        <div role="status" aria-live="polite" aria-atomic="true">
          <span class="section-eyebrow">{{ isMyTurn ? 'Du bist dran' : 'Einer nach dem anderen' }}</span>
          <h3 id="bid-choice-title">{{ isMyTurn ? 'Was möchtest du spielen?' : activeBidderName ? `Warte auf ${activeBidderName}…` : 'Warte auf Ansage…' }}</h3>
        </div>
        <span v-if="remaining !== null" class="turn-clock" :class="{ 'clock-urgent': remaining <= 5 }">{{ remaining }} s</span>
      </div>
      <div class="bid-options">
        <button v-for="option in bidOptions.slice(0, 2)" :key="option.id" class="bid-option" :class="option.id === 'WENZ' ? 'bid-option-wenz' : 'bid-option-pass'"
          :aria-label="option.label" :aria-describedby="`${descriptionId}-${option.id}`" :disabled="busy || !isMyTurn || !validBids.includes(option.id)" @click="$emit('bid', option.id)">
          <strong>{{ option.label }}</strong>
          <span class="bid-value">{{ option.points }} Punkte</span>
          <span :id="`${descriptionId}-${option.id}`" class="bid-option-description">{{ option.description }} Ein Sieg zählt mindestens {{ option.points }} Matchpunkte.</span>
        </button>
      </div>
      <details class="advanced-bids">
        <summary>Schneider oder Schwarz ansagen</summary>
        <div class="bid-options">
          <button v-for="option in bidOptions.slice(2)" :key="option.id" class="bid-option" :aria-label="option.label"
            :aria-describedby="`${descriptionId}-${option.id}`" :disabled="busy || !isMyTurn || !validBids.includes(option.id)" @click="$emit('bid', option.id)">
            <strong>{{ option.label }}</strong><span class="bid-value">{{ option.points }} Punkte</span>
            <span :id="`${descriptionId}-${option.id}`" class="bid-option-description">{{ option.description }}</span>
          </button>
        </div>
      </details>
      <button class="btn bid-pass-button" aria-label="Weiter" :aria-describedby="passId" :disabled="busy || !isMyTurn || !validBids.includes('PASS')" @click="$emit('bid', 'PASS')">
        Weiter <span aria-hidden="true">→</span>
      </button>
      <p :id="passId" class="bid-team-note">Ich passe. Wenn alle passen, spielen wir Pflichtmuck um 1 Punkt. Dein Partner bleibt dein Partner.</p>
    </section>
  </section>
</template>

<script setup lang="ts">
import type { CardDto, ContractDto } from '~/composables/useGameSocket'
import { bidLabel, bidOptions } from '~/utils/contracts'
defineProps<{
  hand: readonly CardDto[]
  history: readonly { playerIndex: number; declaredType: string; round?: number }[]
  playerNames: Readonly<Record<number, string>>
  isMyTurn: boolean
  busy: boolean
  validBids: readonly string[]
  remaining: number | null
  dealerName: string
  forehandName: string
  activeBidderName: string
  auctionRound: number
  contract: ContractDto | null
  legalCounters: readonly string[]
}>()
defineEmits<{ bid: [gameType: string]; counter: [counter: string] }>()
const passId = useId()
const descriptionId = useId()
</script>
