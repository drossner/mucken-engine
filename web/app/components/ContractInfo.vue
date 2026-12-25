<template>
  <section class="contract-info" aria-label="Aktuelles Spiel">
    <div class="contract-heading">
      <div>
        <span class="section-eyebrow">{{ contract.declarerIndex === null ? 'Alle haben gepasst' : `Angesagt von ${playerNames[contract.declarerIndex] || aiName(contract.declarerIndex)}` }}</span>
        <h3>{{ contract.label }}</h3>
      </div>
      <span class="contract-stake">{{ contract.requirement === 'PFLICHT' ? '' : 'ab ' }}{{ contract.minimumPoints }} <small>Matchpunkte</small></span>
    </div>
    <div v-if="contract.counters.length" class="counter-history">
      <span v-for="counter in contract.counters" :key="counter.counter" :title="`${counter.counter}: ${playerNames[counter.playerIndex] || aiName(counter.playerIndex)}`">{{ counter.counter === 'RE' ? 'Re' : 'Kontra' }}</span>
      <strong>×{{ contract.multiplier }}</strong>
    </div>
    <div v-if="legalCounters.length" class="counter-actions">
      <button v-for="counter in legalCounters" :key="counter" class="btn btn-secondary" :aria-label="counter === 'RE' ? 'Re' : 'Kontra'" :disabled="busy" @click="$emit('counter', counter)">
        {{ counter === 'RE' ? 'Re' : 'Kontra' }} ×2
      </button>
    </div>
    <button type="button" class="contract-details" aria-label="Ziel & Wertung" @click="detailsOpen = true">Details</button>
    <GameDialog v-model:open="detailsOpen" title="Ziel & Wertung">
      <p class="contract-target">{{ contractTarget(contract) }}</p>
      <p v-for="counter in contract.counters" :key="counter.counter">{{ counter.counter === 'RE' ? 'Re' : 'Kontra' }} · {{ playerNames[counter.playerIndex] || aiName(counter.playerIndex) }}</p>
      <p v-if="contract.requirement === 'PFLICHT'" class="contract-footnote">Fester Wert: 1 Punkt. Kein Kontra.</p>
      <p v-else class="contract-footnote">Kontra/Re nur vor deiner ersten Karte. Erreichte Boni kommen vor der Verdopplung dazu.</p>
    </GameDialog>
  </section>
</template>

<script setup lang="ts">
import type { ContractDto } from '~/composables/useGameSocket'
import { contractTarget } from '~/utils/contracts'
import { aiName } from '~/utils/players'
defineProps<{
  contract: ContractDto
  playerNames: Readonly<Record<number, string>>
  legalCounters: readonly string[]
  busy: boolean
}>()
defineEmits<{ counter: [counter: string] }>()
const detailsOpen = ref(false)
</script>
