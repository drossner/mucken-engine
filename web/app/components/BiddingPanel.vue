<template>
  <section class="bidding-layout" aria-labelledby="bidding-title">
    <header class="bidding-heading">
      <span class="section-eyebrow">Die Karten sind verteilt</span>
      <h2 id="bidding-title">Spielansage</h2>
      <p>Schau dir dein Blatt an. Wer sagt Wenz an?</p>
    </header>

    <div class="bidding-hand-label">DEIN BLATT <span>{{ hand.length }} KARTEN</span></div>
    <div class="hand bidding-hand" aria-label="Deine Karten für die Ansage">
      <PlayingCard v-for="card in hand" :key="card.color + card.value" :card="card" />
    </div>
    <ol class="bidding-history" aria-label="Bisherige Ansagen">
      <li v-for="bid in history" :key="bid.playerIndex">
        <span>{{ playerNames[bid.playerIndex] || `KI ${bid.playerIndex + 1}` }}</span>
        <strong :class="{ 'bid-wenz': bid.declaredType === 'WENZ' }">{{ bid.declaredType === 'WENZ' ? 'Wenz!' : 'Weiter' }}</strong>
      </li>
      <li v-if="!history.length" class="bid-history-empty">Noch keine Ansage</li>
    </ol>

    <!-- A non-modal bottom sheet: the hand and keyboard navigation remain available. -->
    <section class="bid-sheet" :class="{ 'bid-sheet-active': isMyTurn }" aria-labelledby="bid-choice-title">
      <span class="sheet-handle" aria-hidden="true"></span>
      <div class="bid-sheet-heading">
        <div role="status" aria-live="polite" aria-atomic="true">
          <span class="section-eyebrow">{{ isMyTurn ? 'Du bist dran' : 'Einer nach dem anderen' }}</span>
          <h3 id="bid-choice-title">{{ isMyTurn ? 'Was möchtest du spielen?' : 'Warte auf Ansage…' }}</h3>
        </div>
        <span v-if="remaining !== null" class="turn-clock" :class="{ 'clock-urgent': remaining <= 5 }">{{ remaining }} s</span>
      </div>
      <div class="bid-options">
        <button
          class="bid-option bid-option-pass"
          aria-label="Weiter"
          :aria-describedby="passId"
          :disabled="busy || !isMyTurn || !validBids.includes('MUCK')"
          @click="$emit('bid', 'MUCK')"
        >
          <span class="bid-option-symbol" aria-hidden="true">→</span>
          <strong>Weiter</strong>
          <span :id="passId" class="bid-option-description">Ich passe. Wenn alle passen, spielen wir Muck.</span>
        </button>
        <button
          class="bid-option bid-option-wenz"
          aria-label="Wenz!"
          :aria-describedby="wenzId"
          :disabled="busy || !isMyTurn || !validBids.includes('WENZ')"
          @click="$emit('bid', 'WENZ')"
        >
          <span class="bid-option-symbol" aria-hidden="true">U <span>◆</span></span>
          <strong>Wenz!</strong>
          <span :id="wenzId" class="bid-option-description">Nur die vier Unter sind Trumpf. Ein Sieg zählt 3 Matchpunkte.</span>
        </button>
      </div>
      <p class="bid-team-note">Dein Partner bleibt dein Partner — auch beim Wenz.</p>
    </section>
  </section>
</template>

<script setup lang="ts">
import type { CardDto } from '~/composables/useGameSocket'

defineProps<{
  hand: readonly CardDto[]
  history: readonly { playerIndex: number; declaredType: string }[]
  playerNames: Readonly<Record<number, string>>
  isMyTurn: boolean
  busy: boolean
  validBids: readonly string[]
  remaining: number | null
}>()
defineEmits<{ bid: [gameType: string] }>()
const passId = useId()
const wenzId = useId()
</script>
